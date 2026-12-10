package org.lucoenergia.conluz.infrastructure.shared.web;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementService;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The JSON the API writes, as clients see it: the order of a response's keys, the format of its dates and numbers,
 * and a key whose value is {@code null} written rather than left out. Assertions read the raw body, never a parsed
 * tree, which would hide the order. These are the defaults a change of JSON library or of its configuration can move
 * without failing any other test (#679).
 */
@Transactional
class JsonBehaviourControllerTest extends BaseControllerTest {

    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private CreatePlantRepository createPlantRepository;
    @Autowired
    private CreateSharingAgreementService createSharingAgreementService;

    @Test
    void aResponseKeepsTheOrderOfItsKeys() throws Exception {
        Fixture fixture = createFixture();

        assertThat(topLevelKeys(getPlant(fixture))).containsExactly("capabilities", "id", "providerCode",
                "regulatoryCode", "cil", "supply", "name", "address", "description", "inverterProvider",
                "peakPowerKWp", "nominalPowerKW", "connectionDate", "community");
        assertThat(topLevelKeys(getAgreement(fixture))).containsExactly("capabilities", "id", "plantId", "name",
                "notes", "status", "nominalPowerKW", "createdAt", "createdBy", "updatedAt", "updatedBy",
                "distributorFileSentOn", "file");
    }

    @Test
    void aLocalDateIsWrittenAsAnIsoDate() throws Exception {
        assertThat(getPlant(createFixture())).contains("\"connectionDate\":\"2024-05-23\"");
    }

    @Test
    void anInstantIsWrittenAsAnIsoInstantInUtc() throws Exception {
        assertThat(getAgreement(createFixture())).contains("\"createdAt\":\"2026-01-01T00:00:00Z\"");
    }

    @Test
    void aBigDecimalIsWrittenAsAPlainNumberWithItsScale() throws Exception {
        assertThat(getAgreement(createFixture())).contains("\"nominalPowerKW\":100.50");
    }

    @Test
    void aNullValueIsWrittenWithItsKey() throws Exception {
        Fixture fixture = createFixture();

        assertThat(getPlant(fixture)).contains("\"cil\":null", "\"description\":null");
        assertThat(getAgreement(fixture)).contains("\"notes\":null", "\"updatedAt\":null",
                "\"distributorFileSentOn\":null", "\"file\":null");
    }

    private record Fixture(Plant plant, SharingAgreement agreement, String authHeader) {
    }

    private Fixture createFixture() throws Exception {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User owner = createUserRepository.create(UserMother.randomUser());
        Supply supply = createSupplyRepository.create(SupplyMother.random(owner).build(), UserId.of(owner.getId()),
                community.getId());
        Plant plant = createPlantRepository.create(PlantMother.random(supply)
                .withDescription(null)
                .withConnectionDate(LocalDate.of(2024, 5, 23))
                .build(), SupplyId.of(supply.getId()));
        SharingAgreement agreement = createSharingAgreementService.create(plant.getId(),
                new CreateSharingAgreement.Builder()
                        .withName("Winter distribution")
                        .withNominalPowerKW(new BigDecimal("100.50"))
                        .withCreatedBy(owner.getId())
                        .build());
        return new Fixture(plant, agreement, loginAsCommunityAdmin(community.getId()));
    }

    private String getPlant(Fixture fixture) throws Exception {
        return getBody("/api/v1/plants/" + fixture.plant().getId(), fixture.authHeader());
    }

    private String getAgreement(Fixture fixture) throws Exception {
        return getBody("/api/v1/plants/" + fixture.plant().getId() + "/sharing-agreements/"
                + fixture.agreement().getId(), fixture.authHeader());
    }

    private String getBody(String url, String authHeader) throws Exception {
        return mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, authHeader))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /**
     * The keys of the outermost object of {@code json}, in the order they are written.
     */
    private static List<String> topLevelKeys(String json) {
        List<String> keys = new ArrayList<>();
        int depth = 0;
        boolean expectingKey = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"') {
                int end = endOfString(json, i);
                if (depth == 1 && expectingKey) {
                    keys.add(json.substring(i + 1, end));
                    expectingKey = false;
                }
                i = end;
            } else if (c == '{' || c == '[') {
                depth++;
                expectingKey = depth == 1;
            } else if (c == '}' || c == ']') {
                depth--;
            } else if (c == ',' && depth == 1) {
                expectingKey = true;
            }
        }
        return keys;
    }

    private static int endOfString(String json, int openingQuote) {
        int i = openingQuote + 1;
        while (json.charAt(i) != '"') {
            i += json.charAt(i) == '\\' ? 2 : 1;
        }
        return i;
    }
}
