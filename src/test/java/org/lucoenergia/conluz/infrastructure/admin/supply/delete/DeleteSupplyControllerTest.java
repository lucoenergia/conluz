package org.lucoenergia.conluz.infrastructure.admin.supply.delete;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import org.influxdb.InfluxDB;
import org.influxdb.dto.Query;
import org.junit.jupiter.api.AfterEach;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.shelly.SupplyShelly;
import org.lucoenergia.conluz.domain.production.plant.delete.DeletePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.delete.DeleteSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.PlantId;
import org.lucoenergia.conluz.infrastructure.admin.supply.delete.purge.SupplyTimeSeriesInfluxFixture;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.LogCapture;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionInfluxFixture;
import java.time.LocalDate;
import org.lucoenergia.conluz.domain.admin.supply.transfer.TransferSupplyOwnershipService;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.status.CorrectSupplyStatusDateService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SaveSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.admin.user.delete.DeleteUserService;
import org.lucoenergia.conluz.domain.admin.user.delete.UserOwnsSuppliesException;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.ManagePlatformAdminRepository;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreement;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;
import org.lucoenergia.conluz.domain.production.sharingagreement.create.CreateSharingAgreementRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Not transactional: the supply's time series are purged only once its deletion has committed, so every test commits
 * what it creates and removes it afterwards. Each test works in a community of its own.
 */
class DeleteSupplyControllerTest extends BaseControllerTest {

    private static final String PATH = "/api/v1/supplies/{supplyId}";

    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateSupplyService createSupplyService;
    @Autowired
    private CreatePlantRepository createPlantRepository;
    @Autowired
    private CreateSharingAgreementRepository createSharingAgreementRepository;
    @Autowired
    private SaveSupplyPartitionCoefficientRepository saveSupplyPartitionCoefficientRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private DeleteSupplyRepository deleteSupplyRepository;
    @Autowired
    private DeletePlantRepository deletePlantRepository;
    @Autowired
    private DeleteSharingAgreementRepository deleteSharingAgreementRepository;
    @Autowired
    private SupplyTimeSeriesInfluxFixture series;
    @Autowired
    private ManagePlatformAdminRepository managePlatformAdminRepository;
    @Autowired
    private DatadisConsumptionInfluxFixture consumption;
    @Autowired
    private DeleteUserService deleteUserService;
    @Autowired
    private TransferSupplyOwnershipService transferSupplyOwnershipService;
    @Autowired
    private DisableSupplyService disableSupplyService;
    @Autowired
    private EnableSupplyService enableSupplyService;
    @Autowired
    private CorrectSupplyStatusDateService correctSupplyStatusDateService;

    private final List<UUID> supplies = new CopyOnWriteArrayList<>();
    private final List<Plant> plants = new CopyOnWriteArrayList<>();
    private final List<SharingAgreement> agreements = new CopyOnWriteArrayList<>();
    private final List<String> consumptionCodes = new CopyOnWriteArrayList<>();
    private final List<UserId> platformAdmins = new CopyOnWriteArrayList<>();

    /**
     * In foreign-key order: an agreement takes its coefficients with it, then its plant, then the supplies the tests
     * did not delete themselves.
     */
    @AfterEach
    void removeWhatTheTestCommitted() {
        platformAdmins.forEach(managePlatformAdminRepository::revoke);
        agreements.forEach(agreement -> deleteSharingAgreementRepository.delete(agreement.getPlantId(),
                agreement.getId()));
        plants.forEach(plant -> deletePlantRepository.delete(PlantId.of(plant.getId())));
        for (UUID supply : supplies) {
            try {
                deleteSupplyRepository.delete(SupplyId.of(supply));
            } catch (SupplyNotFoundException deletedByTheTest) {
                // Nothing left to remove
            }
        }
        series.clearAll();
        consumptionCodes.forEach(consumption::clear);
    }

