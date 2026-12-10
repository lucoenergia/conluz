package org.lucoenergia.conluz.infrastructure.shared.web.rest;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.DatadisSupply;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.distributor.SupplyDistributor;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.datadis.DatadisConfig;
import org.lucoenergia.conluz.domain.production.huawei.HourlyProduction;
import org.lucoenergia.conluz.domain.production.huawei.HuaweiConfig;
import org.lucoenergia.conluz.domain.production.huawei.RealTimeProduction;
import org.lucoenergia.conluz.domain.production.plant.Plant;
import org.lucoenergia.conluz.infrastructure.admin.supply.get.GetSupplyRepositoryDatadisRest;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisAuthorizer;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisDateTimeConverter;
import org.lucoenergia.conluz.infrastructure.datadis.get.GetConsumptionFromDatadisRepositoryRest;
import org.lucoenergia.conluz.infrastructure.production.huawei.HuaweiAuthorizer;
import org.lucoenergia.conluz.infrastructure.production.huawei.get.GetHuaweiHourlyProductionRepositoryRest;
import org.lucoenergia.conluz.infrastructure.production.huawei.get.GetHuaweiRealTimeProductionRepositoryRest;
import org.lucoenergia.conluz.infrastructure.shared.time.DateConverter;
import org.lucoenergia.conluz.infrastructure.shared.time.TimeConfiguration;
import org.lucoenergia.conluz.infrastructure.shared.web.ApplicationJsonMapper;
import org.mockito.Mockito;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.time.Month;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * How the Datadis and Huawei clients read an answer, with the JSON mapper Spring Boot configures from the
 * application's properties, the one the clients are given in production: a field the client does not know is
 * ignored, and an answer that is not JSON is logged and gives no result, as with Jackson 2 (#679). The application's
 * own requests are read with {@code fail-on-unknown-properties}, so an unknown field in a provider's answer is only
 * ignored where the client says so.
 */
class ProviderAnswerParsingTest {

    private static final String NOT_JSON = "<html>Service unavailable</html>";

    private static JsonMapper applicationMapper;

    private final ConluzRestClientBuilder conluzRestClientBuilder = Mockito.mock(ConluzRestClientBuilder.class);
    private final OkHttpClient client = Mockito.mock(OkHttpClient.class);

    @BeforeAll
    static void buildTheApplicationMapper() {
        applicationMapper = ApplicationJsonMapper.build();
        // Otherwise an unknown field would be ignored whatever the client says
        assertThat(applicationMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)).isTrue();
    }

    @BeforeEach
    void answerThroughAMockedClient() {
        when(conluzRestClientBuilder.build()).thenReturn(client);
        when(conluzRestClientBuilder.build(false, Duration.ofSeconds(60))).thenReturn(client);
    }

    // --- Datadis supplies ---

    private static final String DATADIS_SUPPLIES = """
            [{"address":"Calle 1","cups":"ES0000000000000001AA","postalCode":"28001","province":"Madrid",
              "municipality":"Madrid","validDateFrom":"2024/01/01","validDateTo":"","pointType":5,
              "distributor":"Distributor","distributorCode":"2"%s}]
            """;

    @Test
    void aDatadisSupplyWithAnUnknownFieldIsReadAsWithoutIt() throws IOException {
        List<DatadisSupply> known = datadisSupplies(DATADIS_SUPPLIES.formatted(""));
        List<DatadisSupply> withUnknown = datadisSupplies(DATADIS_SUPPLIES.formatted(",\"newField\":\"value\""));

        assertThat(known).hasSize(1);
        assertThat(withUnknown).usingRecursiveComparison().isEqualTo(known);
    }

    @Test
    void datadisSuppliesThatAreNotJsonGiveNone() throws IOException {
        assertThat(datadisSupplies(NOT_JSON)).isEmpty();
    }

    private List<DatadisSupply> datadisSupplies(String body) throws IOException {
        answer(body);
        return new GetSupplyRepositoryDatadisRest(applicationMapper, datadisAuthorizer(), conluzRestClientBuilder)
                .getSuppliesByUser(datadisConfig(), "Bearer token", new User.Builder().personalId("account").build());
    }

    // --- Datadis consumptions ---

    private static final String DATADIS_CONSUMPTIONS = """
            [{"cups":"ES0000000000000001AA","date":"2024/04/01","time":"01:00","consumptionKWh":0.25,
              "obtainMethod":"Real","surplusEnergyKWh":0.0,"generationEnergyKWh":0.0,
              "selfConsumptionEnergyKWh":0.0%s}]
            """;

    @Test
    void aDatadisConsumptionWithAnUnknownFieldIsReadAsWithoutIt() throws IOException {
        List<DatadisConsumption> known = datadisConsumptions(DATADIS_CONSUMPTIONS.formatted(""));
        List<DatadisConsumption> withUnknown =
                datadisConsumptions(DATADIS_CONSUMPTIONS.formatted(",\"newField\":\"value\""));

        assertThat(known).hasSize(1);
        assertThat(withUnknown).usingRecursiveComparison().isEqualTo(known);
    }

    @Test
    void datadisConsumptionsThatAreNotJsonGiveNone() throws IOException {
        assertThat(datadisConsumptions(NOT_JSON)).isEmpty();
    }

    private List<DatadisConsumption> datadisConsumptions(String body) throws IOException {
        answer(body);
        Supply supply = new Supply.Builder()
                .withCode("ES0000000000000001AA")
                .withCommunity(new Community.Builder().withId(UUID.randomUUID()).build())
                .withUser(new User.Builder().personalId("account").build())
                .withDistributor(new SupplyDistributor.Builder().withCode("2").withPointType(5).build())
                .build();
        return new GetConsumptionFromDatadisRepositoryRest(applicationMapper, datadisAuthorizer(),
                conluzRestClientBuilder, Mockito.mock(DatadisDateTimeConverter.class))
                .getHourlyConsumptionsByMonth(datadisConfig(), "Bearer token", supply, Month.APRIL, 2024);
    }

    // --- Huawei real-time production ---

    private static final String HUAWEI_REAL_TIME = """
            {"success":true,"failCode":0,"message":null%s,
             "params":{"stationCodes":"STATION","currentTime":1750627686362},
             "data":[{"stationCode":"STATION","dataItemMap":{"real_health_state":"3","day_power":"10000",
               "total_power":"900.000","day_income":"0.000","month_power":"900.000","total_income":"2088.000"}}]}
            """;

    @Test
    void aHuaweiRealTimeAnswerWithAnUnknownFieldIsReadAsWithoutIt() throws IOException {
        List<RealTimeProduction> known = huaweiRealTime(HUAWEI_REAL_TIME.formatted(""));
        List<RealTimeProduction> withUnknown = huaweiRealTime(HUAWEI_REAL_TIME.formatted(",\"newField\":\"value\""));

        assertThat(known).hasSize(1);
        assertThat(withUnknown).usingRecursiveComparison().isEqualTo(known);
    }

    @Test
    void aHuaweiRealTimeAnswerThatIsNotJsonGivesNone() throws IOException {
        assertThat(huaweiRealTime(NOT_JSON)).isEmpty();
    }

    private List<RealTimeProduction> huaweiRealTime(String body) throws IOException {
        answer(body);
        return new GetHuaweiRealTimeProductionRepositoryRest(applicationMapper, huaweiAuthorizer(),
                conluzRestClientBuilder, dateConverter())
                .getRealTimeProduction(List.of(station()), HuaweiConfig.DEFAULT_BASE_URL);
    }

    // --- Huawei hourly production ---

    private static final String HUAWEI_HOURLY = """
            {"success":true,"failCode":0,"message":null%s,
             "params":{"stationCodes":"STATION","currentTime":1750627686362},
             "data":[{"stationCode":"STATION","collectTime":1501873200000,"dataItemMap":{"radiation_intensity":500,
               "theory_power":12.5,"inverter_power":10,"ongrid_power":20,"power_profit":5}}]}
            """;

    @Test
    void aHuaweiHourlyAnswerWithAnUnknownFieldIsReadAsWithoutIt() throws IOException {
        List<HourlyProduction> known = huaweiHourly(HUAWEI_HOURLY.formatted(""));
        List<HourlyProduction> withUnknown = huaweiHourly(HUAWEI_HOURLY.formatted(",\"newField\":\"value\""));

        assertThat(known).hasSize(1);
        assertThat(withUnknown).usingRecursiveComparison().isEqualTo(known);
    }

    @Test
    void aHuaweiHourlyAnswerThatIsNotJsonGivesNone() throws IOException {
        assertThat(huaweiHourly(NOT_JSON)).isEmpty();
    }

    private List<HourlyProduction> huaweiHourly(String body) throws IOException {
        answer(body);
        OffsetDateTime day = OffsetDateTime.parse("2017-08-04T00:00:00Z");
        return new GetHuaweiHourlyProductionRepositoryRest(applicationMapper, huaweiAuthorizer(),
                conluzRestClientBuilder, dateConverter())
                .getHourlyProductionByDateInterval(List.of(station()), day, day, HuaweiConfig.DEFAULT_BASE_URL);
    }

    // --- helpers ---

    private void answer(String body) throws IOException {
        Call call = Mockito.mock(Call.class);
        Response response = Mockito.mock(Response.class);
        ResponseBody responseBody = Mockito.mock(ResponseBody.class);
        when(client.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(response);
        when(response.isSuccessful()).thenReturn(true);
        when(response.code()).thenReturn(200);
        when(response.body()).thenReturn(responseBody);
        when(responseBody.string()).thenReturn(body);
    }

    private static DatadisConfig datadisConfig() {
        return new DatadisConfig.Builder()
                .setUsername("account")
                .setBaseUrl(DatadisConfig.DEFAULT_BASE_URL)
                .setCommunityId(UUID.randomUUID())
                .build();
    }

    private static DatadisAuthorizer datadisAuthorizer() {
        return new DatadisAuthorizer(Mockito.mock(ConluzRestClientBuilder.class));
    }

    private static HuaweiAuthorizer huaweiAuthorizer() {
        HuaweiAuthorizer authorizer = Mockito.mock(HuaweiAuthorizer.class);
        when(authorizer.getAuthToken()).thenReturn("TOKEN");
        return authorizer;
    }

    private static DateConverter dateConverter() {
        TimeConfiguration timeConfiguration = Mockito.mock(TimeConfiguration.class);
        when(timeConfiguration.getZoneId()).thenReturn(ZoneId.of("Europe/Madrid"));
        return new DateConverter(timeConfiguration);
    }

    private static Plant station() {
        return new Plant.Builder().withProviderCode("STATION").build();
    }
}
