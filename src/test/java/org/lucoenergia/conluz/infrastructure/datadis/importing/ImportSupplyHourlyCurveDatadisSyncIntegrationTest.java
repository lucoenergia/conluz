package org.lucoenergia.conluz.infrastructure.datadis.importing;

import org.influxdb.InfluxDB;
import org.influxdb.dto.Query;
import org.influxdb.impl.InfluxDBResultMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.distributor.SupplyDistributor;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileFormat;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.ImportSupplyHourlyCurveService;
import org.lucoenergia.conluz.domain.datadis.DatadisConfig;
import org.lucoenergia.conluz.domain.datadis.SetDatadisConfigurationRepository;
import org.lucoenergia.conluz.domain.shared.SupplyCode;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionInfluxFixture;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionPoint;
import org.lucoenergia.conluz.infrastructure.datadis.config.DatadisConfigEntity;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.InfluxDbConnectionManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lucoenergia.conluz.infrastructure.datadis.importing.HourlyCurveFileBuilder.file;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;

/**
 * Imported hours against a later Datadis synchronisation, over a real PostgreSQL and InfluxDB with only the Datadis
 * API replaced. The community, its configuration and the supply are rolled back; the InfluxDB series are dropped.
 */
@Transactional
class ImportSupplyHourlyCurveDatadisSyncIntegrationTest extends BaseIntegrationTest {

    private static final LocalDate IMPORTED_DAY = LocalDate.of(2025, 11, 10);
    private static final LocalDate OTHER_DAY = LocalDate.of(2025, 11, 11);

    @Autowired
    private ImportSupplyHourlyCurveService importSupplyHourlyCurveService;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private SetDatadisConfigurationRepository setDatadisConfigurationRepository;
    @Autowired
    private InfluxDbConnectionManager influxDbConnectionManager;

    private String cups;

    @AfterEach
    void dropWrittenSeries() {
        if (cups == null) {
            return;
        }
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            for (String measurement : List.of(DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT,
                    DatadisConfigEntity.CONSUMPTION_KWH_MONTH_MEASUREMENT,
                    DatadisConfigEntity.CONSUMPTION_KWH_YEAR_MEASUREMENT)) {
                connection.query(new Query(String.format("DROP SERIES FROM \"%s\" WHERE \"cups\" = '%s'",
                        measurement, cups)));
            }
        }
    }

    @Test
    @DisplayName("HCU-004 AC19 a later Datadis synchronisation that returns imported hours overwrites them, and leaves the hours it does not return")
    void aLaterSyncOverwritesImportedHours() {
        Community community = persistCommunity();
        Supply supply = persistSupply(community);
        importSupplyHourlyCurveService.importFile(SupplyId.of(supply.getId()), HourlyCurveFileFormat.EDISTRIBUCION,
                file(cups).day(IMPORTED_DAY, "E").day(OTHER_DAY, "E").bytes());

        // Datadis returns the first imported day only, with its own values.
        List<DatadisConsumption> datadisDay = new ArrayList<>();
        for (int hour = 1; hour <= 24; hour++) {
            datadisDay.add(DatadisConsumptionInfluxFixture.hourlyRecord(cups, "2025/11/10",
                    String.format("%02d:00", hour), 7f, 0f, 0f));
        }
        doReturn(datadisDay).when(getDatadisConsumptionRepositoryDatadis).getHourlyConsumptionsByMonth(
                any(DatadisConfig.class), anyString(), any(Supply.class), eq(Month.NOVEMBER), eq(2025));
        datadisSyncService.synchronize(community.getId(), IMPORTED_DAY, IMPORTED_DAY, SupplyCode.of(cups));

        List<DatadisConsumptionPoint> points = storedPoints();
        assertThat(points).hasSize(48);
        assertThat(points.subList(0, 24)).allSatisfy(point -> {
            assertThat(point.getConsumptionKWh()).isEqualTo(7.0);
            assertThat(point.getObtainMethod()).isEqualTo("Real");
        });
        assertThat(points.subList(24, 48)).allSatisfy(point -> {
            assertThat(point.getConsumptionKWh()).isLessThan(1.0);
            assertThat(point.getObtainMethod()).isEqualTo("Estimada");
        });
    }

    private List<DatadisConsumptionPoint> storedPoints() {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            return new InfluxDBResultMapper().toPOJO(connection.query(new Query(String.format(
                            "SELECT * FROM \"%s\" WHERE cups = '%s' ORDER BY time ASC",
                            DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT, cups))),
                    DatadisConsumptionPoint.class);
        }
    }

    /**
     * A community with an enabled Datadis configuration, whose login the stubbed authorizer answers.
     */
    private Community persistCommunity() {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        setDatadisConfigurationRepository.setDatadisConfiguration(community.getId(), new DatadisConfig.Builder()
                .setUsername("username")
                .setPassword("password")
                .setBaseUrl(DatadisConfig.DEFAULT_BASE_URL)
                .setEnabled(true)
                .build());
        doReturn("token").when(datadisAuthorizer).getAuthToken(any(DatadisConfig.class));
        return community;
    }

    private Supply persistSupply(Community community) {
        User owner = UserMother.randomUser();
        owner.enable();
        createUserRepository.create(owner);
        Supply supply = SupplyMother.random(owner)
                .withDistributor(new SupplyDistributor.Builder()
                        .withName("EDISTRIBUCION")
                        .withCode("2")
                        .withPointType(5)
                        .build())
                .build();
        Supply created = createSupplyRepository.create(supply, UserId.of(owner.getId()), community.getId());
        cups = created.getCode();
        return created;
    }
}
