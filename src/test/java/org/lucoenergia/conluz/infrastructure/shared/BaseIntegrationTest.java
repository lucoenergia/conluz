package org.lucoenergia.conluz.infrastructure.shared;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.auth.throttle.AuthenticationThrottleService;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisMonthlyAggregationService;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisYearlyAggregationService;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisMonthlyAggregationRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.get.GetConsumptionFromDatadisRepository;
import org.lucoenergia.conluz.domain.datadis.sync.DatadisSyncService;
import org.lucoenergia.conluz.domain.production.datadis.aggregate.DatadisProductionMonthlyAggregationService;
import org.lucoenergia.conluz.domain.production.datadis.aggregate.DatadisProductionYearlyAggregationService;
import org.lucoenergia.conluz.domain.production.huawei.aggregate.HuaweiProductionMonthlyAggregationService;
import org.lucoenergia.conluz.domain.production.huawei.aggregate.HuaweiProductionYearlyAggregationService;
import org.lucoenergia.conluz.domain.production.sharingagreement.MaterializeSharingAgreementCoefficientsService;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.AuthenticationThrottleCounters;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisAuthorizer;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.InfluxDbConnectionManager;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.MockInfluxDbConfiguration;
import org.lucoenergia.conluz.infrastructure.shared.security.FastPasswordEncoderTestConfiguration;
import org.lucoenergia.conluz.infrastructure.shared.time.MutableClock;
import org.lucoenergia.conluz.infrastructure.shared.time.MutableClockConfiguration;
import org.lucoenergia.conluz.infrastructure.shared.web.rest.ConluzRestClientBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.InfluxDBContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * MockMvc is configured here, not only in {@link BaseControllerTest}: a test configuration that differs only by it
 * would be a second Spring context, started once in every test fork.
 *
 * <p>{@link CommittedDataGuard} fails a test class that leaves committed rows or InfluxDB series behind.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(CommittedDataGuard.class)
@ActiveProfiles({"test"})
@Import({MutableClockConfiguration.class, FastPasswordEncoderTestConfiguration.class})
public abstract class BaseIntegrationTest {

    /**
     * Shared by every Spring test context in the run, each with its own connection pool; see
     * {@code application-test.properties} for how its connection limit is sized. The command keeps the image's
     * default {@code fsync=off}, which setting a command would otherwise drop.
     */
    static final PostgreSQLContainer<?> POSTGRES_CONTAINER = new PostgreSQLContainer<>("postgres:16")
            .withDatabaseName("test_db")
            .withUsername("luz")
            .withPassword("blank")
            .withCommand("postgres", "-c", "fsync=off", "-c", "max_connections=250");

    static final InfluxDBContainer<?> INFLUX_DB_CONTAINER = new InfluxDBContainer<>(
            DockerImageName.parse("influxdb:1.8")
    )
            .withDatabase(MockInfluxDbConfiguration.INFLUX_DB_NAME)
            .withUsername("luz")
            .withPassword("blank")
//            .withAdmin("luz")
//            .withAdminPassword("blank")
            .waitingFor(Wait.forHttp("/ping").forStatusCode(204));

    @BeforeAll
    static void setupOnce() {
        if (!POSTGRES_CONTAINER.isRunning()) {
            POSTGRES_CONTAINER.start();
        }
        if (!INFLUX_DB_CONTAINER.isRunning()) {
            INFLUX_DB_CONTAINER.start();
        }
    }

    /*
     * The beans a test replaces are declared here, once, as spies, never as mocks in the test class. An unstubbed spy
     * calls the real bean and is reset after every test, so a test that does not stub it sees the real bean; a test
     * that needs a mock's behaviour stubs the spy (doNothing, doReturn, doThrow). Every test class then shares one set
     * of replaced beans and so one Spring context, instead of starting a context of its own in every test fork.
     */
    @MockitoSpyBean
    protected DatadisSyncService datadisSyncService;
    @MockitoSpyBean
    protected DatadisMonthlyAggregationService datadisMonthlyAggregationService;
    @MockitoSpyBean
    protected DatadisYearlyAggregationService datadisYearlyAggregationService;
    @MockitoSpyBean
    protected DatadisMonthlyAggregationRepository datadisMonthlyAggregationRepository;
    @MockitoSpyBean
    protected DatadisProductionMonthlyAggregationService datadisProductionMonthlyAggregationService;
    @MockitoSpyBean
    protected DatadisProductionYearlyAggregationService datadisProductionYearlyAggregationService;
    @MockitoSpyBean
    protected HuaweiProductionMonthlyAggregationService huaweiProductionMonthlyAggregationService;
    @MockitoSpyBean
    protected HuaweiProductionYearlyAggregationService huaweiProductionYearlyAggregationService;
    @MockitoSpyBean
    protected MaterializeSharingAgreementCoefficientsService materializeSharingAgreementCoefficientsService;
    @MockitoSpyBean
    protected GetConsumptionFromDatadisRepository getDatadisConsumptionRepositoryDatadis;
    @MockitoSpyBean
    protected DatadisAuthorizer datadisAuthorizer;
    @MockitoSpyBean
    protected ConluzRestClientBuilder conluzRestClientBuilder;
    @MockitoSpyBean
    protected PasswordEncoder passwordEncoder;
    @MockitoSpyBean
    protected UserDetailsService userDetailsService;
    @MockitoSpyBean
    protected InfluxDbConnectionManager influxDbConnectionManagerSpy;
    @MockitoSpyBean
    protected DeleteSupplyRepository deleteSupplyRepositorySpy;

    @Autowired
    private MutableClock startClock;
    @Autowired
    private AuthenticationThrottleService startThrottleService;

    /**
     * Every test starts at the same instant, whatever ran before it in the same application context, with no
     * failed authentication attempt counted. The counters live in memory and are shared by the whole context, and
     * a window opened by an earlier test would otherwise still be open after the clock goes back.
     */
    @BeforeEach
    void startAtTheSameInstantWithNoFailedAuthenticationAttempts() {
        startClock.setInstant(MutableClockConfiguration.START);
        AuthenticationThrottleCounters.clearAll(startThrottleService);
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES_CONTAINER::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES_CONTAINER::getUsername);
        registry.add("spring.datasource.password", POSTGRES_CONTAINER::getPassword);

        registry.add("spring.influxdb.url", INFLUX_DB_CONTAINER::getUrl);
        registry.add("spring.influxdb.username", INFLUX_DB_CONTAINER::getUsername);
        registry.add("spring.influxdb.password", INFLUX_DB_CONTAINER::getPassword);
        registry.add("spring.influxdb.database", INFLUX_DB_CONTAINER::getDatabase);
    }
}
