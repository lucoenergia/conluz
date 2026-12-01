package org.lucoenergia.conluz.infrastructure.production.plant;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.production.InverterProvider;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyOutPeriodTestFixture;
import org.lucoenergia.conluz.infrastructure.production.plant.update.UpdatePlantBody;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ErrorContractAssertions.assertMatchesErrorContract;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A plant is never created on, nor moved to, a supply disabled today (PLT-006): its production cannot belong to a
 * supply outside the community.
 */
@Transactional
class PlantOnDisabledSupplyControllerTest extends BaseControllerTest {

    /** 11:00 in Madrid on 2026-12-01. */
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    @Autowired
    private SupplyOutPeriodTestFixture fixture;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    private Community community;
    private String adminToken;

    @BeforeEach
    void givenACommunityWithAnAdmin() throws Exception {
        travelTo(NOW);
        community = fixture.community();
        adminToken = loginAsCommunityAdmin(community.getId());
    }

    @Test
    @DisplayName("PLT-006 AC17 creating a plant on a supply disabled today is refused with 409 SUPPLY_DISABLED, and "
            + "nothing is created")
    void creatingAPlantOnADisabledSupplyIsRefused() throws Exception {
        Supply disabled = fixture.supply(community);
        fixture.disable(disabled, LocalDate.of(2026, 7, 1));
        Supply legacy = fixture.legacyDisabledSupply(community);

        for (Supply supply : new Supply[]{disabled, legacy}) {
            String body = create(supply)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errors.length()").value(1))
                    .andExpect(jsonPath("$.errors[0].code").value("SUPPLY_DISABLED"))
                    .andExpect(jsonPath("$.errors[0].params.supplyId").value(supply.getId().toString()))
                    .andReturn().getResponse().getContentAsString();
            assertMatchesErrorContract(mockMvc, objectMapper, "createPlant", 409, body);
            assertThat(plantsOn(supply)).isZero();
        }
    }

    @Test
    @DisplayName("PLT-006 AC17 a supply that was out of the community in the past and is enabled today takes a plant")
    void aSupplyBackInTheCommunityTakesAPlant() throws Exception {
        Supply supply = fixture.supply(community);
        fixture.disable(supply, LocalDate.of(2025, 2, 1));
        fixture.enable(supply, LocalDate.of(2025, 4, 1));

        create(supply).andExpect(status().isOk());

        assertThat(plantsOn(supply)).isOne();
    }

    @Test
    @DisplayName("PLT-006 AC17 moving a plant to a supply disabled today is refused with 409 SUPPLY_DISABLED, and the "
            + "plant keeps its supply; moving it to an enabled one is accepted")
    void movingAPlantToADisabledSupplyIsRefused() throws Exception {
        Plant plant = fixture.plant(community);
        Supply disabled = fixture.supply(community);
        fixture.disable(disabled, LocalDate.of(2026, 7, 1));
        Supply enabled = fixture.supply(community);

        String body = update(plant, disabled)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].code").value("SUPPLY_DISABLED"))
                .andExpect(jsonPath("$.errors[0].params.supplyId").value(disabled.getId().toString()))
                .andReturn().getResponse().getContentAsString();
        assertMatchesErrorContract(mockMvc, objectMapper, "updatePlant", 409, body);
        assertThat(plantsOn(disabled)).isZero();
        assertThat(plantsOn(plant.getSupply())).isOne();

        update(plant, enabled).andExpect(status().isOk());
        assertThat(plantsOn(enabled)).isOne();
    }

    @Test
    @DisplayName("PLT-006 updating a plant that keeps its own supply is not a move, so it is not refused")
    void updatingAPlantThatKeepsItsSupplyIsNotRefused() throws Exception {
        // A plant on a disabled supply, written through the repository: the state #649's upgrade check detects
        Supply legacy = fixture.legacyDisabledSupply(community);
        Plant plant = fixture.plantOn(legacy);

        update(plant, legacy).andExpect(status().isOk());
    }

    private ResultActions create(Supply supply) throws Exception {
        String body = String.format("""
                {
                  "providerCode": "%s",
                  "name": "Plant one",
                  "supplyCode": "%s",
                  "address": "Fake Street 123",
                  "peakPowerKWp": "60.00",
                  "nominalPowerKW": "60.00",
                  "connectionDate": "2024-05-23",
                  "inverterProvider": "HUAWEI"
                }
                """, "PS-" + UUID.randomUUID(), supply.getCode());
        return mockMvc.perform(post("/api/v1/plants")
                .header(HttpHeaders.AUTHORIZATION, adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions update(Plant plant, Supply supply) throws Exception {
        UpdatePlantBody body = new UpdatePlantBody();
        body.setProviderCode(plant.getProviderCode());
        body.setSupplyCode(supply.getCode());
        body.setName("Main plant");
        body.setAddress("Fake Street 666");
        body.setConnectionDate(LocalDate.of(2023, 5, 23));
        body.setInverterProvider(InverterProvider.HUAWEI);
        body.setPeakPowerKWp(25.6D);
        body.setNominalPowerKW(25.6D);
        return mockMvc.perform(put("/api/v1/plants/" + plant.getId())
                .header(HttpHeaders.AUTHORIZATION, adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private int plantsOn(Supply supply) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT count(*) FROM plants WHERE supply_id = ?", Integer.class,
                supply.getId());
    }
}