    @Test
    @DisplayName("SUP-001 deleting a supply deletes it with its contract, distributor and Shelly details, and keeps its "
            + "owner and the owner's membership")
    void deletingASupplyDeletesItWithItsDetails() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        Supply supply = createSupply(owner, community);
        assertEquals(1, count("SELECT count(*) FROM supplies_contract WHERE supply_id = ?", supply.getId()));
        assertEquals(1, count("SELECT count(*) FROM supplies_distributor WHERE supply_id = ?", supply.getId()));
        assertEquals(1, count("SELECT count(*) FROM supplies_shelly WHERE supply_id = ?", supply.getId()));

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(community.getId())))
                .andExpect(status().isOk());

        assertEquals(0, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEquals(0, count("SELECT count(*) FROM supplies_contract WHERE supply_id = ?", supply.getId()));
        assertEquals(0, count("SELECT count(*) FROM supplies_distributor WHERE supply_id = ?", supply.getId()));
        assertEquals(0, count("SELECT count(*) FROM supplies_shelly WHERE supply_id = ?", supply.getId()));
        assertEquals(1, count("SELECT count(*) FROM users WHERE id = ?", owner.getId()));
        assertEquals(1, count("SELECT count(*) FROM community_memberships WHERE user_id = ? AND community_id = ?",
                owner.getId(), community.getId()));
    }

    @Test
    @DisplayName("SUP-011 deleting a transferred supply deletes its transfer records, and no other supply's")
    void deletingATransferredSupplyDeletesItsTransferRecords() throws Exception {
        Community community = newCommunity();
        User first = newMemberOf(community);
        User second = newMemberOf(community);
        User admin = newMemberOf(community);
        Supply supply = createSupply(first, community);
        Supply other = createSupply(first, community);
        transfer(supply, second, LocalDate.of(2025, 3, 1), admin);
        transfer(supply, first, LocalDate.of(2025, 6, 1), admin);
        transfer(other, second, LocalDate.of(2025, 6, 1), admin);

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(community.getId())))
                .andExpect(status().isOk());

        assertEquals(0, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEquals(0, count("SELECT count(*) FROM supply_ownership_transfers WHERE supply_id = ?", supply.getId()));
        assertEquals(1, count("SELECT count(*) FROM supply_ownership_transfers WHERE supply_id = ?", other.getId()));
    }

    @Test
    @DisplayName("SUP-001 AC14 deleting a supply deletes its status changes and their corrections, and no other "
            + "supply's")
    void deletingASupplyDeletesItsStatusChangesAndCorrections() throws Exception {
        Community community = newCommunity();
        User admin = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community);
        Supply other = createSupply(newMemberOf(community), community);
        for (Supply each : new Supply[]{supply, other}) {
            disableSupplyService.disable(SupplyId.of(each.getId()), LocalDate.of(2025, 7, 1), UserId.of(admin.getId()));
            enableSupplyService.enable(SupplyId.of(each.getId()), LocalDate.of(2025, 9, 1), UserId.of(admin.getId()));
            correctSupplyStatusDateService.correct(SupplyId.of(each.getId()), LocalDate.of(2025, 8, 1),
                    UserId.of(admin.getId()));
        }

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(community.getId())))
                .andExpect(status().isOk());

        assertEquals(0, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEquals(0, count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ?", supply.getId()));
        assertEquals(0, count("SELECT count(*) FROM supply_status_change_corrections c JOIN supply_status_changes s "
                + "ON s.id = c.status_change_id WHERE s.supply_id = ?", supply.getId()));
        assertEquals(0, count("SELECT count(*) FROM supply_status_change_corrections c WHERE NOT EXISTS "
                + "(SELECT 1 FROM supply_status_changes s WHERE s.id = c.status_change_id)"));
        assertEquals(2, count("SELECT count(*) FROM supply_status_changes WHERE supply_id = ?", other.getId()));
        assertEquals(1, count("SELECT count(*) FROM supply_status_change_corrections c JOIN supply_status_changes s "
                + "ON s.id = c.status_change_id WHERE s.supply_id = ?", other.getId()));
    }

    @Test
    @DisplayName("SUP-001 SUP-022 SUP-023 deleting a supply purges its points from the six Datadis and the two Shelly "
            + "measurements, answers COMPLETE, and keeps another supply's points")
    void deletingASupplyPurgesItsTimeSeries() throws Exception {
        Community community = newCommunity();
        Supply supply = createSupply(newMemberOf(community), community);
        Supply other = createSupply(newMemberOf(community), community);
        writeEverySeriesOf(supply);
        writeEverySeriesOf(other);

        String body = deleteAsAdmin(supply, community)
                .andExpect(jsonPath("$.purge.outcome").value("COMPLETE"))
                .andExpect(jsonPath("$.purge.failedSources").isEmpty())
                .andReturn().getResponse().getContentAsString();

        assertMatchesContract(mockMvc, objectMapper, "SupplyDeletionResponse", body);
        assertEquals(0, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        series.datadisMeasurements().forEach(m -> assertEquals(Set.of(other.getCode()), series.cupsValues(m), m));
        series.shellyMeasurements().forEach(m -> assertEquals(Set.of(prefixOf(other)), series.prefixValues(m), m));
    }

    @Test
    @DisplayName("SUP-022 a supply stored with a 20-character code has its points purged under its 22-character forms "
            + "too")
    void aShortCodeIsPurgedUnderItsFullForms() throws Exception {
        Community community = newCommunity();
        String root = SupplyMother.randomCups().substring(0, 20);
        String otherCode = SupplyMother.randomCups();
        User owner = newMemberOf(community);
        Supply supply = createSupply(SupplyMother.random(owner).withCode(root).build(), owner, community);
        createSupply(SupplyMother.random(owner).withCode(otherCode).build(), owner, community);
        List.of(root, root + "0F", root + "1P", otherCode).forEach(series::writeCupsEverywhere);

        deleteAsAdmin(supply, community).andExpect(jsonPath("$.purge.outcome").value("COMPLETE"));

        series.datadisMeasurements().forEach(m -> assertEquals(Set.of(otherCode), series.cupsValues(m), m));
    }

    @Test
    @DisplayName("SUP-022 a supply stored with a 22-character code has its points purged under its 20-character form "
            + "too")
    void aFullCodeIsPurgedUnderItsShortForm() throws Exception {
        Community community = newCommunity();
        Supply supply = createSupply(newMemberOf(community), community);
        Supply other = createSupply(newMemberOf(community), community);
        String root = supply.getCode().substring(0, 20);
        List.of(supply.getCode(), root, other.getCode()).forEach(series::writeCupsEverywhere);

        deleteAsAdmin(supply, community).andExpect(jsonPath("$.purge.outcome").value("COMPLETE"));

        series.datadisMeasurements().forEach(m -> assertEquals(Set.of(other.getCode()), series.cupsValues(m), m));
    }

    @Test
    @DisplayName("SUP-022 SUP-023 a supply without a Shelly prefix sends no Shelly statement, and answers COMPLETE")
    void aSupplyWithoutAPrefixSendsNoShellyStatement() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        Supply supply = createSupply(SupplyMother.random(owner).withShelly(null).build(), owner, community);
        Supply other = createSupply(newMemberOf(community), community);
        series.writeCupsEverywhere(supply.getCode());
        writeEverySeriesOf(other);
        List<String> statements = recordStatements();

        deleteAsAdmin(supply, community)
                .andExpect(jsonPath("$.purge.outcome").value("COMPLETE"))
                .andExpect(jsonPath("$.purge.failedSources").isEmpty());

        assertEquals(6, statements.stream().filter(q -> q.startsWith("DROP SERIES")).count());
        assertTrue(statements.stream().noneMatch(q -> q.contains("shelly_")), statements::toString);
        series.datadisMeasurements().forEach(m -> assertEquals(Set.of(other.getCode()), series.cupsValues(m), m));
        series.shellyMeasurements().forEach(m -> assertEquals(Set.of(prefixOf(other)), series.prefixValues(m), m));
    }

    @Test
    @DisplayName("SUP-022 SUP-023 a code another supply's code shares its 20-character root with, and a prefix another "
            + "supply has, are not purged, and the deletion answers COMPLETE")
    void tagValuesAnotherSupplyUsesAreNotPurged() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community);
        String root = supply.getCode().substring(0, 20);
        // Another border point of the same CUPS root: SUP-007 lets it be registered
        Supply sameRoot = createSupply(SupplyMother.random(owner).withCode(root + "1P")
                .withShelly(new SupplyShelly.Builder().withMqttPrefix(prefixOf(supply)).build()).build(),
                owner, community);
        Supply unrelated = createSupply(newMemberOf(community), community);
        writeEverySeriesOf(supply);
        writeEverySeriesOf(unrelated);
        series.writeCupsEverywhere(sameRoot.getCode());

        deleteAsAdmin(supply, community)
                .andExpect(jsonPath("$.purge.outcome").value("COMPLETE"))
                .andExpect(jsonPath("$.purge.failedSources").isEmpty());

        series.datadisMeasurements().forEach(m -> assertEquals(
                Set.of(supply.getCode(), sameRoot.getCode(), unrelated.getCode()), series.cupsValues(m), m));
        series.shellyMeasurements().forEach(m -> assertEquals(
                Set.of(prefixOf(supply), prefixOf(unrelated)), series.prefixValues(m), m));
    }

    @Test
    @DisplayName("SUP-022 a supply that has the deleted supply's CUPS in its other form, which SUP-007 lets two "
            + "concurrent writes create, keeps the points")
    void aSupplyWithTheSameCupsInItsOtherFormKeepsThePoints() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        Supply supply = createSupply(newMemberOf(community), community);
        // SUP-007 refuses this supply through the service; the repository writes it as the concurrency exception of
        // SUP-007 does, when two creations pass the check at the same time
        Supply twin = createSupplyRepository.create(SupplyMother.random(owner)
                .withCode(supply.getCode().substring(0, 20)).build(), UserId.of(owner.getId()), community.getId());
        supplies.add(twin.getId());
        series.writeCupsEverywhere(supply.getCode());
        series.writeCupsEverywhere(twin.getCode());

        deleteAsAdmin(supply, community).andExpect(jsonPath("$.purge.outcome").value("COMPLETE"));

        series.datadisMeasurements().forEach(m -> assertEquals(Set.of(supply.getCode(), twin.getCode()),
                series.cupsValues(m), m));
    }

    @Test
    @DisplayName("SUP-023 when one consumption measurement fails, the deletion answers PARTIAL with "
            + "DATADIS_CONSUMPTION, purges every other measurement, and logs one ERROR without the CUPS or the prefix")
    void aFailedConsumptionMeasurementIsReportedAsPartial() throws Exception {
        Community community = newCommunity();
        Supply supply = createSupply(newMemberOf(community), community);
        Supply other = createSupply(newMemberOf(community), community);
        writeEverySeriesOf(supply);
        writeEverySeriesOf(other);
        String token = loginAsCommunityAdmin(community.getId());
        List<String> purges = failPurgeOf("datadis_consumption_kwh_month");

        String body;
        List<ILoggingEvent> events;
        try (LogCapture logs = LogCapture.ofRoot()) {
            body = mockMvc.perform(delete(PATH, supply.getId()).header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.purge.outcome").value("PARTIAL"))
                    .andExpect(jsonPath("$.purge.failedSources.length()").value(1))
                    .andExpect(jsonPath("$.purge.failedSources[0]").value("DATADIS_CONSUMPTION"))
                    .andReturn().getResponse().getContentAsString();
            events = logs.allOfThisThread();
        }
        reset(influxDbConnectionManagerSpy);

        assertMatchesContract(mockMvc, objectMapper, "SupplyDeletionResponse", body);
        assertEquals(0, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEquals(1, purges.stream().filter(q -> q.contains("\"datadis_consumption_kwh_month\"")).count(),
                "not retried");
        for (String measurement : series.datadisMeasurements()) {
            Set<String> expected = measurement.equals("datadis_consumption_kwh_month")
                    ? Set.of(supply.getCode(), other.getCode()) : Set.of(other.getCode());
            assertEquals(expected, series.cupsValues(measurement), measurement);
        }
        series.shellyMeasurements().forEach(m -> assertEquals(Set.of(prefixOf(other)), series.prefixValues(m), m));
        List<ILoggingEvent> errors = events.stream().filter(e -> e.getLevel() == Level.ERROR).toList();
        assertEquals(1, errors.size(), errors::toString);
        assertTrue(errors.get(0).getFormattedMessage().contains(supply.getId().toString()));
        assertTrue(errors.get(0).getFormattedMessage().contains("datadis_consumption_kwh_month"));
        assertNoLogCarries(events, supply.getCode(), supply.getCode().substring(0, 20), prefixOf(supply));
    }

    @Test
    @DisplayName("SUP-023 when InfluxDB fails for every statement, the deletion answers FAILED with every source that "
            + "had something to purge, and the supply stays deleted")
    void everyMeasurementFailingIsReportedAsFailed() throws Exception {
        Community community = newCommunity();
        Supply supply = createSupply(newMemberOf(community), community);
        writeEverySeriesOf(supply);
        String token = loginAsCommunityAdmin(community.getId());
        failPurgeOf("");

        String body = mockMvc.perform(delete(PATH, supply.getId()).header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purge.outcome").value("FAILED"))
                .andExpect(jsonPath("$.purge.failedSources.length()").value(3))
                .andExpect(jsonPath("$.purge.failedSources[0]").value("DATADIS_CONSUMPTION"))
                .andExpect(jsonPath("$.purge.failedSources[1]").value("DATADIS_PRODUCTION"))
                .andExpect(jsonPath("$.purge.failedSources[2]").value("SHELLY"))
                .andReturn().getResponse().getContentAsString();
        reset(influxDbConnectionManagerSpy);

        assertMatchesContract(mockMvc, objectMapper, "SupplyDeletionResponse", body);
        assertEquals(0, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEverySeriesRemains(supply);
    }

    @Test
    @DisplayName("SUP-001 SUP-022 a supply registered again with the same CUPS after the deletion shows none of the "
            + "deleted supply's consumption")
    void aSupplyRegisteredAgainStartsEmpty() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        Supply supply = createSupply(owner, community);
        consumptionCodes.add(supply.getCode());
        consumption.writeAt(supply.getCode(), Instant.parse("2025-06-10T10:00:00Z"), 1f, 0f, 0f);
        String months = "/api/v1/supplies/{supplyId}/consumption/datadis/hourly/months";

        deleteAsAdmin(supply, community);
        Supply again = createSupply(SupplyMother.random(owner).withCode(supply.getCode()).build(), owner, community);

        mockMvc.perform(get(months, again.getId()).header(HttpHeaders.AUTHORIZATION, loginUser(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    private ResultActions deleteAsAdmin(Supply supply, Community community)
            throws Exception {
        return mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(community.getId())))
                .andExpect(status().isOk());
    }

    private void writeEverySeriesOf(Supply supply) {
        series.writeCupsEverywhere(supply.getCode());
        series.writePrefixEverywhere(prefixOf(supply));
    }

    private void assertEverySeriesRemains(Supply supply) {
        series.datadisMeasurements().forEach(m -> assertTrue(series.cupsValues(m).contains(supply.getCode()), m));
        series.shellyMeasurements().forEach(m -> assertTrue(series.prefixValues(m).contains(prefixOf(supply)), m));
    }

    private static String prefixOf(Supply supply) {
        return supply.getShelly().getMqttPrefix();
    }

    /**
     * Records every statement sent to InfluxDB from now on.
     */
    private List<String> recordStatements() {
        List<String> statements = new CopyOnWriteArrayList<>();
        doAnswer(invocation -> {
            InfluxDB connection = spy((InfluxDB) invocation.callRealMethod());
            doAnswer(query -> {
                statements.add(query.<Query>getArgument(0).getCommand());
                return query.callRealMethod();
            }).when(connection).query(argThat(q -> q != null));
            return connection;
        }).when(influxDbConnectionManagerSpy).getConnection();
        return statements;
    }

    /**
     * Makes every {@code DROP SERIES} on a measurement named {@code measurement}, or on every measurement when it is
     * empty, fail, and records the {@code DROP SERIES} statements sent. The test resets the spy once its request is
     * answered, so its own cleanup is not refused.
     */
    private List<String> failPurgeOf(String measurement) {
        List<String> purges = new CopyOnWriteArrayList<>();
        doAnswer(invocation -> {
            InfluxDB connection = spy((InfluxDB) invocation.callRealMethod());
            doAnswer(query -> {
                String command = query.<Query>getArgument(0).getCommand();
                purges.add(command);
                if (measurement.isEmpty() || command.startsWith("DROP SERIES FROM \"" + measurement + "\"")) {
                    throw new IllegalStateException("InfluxDB refused " + command);
                }
                return query.callRealMethod();
            }).when(connection).query(argThat(q -> q != null && q.getCommand().startsWith("DROP SERIES")));
            return connection;
        }).when(influxDbConnectionManagerSpy).getConnection();
        return purges;
    }

    private static void assertNoLogCarries(List<ILoggingEvent> events, String... values) {
        for (ILoggingEvent event : events) {
            List<String> texts = new ArrayList<>();
            texts.add(event.getFormattedMessage());
            for (IThrowableProxy t = event.getThrowableProxy(); t != null; t = t.getCause()) {
                texts.add(t.getMessage());
            }
            for (String text : texts) {
                for (String value : values) {
                    assertTrue(text == null || !text.contains(value), () -> "A log line carries a CUPS or a prefix");
                }
            }
        }
    }

    private void transfer(Supply supply, User next, LocalDate effectiveDate, User admin) {
        transferSupplyOwnershipService.transfer(SupplyId.of(supply.getId()),
                UserPersonalId.of(next.getPersonalId()), effectiveDate, UserId.of(admin.getId()));
    }

    @Test
    @DisplayName("SUP-001 deleting a supply a plant is attached to is refused with 409 SUPPLY_HAS_PLANTS, and nothing is "
            + "deleted")
    void deletingASupplyWithAPlantIsRefused() throws Exception {
        Community community = newCommunity();
        Supply supply = createSupply(newMemberOf(community), community);
        Plant plant = newPlant(supply);

        writeEverySeriesOf(supply);

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(community.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].code").value("SUPPLY_HAS_PLANTS"))
                .andExpect(jsonPath("$.errors[0].params.supplyId").value(supply.getId().toString()))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());

        assertEquals(1, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEquals(1, count("SELECT count(*) FROM supplies_contract WHERE supply_id = ?", supply.getId()));
        assertEquals(1, count("SELECT count(*) FROM plants WHERE id = ? AND supply_id = ?", plant.getId(),
                supply.getId()));
        assertEverySeriesRemains(supply);
    }

    @Test
    @DisplayName("SUP-001 deleting a supply a sharing agreement holds coefficients for is refused with 409 "
            + "SUPPLY_HAS_PARTITION_COEFFICIENTS, and nothing is deleted or purged")
    void deletingASupplyWithPartitionCoefficientsIsRefused() throws Exception {
        Community community = newCommunity();
        Supply plantSupply = createSupply(newMemberOf(community), community);
        Plant plant = newPlant(plantSupply);
        Supply supply = createSupply(newMemberOf(community), community);
        SharingAgreement agreement = newAgreement(new SharingAgreement.Builder()
                .withId(UUID.randomUUID())
                .withPlantId(plant.getId())
                .withName("Agreement " + UUID.randomUUID())
                .withStatus(SharingAgreementStatus.DRAFT)
                .withNominalPowerKW(BigDecimal.TEN)
                .withCreatedAt(Instant.now())
                .build());
        SupplyPartitionCoefficient coefficient = saveSupplyPartitionCoefficientRepository.save(
                new SupplyPartitionCoefficient.Builder()
                        .withId(UUID.randomUUID())
                        .withSupplyId(supply.getId())
                        .withPlantId(plant.getId())
                        .withSharingAgreementId(agreement.getId())
                        .withCoefficient(BigDecimal.ONE)
                        .withCreatedAt(Instant.now())
                        .build());

        writeEverySeriesOf(supply);

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(community.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("SUPPLY_HAS_PARTITION_COEFFICIENTS"))
                .andExpect(jsonPath("$.errors[0].params.supplyId").value(supply.getId().toString()));

        assertEquals(1, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEquals(1, count("SELECT count(*) FROM supply_partition_coefficient WHERE id = ? AND supply_id = ?",
                coefficient.getId(), supply.getId()));
        assertEverySeriesRemains(supply);
    }

    @Test
    @DisplayName("SUP-001 once a community admin has deleted their supply, a member's account can be deleted")
    void deletingTheSupplyLetsItsOwnerBeDeleted() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        Supply supply = createSupply(owner, community);
        // No caller may delete another user's account over HTTP (ACC-020), so the account is deleted through the
        // service.
        assertThrows(UserOwnsSuppliesException.class, () -> deleteUserService.delete(UserId.of(owner.getId())));

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(community.getId())))
                .andExpect(status().isOk());
        deleteUserService.delete(UserId.of(owner.getId()));

        assertEquals(0, count("SELECT count(*) FROM users WHERE id = ?", owner.getId()));
    }

    @Test
    @DisplayName("SUP-001 the supply's owner is refused with 403, and nothing is deleted or purged")
    void theOwnerMayNotDeleteTheirSupply() throws Exception {
        Community community = newCommunity();
        User owner = newMemberOf(community);
        Supply supply = createSupply(owner, community);

        writeEverySeriesOf(supply);

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginUser(owner)))
                .andExpect(status().isForbidden());

        assertEquals(1, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEverySeriesRemains(supply);
    }

    @Test
    @DisplayName("SUP-001 an admin of another community is answered 404, and nothing is deleted or purged")
    void anAdminOfAnotherCommunityDoesNotSeeTheSupply() throws Exception {
        Community community = newCommunity();
        Supply supply = createSupply(newMemberOf(community), community);

        writeEverySeriesOf(supply);

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(newCommunity().getId())))
                .andExpect(status().isNotFound());

        assertEquals(1, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEverySeriesRemains(supply);
    }

    @Test
    void deletingAnUnknownSupplyIsReportedAsNotFound() throws Exception {
        mockMvc.perform(delete(PATH, UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, loginAsCommunityAdmin(newCommunity().getId())))
                .andExpect(status().isNotFound());
    }

    /**
     * A platform admin has no access to a supply of a community they do not administer, and is answered like any
     * stranger (authorization policy, "What a platform admin does not get").
     */
    @Test
    @DisplayName("SUP-001 a platform admin who does not administer the community is answered 404, and nothing is "
            + "deleted or purged")
    void aPlatformAdminWhoDoesNotAdministerTheCommunityDoesNotSeeTheSupply() throws Exception {
        Community community = newCommunity();
        Supply supply = createSupply(newMemberOf(community), community);

        writeEverySeriesOf(supply);

        mockMvc.perform(delete(PATH, supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginAsPlatformAdminWithoutMembership()))
                .andExpect(status().isNotFound());

        assertEquals(1, count("SELECT count(*) FROM supplies WHERE id = ?", supply.getId()));
        assertEverySeriesRemains(supply);
    }

    @Test
    @DisplayName("SUP-001 SUP-023 the contract declares the purge result of a deletion and its conflicts")
    void theContractDeclaresTheConflictsOfDeletingASupply() throws Exception {
        String responses = "$.paths['/api/v1/supplies/{supplyId}'].delete.responses";
        mockMvc.perform(get("/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(responses + "['409'].content['application/json'].examples['Has plants']"
                        + ".value.errors[0].code").value("SUPPLY_HAS_PLANTS"))
                .andExpect(jsonPath(responses + "['409'].content['application/json']"
                        + ".examples['Has partition coefficients'].value.errors[0].code")
                        .value("SUPPLY_HAS_PARTITION_COEFFICIENTS"))
                .andExpect(jsonPath(responses + "['404']").exists())
                .andExpect(jsonPath(responses + "['200'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/SupplyDeletionResponse"))
                .andExpect(jsonPath(responses + "['204']").doesNotExist());
    }

    private Community newCommunity() {
        return createCommunityRepository.create(CommunityMother.random().build());
    }

    private User newMemberOf(Community community) {
        User user = UserMother.randomUser();
        user.enable();
        createUserRepository.create(user);
        createMembershipRepository.create(community.getId(), user.getId(), CommunityRole.COMMUNITY_MEMBER);
        return user;
    }

    private Supply createSupply(User owner, Community community) {
        return createSupply(SupplyMother.random(owner).build(), owner, community);
    }

    private Supply createSupply(Supply supply, User owner, Community community) {
        Supply created = createSupplyService.create(supply, UserPersonalId.of(owner.getPersonalId()),
                community.getId());
        supplies.add(created.getId());
        return created;
    }

    /**
     * A platform admin of its own, revoked afterwards: the default one has a fixed personal ID, and a committed copy
     * would make every later test that creates it fail.
     */
    private String loginAsPlatformAdminWithoutMembership() throws Exception {
        User platformAdmin = UserMother.randomUser();
        platformAdmin.enable();
        createUserRepository.create(platformAdmin);
        managePlatformAdminRepository.grant(UserId.of(platformAdmin.getId()));
        platformAdmins.add(UserId.of(platformAdmin.getId()));
        return loginUser(platformAdmin);
    }

    private Plant newPlant(Supply supply) {
        Plant plant = createPlantRepository.create(PlantMother.random(supply).build(), SupplyId.of(supply.getId()));
        plants.add(plant);
        return plant;
    }

    private SharingAgreement newAgreement(SharingAgreement agreement) {
        SharingAgreement created = createSharingAgreementRepository.create(agreement);
        agreements.add(created);
        return created;
    }

    private int count(String sql, Object... parameters) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, parameters);
        return count == null ? 0 : count;
    }
}
