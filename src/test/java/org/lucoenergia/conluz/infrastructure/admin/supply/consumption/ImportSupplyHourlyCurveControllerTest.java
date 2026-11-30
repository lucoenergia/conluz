package org.lucoenergia.conluz.infrastructure.admin.supply.consumption;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import com.fasterxml.jackson.databind.JsonNode;
import org.influxdb.InfluxDB;
import org.influxdb.dto.Query;
import org.influxdb.dto.QueryResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.ManagePlatformAdminRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.persist.PersistDatadisConsumptionRepository;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.domain.production.plant.PlantMother;
import org.lucoenergia.conluz.domain.production.plant.create.CreatePlantRepository;
import org.lucoenergia.conluz.domain.production.plant.delete.DeletePlantRepository;
import org.lucoenergia.conluz.domain.shared.PlantId;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.LogCapture;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionInfluxFixture;
import org.lucoenergia.conluz.infrastructure.datadis.config.DatadisConfigEntity;
import org.lucoenergia.conluz.infrastructure.datadis.importing.HourlyCurveFileBuilder;
import org.lucoenergia.conluz.infrastructure.datadis.importing.ImportSupplyHourlyCurveServiceImpl;
import org.lucoenergia.conluz.infrastructure.production.datadis.DatadisProductionMeasurements;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.InfluxDbConnectionManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.lucoenergia.conluz.infrastructure.datadis.importing.HourlyCurveFileBuilder.file;
import static org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ResponseContractAssertions.assertMatchesContract;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The hourly curve import end to end over a real PostgreSQL and InfluxDB. The clock is at 2026-11-20 in Madrid, the
 * configured zone. The supply lives in a community of its own and is deleted after each test, with every series the
 * import writes for it. All CUPS are invented.
 */
class ImportSupplyHourlyCurveControllerTest extends BaseControllerTest {

    private static final String PATH = "/api/v1/supplies/{supplyId}/consumption/hourly/import";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final Instant NOW = Instant.parse("2026-11-20T09:30:00Z");
    private static final List<String> MEASUREMENTS = List.of(
            DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT,
            DatadisConfigEntity.CONSUMPTION_KWH_MONTH_MEASUREMENT,
            DatadisConfigEntity.CONSUMPTION_KWH_YEAR_MEASUREMENT,
            DatadisProductionMeasurements.PRODUCTION_KWH_MEASUREMENT,
            DatadisProductionMeasurements.PRODUCTION_KWH_MONTH_MEASUREMENT,
            DatadisProductionMeasurements.PRODUCTION_KWH_YEAR_MEASUREMENT);

    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private DeleteSupplyRepository deleteSupplyRepository;
    @Autowired
    private CreatePlantRepository createPlantRepository;
    @Autowired
    private DeletePlantRepository deletePlantRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private ManagePlatformAdminRepository managePlatformAdminRepository;
    @Autowired
    private PersistDatadisConsumptionRepository persistDatadisConsumptionRepository;
    @Autowired
    private DatadisConsumptionInfluxFixture datadis;
    @Autowired
    private InfluxDbConnectionManager influxDbConnectionManager;

    private final List<UserId> platformAdmins = new ArrayList<>();

    private Community community;
    private User owner;
    private Supply supply;
    private Plant plant;
    private String cups;
    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        travelTo(NOW);
        // A community of its own: the test commits what it creates, and other tests count the default community's
        // supplies. The supply, and its plant if any, are deleted after each test, since other tests count them.
        community = createCommunityRepository.create(CommunityMother.random().build());
        owner = UserMother.randomUser();
        owner.enable();
        createUserRepository.create(owner);
        createMembershipRepository.create(community.getId(), owner.getId(), CommunityRole.COMMUNITY_MEMBER);
        supply = createSupplyRepository.create(SupplyMother.random(owner).build(), UserId.of(owner.getId()),
                community.getId());
        cups = supply.getCode();
        admin = loginAsCommunityAdmin(community.getId());
    }

    @AfterEach
    void tearDown() {
        platformAdmins.forEach(managePlatformAdminRepository::revoke);
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            for (String measurement : MEASUREMENTS) {
                connection.query(new Query(String.format("DROP SERIES FROM \"%s\" WHERE \"cups\" = '%s'",
                        measurement, cups)));
            }
        }
        if (plant != null) {
            deletePlantRepository.delete(PlantId.of(plant.getId()));
        }
        deleteSupplyRepository.delete(SupplyId.of(supply.getId()));
    }

    // --- HCU-001 ---

    @Test
    @DisplayName("HCU-001 AC1 a valid October 2026 file stores 745 hours from 2026-09-30T22:00Z to 2026-10-31T22:00Z, and answers the month half-open")
    void octoberIsStoredAndAnswered() throws Exception {
        String body = upload(admin, file(cups).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startDate").value("2026-10-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.endDate").value("2026-11-01T00:00:00+01:00"))
                .andExpect(jsonPath("$.hours").value(745))
                .andReturn().getResponse().getContentAsString();

        List<Map<String, Object>> points = points(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, cups);
        assertThat(points).hasSize(745);
        assertThat(points.get(0).get("time")).isEqualTo("2026-09-30T22:00:00Z");
        assertThat(points.get(744).get("time")).isEqualTo("2026-10-31T22:00:00Z");
        // The 25th hour of the day the clocks go back has its own instant.
        assertThat(points).extracting(point -> point.get("time")).contains("2026-10-25T00:00:00Z", "2026-10-25T01:00:00Z");

        JsonNode document = objectMapper.readTree(mockMvc.perform(get("/api-docs")).andReturn().getResponse()
                .getContentAsString());
        assertMatchesContract(document, "ImportSupplyHourlyCurveResponse", objectMapper.readTree(body));
    }

    @Test
    @DisplayName("HCU-001 AC3 a file with the 20-character form of the supply's CUPS stores its hours under the stored code")
    void theShortFormIsStoredUnderTheStoredCode() throws Exception {
        String shortForm = cups.substring(0, 20);

        upload(admin, file(shortForm).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 2)))
                .andExpect(status().isOk());

        assertThat(points(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, cups)).hasSize(48);
        assertThat(points(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, shortForm)).isEmpty();
    }

    @Test
    @DisplayName("HCU-001 AC14 R hours are stored as Real and E hours as Estimada")
    void obtainMethodIsStoredAsDatadisStoresIt() throws Exception {
        upload(admin, file(cups).day(LocalDate.of(2026, 10, 1), "R").day(LocalDate.of(2026, 10, 2), "E"))
                .andExpect(status().isOk());

        List<Map<String, Object>> points = points(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, cups);
        assertThat(points.subList(0, 24)).allSatisfy(point -> assertThat(point.get("obtain_method")).isEqualTo("Real"));
        assertThat(points.subList(24, 48)).allSatisfy(point -> assertThat(point.get("obtain_method")).isEqualTo("Estimada"));
    }

    @Test
    @DisplayName("HCU-001 a file skipping a day answers the period from its first day to its last, with only the hours it has")
    void aFileWithAGapAnswersItsWholePeriod() throws Exception {
        upload(admin, file(cups).day(LocalDate.of(2026, 10, 1)).day(LocalDate.of(2026, 10, 3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startDate").value("2026-10-01T00:00:00+02:00"))
                .andExpect(jsonPath("$.endDate").value("2026-10-04T00:00:00+02:00"))
                .andExpect(jsonPath("$.hours").value(48));

        assertThat(points(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, cups)).hasSize(48);
    }

    @Test
    @DisplayName("HCU-001 DHI-003 AC15 a plant's own supply gets production at the instants of its consumption, and its consumption with surplus 0")
    void aPlantSupplyGetsProduction() throws Exception {
        givenPlant();

        upload(admin, file(cups).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 2))).andExpect(status().isOk());

        List<Map<String, Object>> consumption = points(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, cups);
        List<Map<String, Object>> production = points(DatadisProductionMeasurements.PRODUCTION_KWH_MEASUREMENT, cups);
        assertThat(production).extracting(point -> point.get("time"))
                .containsExactlyElementsOf(consumption.stream().map(point -> point.get("time")).toList());
        assertThat(consumption).allSatisfy(point -> assertThat(point.get("surplus_energy_kwh")).isEqualTo(0.0));
        // The 5th hour's surplus, 0.005 kWh, is its production.
        assertThat((Double) production.get(4).get("production_kwh")).isCloseTo(0.005, within(1e-6));
    }

    // --- HCU-002 ---

    @Test
    @DisplayName("HCU-002 AC4 a row with another CUPS is refused with its line and without any CUPS, and nothing is stored")
    void anotherCupsIsRefused() throws Exception {
        HourlyCurveFileBuilder builder = file(cups).day(LocalDate.of(2026, 10, 1)).hours(LocalDate.of(2026, 10, 2), 1, 23, "R");
        int line = builder.nextLine();
        builder.row("ES0031999999999999ZZ0F", "02/10/2026", "24", "0,1", "0,0", "0,0", "R");

        String body = upload(admin, builder)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].code").value("HOURLY_CURVE_FILE_CUPS_MISMATCH"))
                .andExpect(jsonPath("$.errors[0].params.line").value(String.valueOf(line)))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("ES0031999999999999ZZ").doesNotContain(cups.substring(0, 20));
        assertNothingStored();
    }

    @Test
    @DisplayName("HCU-002 AC5 a day with one row too few is refused, and nothing of the file is stored, its complete days included")
    void aDayWithTooFewRowsIsRefused() throws Exception {
        upload(admin, file(cups).day(LocalDate.of(2026, 10, 1)).hours(LocalDate.of(2026, 10, 2), 1, 23, "R"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("HOURLY_CURVE_FILE_DAY_HOURS_INVALID"))
                .andExpect(jsonPath("$.errors[0].params.found").value("23"))
                .andExpect(jsonPath("$.errors[0].params.expected").value("24"));

        assertNothingStored();
    }

    @Test
    @DisplayName("HCU-002 AC6 one invalid value in the last row stores nothing of the file")
    void anInvalidLastRowStoresNothing() throws Exception {
        HourlyCurveFileBuilder builder = file(cups).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 3))
                .hours(LocalDate.of(2026, 10, 4), 1, 23, "R")
                .row(cups, "04/10/2026", "24", "0,1", "0,0", "-0,5", "R");

        upload(admin, builder)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("HOURLY_CURVE_FILE_VALUE_INVALID"))
                .andExpect(jsonPath("$.errors[0].params.column").value("AE_AUTOCONS_kWh"));

        assertNothingStored();
    }

    @Test
    @DisplayName("HCU-002 AC7 30 invalid rows are answered with exactly 20 entries, under a summary counting all 30")
    void atMostTwentyRowErrorsAreReturned() throws Exception {
        HourlyCurveFileBuilder builder = file(cups);
        for (int hour = 1; hour <= 24; hour++) {
            builder.row(cups, "01/10/2026", String.valueOf(hour), "0,1", "0,0", "0,0", "X");
        }
        for (int hour = 1; hour <= 24; hour++) {
            builder.row(cups, "02/10/2026", String.valueOf(hour), "0,1", "0,0", "0,0", hour <= 6 ? "X" : "R");
        }

        upload(admin, builder, "en")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The file has 30 invalid rows or days; the first 20 are listed."))
                .andExpect(jsonPath("$.errors.length()").value(20))
                .andExpect(jsonPath("$.errors[0].params.line").value("2"))
                .andExpect(jsonPath("$.errors[19].params.line").value("21"));

        assertNothingStored();
    }

    @Test
    @DisplayName("HCU-002 a complete list of invalid rows has the summary without the truncation, in the caller's language")
    void aCompleteListHasTheShortSummary() throws Exception {
        HourlyCurveFileBuilder builder = file(cups).day(LocalDate.of(2026, 10, 1)).hours(LocalDate.of(2026, 10, 2), 1, 22, "R");

        upload(admin, builder, "en")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The file has 1 invalid rows or days."));
        upload(admin, builder, "es")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("El fichero tiene 1 filas o días no válidos."))
                .andExpect(jsonPath("$.errors[0].message").value(
                        "Línea 26: el día 2026-10-02 debe tener exactamente una fila por cada una de sus 24 horas, "
                                + "numeradas del 1 al 24; tiene 22 filas."));
    }

    @Test
    @DisplayName("HCU-002 AC8 a file with the current local day is refused, and nothing is stored")
    void theCurrentDayIsRefused() throws Exception {
        upload(admin, file(cups).day(LocalDate.of(2026, 11, 19)).day(LocalDate.of(2026, 11, 20)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].code").value("HOURLY_CURVE_FILE_DAY_NOT_ENDED"))
                .andExpect(jsonPath("$.errors[0].params.date").value("2026-11-20"));

        assertNothingStored();
    }

    @Test
    @DisplayName("HCU-002 AC9 a Facturaluz file declared as EDISTRIBUCION is refused with the single format code, and nothing is stored")
    void anotherFormatIsRefused() throws Exception {
        upload(admin, file(cups, "CUPS;Fecha;Hora;Consumo_kWh;Metodo_obtencion").line(cups + ";01/10/2026;1;0,690;R"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].code").value("HOURLY_CURVE_FILE_HEADER_INVALID"));

        assertNothingStored();
    }

    @Test
    @DisplayName("HCU-002 AC11 an empty file is refused with its code")
    void anEmptyFileIsRefused() throws Exception {
        mockMvc.perform(request(new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0]))
                        .param("format", "EDISTRIBUCION").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("HOURLY_CURVE_FILE_EMPTY"));
    }

    @Test
    @DisplayName("HCU-001 AC10 a missing format, or one outside the enum, is refused, and nothing is stored")
    void aMissingOrUnknownFormatIsRefused() throws Exception {
        MockMultipartFile valid = csv(file(cups).day(LocalDate.of(2026, 10, 1)));

        mockMvc.perform(request(valid).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());
        mockMvc.perform(request(valid).param("format", "IDE").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());

        assertNothingStored();
    }

    @Test
    @DisplayName("HCU-001 AC13 a request without the file part is refused")
    void aMissingFileIsRefused() throws Exception {
        mockMvc.perform(multipart(PATH, supply.getId()).param("format", "EDISTRIBUCION")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());
    }

    // --- HCU-003 and the scope of DCA-001..003 ---

    @Test
    @DisplayName("HCU-003 DCA-001 DCA-003 AC16 a file from 2023-03-15 to 2023-04-10 leaves 2023-03, 2023-04 and 2023 equal to the sum of every stored hour, outside the re-sync window")
    void touchedMonthsAndYearAreRecomputed() throws Exception {
        // Hours already stored earlier in March, and a stale monthly total the file must replace.
        datadis.writeAt(cups, hours(Instant.parse("2023-02-28T23:00:00Z"), 24 * 14), 1f, 0.5f, 0.25f);
        datadis.writeMonthlyAggregate(cups, YearMonth.of(2023, 3), MADRID, 999, 999, 999);

        upload(admin, file(cups).days(LocalDate.of(2023, 3, 15), LocalDate.of(2023, 4, 10)))
                .andExpect(status().isOk());

        for (YearMonth month : List.of(YearMonth.of(2023, 3), YearMonth.of(2023, 4))) {
            assertPreAggregateIsTheSum(DatadisConfigEntity.CONSUMPTION_KWH_MONTH_MEASUREMENT,
                    DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, "consumption_kwh", start(month), start(month.plusMonths(1)));
            assertPreAggregateIsTheSum(DatadisConfigEntity.CONSUMPTION_KWH_MONTH_MEASUREMENT,
                    DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, "self_consumption_energy_kwh", start(month), start(month.plusMonths(1)));
        }
        assertPreAggregateIsTheSum(DatadisConfigEntity.CONSUMPTION_KWH_YEAR_MEASUREMENT,
                DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, "consumption_kwh", start(YearMonth.of(2023, 1)), start(YearMonth.of(2024, 1)));
    }

    @Test
    @DisplayName("HCU-003 DCA-002 DCA-003 AC16 a plant supply's file across two months and two years recomputes their consumption and production totals")
    void aPlantSupplysMonthsAndYearsAreRecomputed() throws Exception {
        givenPlant();

        upload(admin, file(cups).days(LocalDate.of(2023, 12, 30), LocalDate.of(2024, 1, 2)))
                .andExpect(status().isOk());

        for (YearMonth month : List.of(YearMonth.of(2023, 12), YearMonth.of(2024, 1))) {
            assertPreAggregateIsTheSum(DatadisConfigEntity.CONSUMPTION_KWH_MONTH_MEASUREMENT,
                    DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, "consumption_kwh", start(month), start(month.plusMonths(1)));
            assertPreAggregateIsTheSum(DatadisProductionMeasurements.PRODUCTION_KWH_MONTH_MEASUREMENT,
                    DatadisProductionMeasurements.PRODUCTION_KWH_MEASUREMENT, "production_kwh", start(month), start(month.plusMonths(1)));
        }
        for (int year : List.of(2023, 2024)) {
            assertPreAggregateIsTheSum(DatadisConfigEntity.CONSUMPTION_KWH_YEAR_MEASUREMENT,
                    DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, "consumption_kwh", start(YearMonth.of(year, 1)), start(YearMonth.of(year + 1, 1)));
            assertPreAggregateIsTheSum(DatadisProductionMeasurements.PRODUCTION_KWH_YEAR_MEASUREMENT,
                    DatadisProductionMeasurements.PRODUCTION_KWH_MEASUREMENT, "production_kwh", start(YearMonth.of(year, 1)), start(YearMonth.of(year + 1, 1)));
        }
    }

    // --- HCU-AE-1 and HCU-005 ---

    @Test
    @DisplayName("HCU-AE-1 AC18 an hour stored with a generation value keeps it, while its consumption, surplus, self-consumption and obtain method are overwritten")
    void aStoredGenerationSurvives() throws Exception {
        Instant firstHour = Instant.parse("2026-09-30T22:00:00Z");
        DatadisConsumption stored = new DatadisConsumption();
        stored.setCups(cups);
        stored.setConsumptionKWh(9f);
        stored.setSurplusEnergyKWh(8f);
        stored.setSelfConsumptionEnergyKWh(7f);
        stored.setGenerationEnergyKWh(5f);
        stored.setObtainMethod("Real");
        persistDatadisConsumptionRepository.persistHourlyConsumptions(List.of(new DatadisHourlyRecord<>(firstHour, stored)));

        upload(admin, file(cups).day(LocalDate.of(2026, 10, 1), "E")).andExpect(status().isOk());

        Map<String, Object> point = points(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, cups).get(0);
        assertThat(point.get("time")).isEqualTo("2026-09-30T22:00:00Z");
        assertThat((Double) point.get("generation_energy_kwh")).isEqualTo(5.0);
        assertThat((Double) point.get("consumption_kwh")).isCloseTo(0.01, within(1e-6));
        assertThat((Double) point.get("surplus_energy_kwh")).isCloseTo(0.001, within(1e-6));
        assertThat((Double) point.get("self_consumption_energy_kwh")).isCloseTo(0.0001, within(1e-6));
        assertThat(point.get("obtain_method")).isEqualTo("Estimada");
    }

    @Test
    @DisplayName("HCU-005 AC17 a failing re-aggregation still answers 200 and is logged at ERROR with the supply id and periods, with no CUPS anywhere")
    void aFailingReaggregationStillAnswers200() throws Exception {
        doThrow(new IllegalStateException("query failed: WHERE cups = '" + cups + "'"))
                .when(datadisMonthlyAggregationRepository).aggregateMonthlyConsumption(any(Supply.class), any(Month.class), org.mockito.ArgumentMatchers.anyInt());

        try (LogCapture logs = LogCapture.ofRoot()) {
            upload(admin, file(cups).days(LocalDate.of(2026, 9, 30), LocalDate.of(2026, 10, 1)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.hours").value(48));

            List<ILoggingEvent> events = logs.allOfThisThread();
            assertThat(events).filteredOn(event -> event.getLevel() == Level.ERROR
                            && event.getLoggerName().equals(ImportSupplyHourlyCurveServiceImpl.class.getName()))
                    .hasSize(2)
                    .allSatisfy(event -> assertThat(event.getFormattedMessage())
                            .contains(supply.getId().toString())
                            .contains("touched months [2026-09, 2026-10], touched years [2026]"));
            assertNoCups(events);
        }
        assertThat(points(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, cups)).hasSize(48);
    }

    // --- SUP-008 access and the capability ---

    @Test
    @DisplayName("HCU-001 AC20 SUP-008 the owner is answered 403, a non-member, an admin of another community and a platform admin without membership 404, no token 401")
    void accessFollowsSup008() throws Exception {
        Map<String, Integer> expected = new LinkedHashMap<>();
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("owner", loginUser(owner));
        expected.put("owner", 403);
        tokens.put("member of another community", loginAsCommunityMember(
                createCommunityRepository.create(CommunityMother.random().build()).getId()));
        expected.put("member of another community", 404);
        tokens.put("admin of another community", loginAsCommunityAdmin(
                createCommunityRepository.create(CommunityMother.random().build()).getId()));
        expected.put("admin of another community", 404);
        tokens.put("platform admin without membership", loginAsPlatformAdminWithoutMembership());
        expected.put("platform admin without membership", 404);
        tokens.put("no token", null);
        expected.put("no token", 401);

        for (Map.Entry<String, String> caller : tokens.entrySet()) {
            MockMultipartHttpServletRequestBuilder request = request(csv(file(cups).day(LocalDate.of(2026, 10, 1))));
            request.param("format", "EDISTRIBUCION");
            if (caller.getValue() != null) {
                request.header(HttpHeaders.AUTHORIZATION, caller.getValue());
            }
            int status = mockMvc.perform(request).andReturn().getResponse().getStatus();
            assertThat(status).as(caller.getKey()).isEqualTo(expected.get(caller.getKey()));
        }
        assertNothingStored();
    }

    @Test
    @DisplayName("HCU-001 AC21 canImportHourlyCurve is true for a community admin of the supply's community and false for its owner")
    void theCapabilityFollowsTheGuard() throws Exception {
        mockMvc.perform(get("/api/v1/supplies/{supplyId}", supply.getId()).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capabilities.canImportHourlyCurve").value(true));
        mockMvc.perform(get("/api/v1/supplies/{supplyId}", supply.getId())
                        .header(HttpHeaders.AUTHORIZATION, loginUser(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capabilities.canImportHourlyCurve").value(false));
    }

    private ResultActions upload(String token, HourlyCurveFileBuilder builder) throws Exception {
        return mockMvc.perform(request(csv(builder)).param("format", "EDISTRIBUCION")
                .header(HttpHeaders.AUTHORIZATION, token));
    }

    private ResultActions upload(String token, HourlyCurveFileBuilder builder, String language) throws Exception {
        return mockMvc.perform(request(csv(builder)).param("format", "EDISTRIBUCION")
                .header(HttpHeaders.AUTHORIZATION, token).header(HttpHeaders.ACCEPT_LANGUAGE, language));
    }

    private MockMultipartHttpServletRequestBuilder request(MockMultipartFile file) {
        return multipart(PATH, supply.getId()).file(file);
    }

    private static MockMultipartFile csv(HourlyCurveFileBuilder builder) {
        return new MockMultipartFile("file", "curve_horaria.csv", "text/csv", builder.bytes());
    }

    private void givenPlant() {
        plant = createPlantRepository.create(PlantMother.random(supply).build(), SupplyId.of(supply.getId()));
    }

    private void assertNothingStored() {
        for (String measurement : MEASUREMENTS) {
            assertThat(points(measurement, cups)).as(measurement).isEmpty();
        }
    }

    /**
     * The stored pre-aggregate starting at {@code from} equals the sum of the field over every stored hour from
     * {@code from} to {@code to}.
     */
    private void assertPreAggregateIsTheSum(String preAggregate, String hourly, String field, Instant from, Instant to) {
        Map<String, Object> point = points(preAggregate, cups).stream()
                .filter(candidate -> candidate.get("time").equals(from.toString()))
                .findFirst().orElseThrow(() -> new AssertionError("No " + preAggregate + " point at " + from));
        double sum = points(hourly, cups).stream()
                .filter(hour -> !Instant.parse((String) hour.get("time")).isBefore(from)
                        && Instant.parse((String) hour.get("time")).isBefore(to))
                .mapToDouble(hour -> (Double) hour.get(field)).sum();
        assertThat(sum).as("hours of %s from %s", hourly, from).isPositive();
        assertThat((Double) point.get(field)).as("%s %s at %s", preAggregate, field, from).isCloseTo(sum, within(1e-4));
    }

    private static Instant start(YearMonth month) {
        return month.atDay(1).atStartOfDay(MADRID).toInstant();
    }

    private static List<Instant> hours(Instant first, int count) {
        List<Instant> hours = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            hours.add(first.plusSeconds(3600L * i));
        }
        return hours;
    }

    private List<Map<String, Object>> points(String measurement, String tag) {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            QueryResult result = connection.query(new Query(String.format(
                    "SELECT * FROM \"%s\" WHERE \"cups\" = '%s' ORDER BY time ASC", measurement, tag)));
            List<Map<String, Object>> rows = new ArrayList<>();
            if (result.getResults() == null || result.getResults().get(0).getSeries() == null) {
                return rows;
            }
            for (QueryResult.Series series : result.getResults().get(0).getSeries()) {
                for (List<Object> values : series.getValues()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 0; i < series.getColumns().size(); i++) {
                        row.put(series.getColumns().get(i), values.get(i));
                    }
                    rows.add(row);
                }
            }
            return rows;
        }
    }

    /**
     * Neither the message of any event nor the message or stack trace of an exception attached to it carries the
     * CUPS, in either of its forms.
     */
    private void assertNoCups(List<ILoggingEvent> events) {
        String shortForm = cups.substring(0, 20);
        for (ILoggingEvent event : events) {
            List<String> texts = new ArrayList<>(List.of(event.getFormattedMessage()));
            for (IThrowableProxy proxy = event.getThrowableProxy(); proxy != null; proxy = proxy.getCause()) {
                texts.add(String.valueOf(proxy.getMessage()));
                for (StackTraceElementProxy element : proxy.getStackTraceElementProxyArray()) {
                    texts.add(element.getSTEAsString());
                }
            }
            assertThat(texts).as(event.getLoggerName()).allSatisfy(text -> assertThat(text).doesNotContain(shortForm));
        }
    }

    /**
     * A platform admin with a personal ID of their own, revoked after the test: this test commits what it creates.
     */
    private String loginAsPlatformAdminWithoutMembership() throws Exception {
        User platformAdmin = UserMother.randomUser();
        platformAdmin.enable();
        createUserRepository.create(platformAdmin);
        managePlatformAdminRepository.grant(UserId.of(platformAdmin.getId()));
        platformAdmins.add(UserId.of(platformAdmin.getId()));
        return loginUser(platformAdmin);
    }
}
