package org.lucoenergia.conluz.infrastructure.datadis.get;

import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.distributor.SupplyDistributor;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.datadis.DatadisConfig;
import org.lucoenergia.conluz.domain.datadis.DatadisTokenRejectedException;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.LogCapture;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisAuthorizer;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisDateTimeConverter;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisParams;
import org.lucoenergia.conluz.infrastructure.shared.web.rest.ConluzRestClientBuilder;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Duration;
import java.time.Month;
import java.util.List;
import java.util.UUID;

class GetDatadisConsumptionRepositoryRestTest {

    private static final String ACCOUNT_NIF = "accountNif";
    private static final UUID COMMUNITY_ID = UUID.randomUUID();

    private static final DatadisConfig CONFIG = new DatadisConfig.Builder()
            .setUsername(ACCOUNT_NIF)
            .setBaseUrl(DatadisConfig.DEFAULT_BASE_URL)
            .setCommunityId(COMMUNITY_ID)
            .build();
    private static final String BEARER_TOKEN = "Bearer testToken";

    private ConluzRestClientBuilder conluzRestClientBuilder;
    private GetConsumptionFromDatadisRepositoryRest repository;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        conluzRestClientBuilder = Mockito.mock(ConluzRestClientBuilder.class);
        DatadisDateTimeConverter datadisDateTimeConverter = Mockito.mock(DatadisDateTimeConverter.class);
        // A real authorizer, so requiresAuthorizedNif uses the real NIF comparison; the client never logs in
        DatadisAuthorizer datadisAuthorizer = new DatadisAuthorizer(Mockito.mock(ConluzRestClientBuilder.class));
        repository = new GetConsumptionFromDatadisRepositoryRest(objectMapper, datadisAuthorizer, conluzRestClientBuilder,
                datadisDateTimeConverter);
    }

    private Supply supplyOwnedBy(String personalId) {
        return new Supply.Builder()
                .withCode("ES0031300329693002BQ0F")
                .withCommunity(new Community.Builder().withId(COMMUNITY_ID).build())
                .withUser(new User.Builder().personalId(personalId).build())
                .withDistributor(new SupplyDistributor.Builder()
                        .withCode("distributorCode")
                        .withPointType(5)
                        .build())
                .build();
    }

    /**
     * Captures the URL of the request issued to Datadis for the given supply. The response is
     * stubbed as an empty successful body so the flow reaches the HTTP client.
     */
    private String captureRequestUrl(Supply supply) throws IOException {
        OkHttpClient client = Mockito.mock(OkHttpClient.class);
        Call call = Mockito.mock(Call.class);
        Response response = Mockito.mock(Response.class);
        ResponseBody body = Mockito.mock(ResponseBody.class);
        Mockito.when(conluzRestClientBuilder.build(false, Duration.ofSeconds(60))).thenReturn(client);
        Mockito.when(client.newCall(Mockito.any(Request.class))).thenReturn(call);
        Mockito.when(call.execute()).thenReturn(response);
        Mockito.when(response.isSuccessful()).thenReturn(true);
        Mockito.when(response.code()).thenReturn(200);
        Mockito.when(response.body()).thenReturn(body);
        Mockito.when(body.string()).thenReturn("[]");

        repository.getHourlyConsumptionsByMonth(CONFIG, BEARER_TOKEN, supply, Month.APRIL, 2023);

        ArgumentCaptor<Request> requestCaptor = ArgumentCaptor.forClass(Request.class);
        Mockito.verify(client).newCall(requestCaptor.capture());
        Assertions.assertEquals(BEARER_TOKEN, requestCaptor.getValue().header("Authorization"));
        return requestCaptor.getValue().url().toString();
    }

    @Test
    @DisplayName("DHI-005 a 401 from Datadis is thrown as a rejected token, for the caller to log in again")
    void aRejectedTokenIsThrown() throws IOException {
        OkHttpClient client = Mockito.mock(OkHttpClient.class);
        Call call = Mockito.mock(Call.class);
        Response response = Mockito.mock(Response.class);
        Mockito.when(conluzRestClientBuilder.build(false, Duration.ofSeconds(60))).thenReturn(client);
        Mockito.when(client.newCall(Mockito.any(Request.class))).thenReturn(call);
        Mockito.when(call.execute()).thenReturn(response);
        Mockito.when(response.code()).thenReturn(401);
        Mockito.when(response.isSuccessful()).thenReturn(false);

        Assertions.assertThrows(DatadisTokenRejectedException.class, () -> repository.getHourlyConsumptionsByMonth(
                CONFIG, BEARER_TOKEN, supplyOwnedBy(ACCOUNT_NIF), Month.APRIL, 2023));
    }

    @Test
    void testAuthorizedNifIsOmittedWhenSupplyOwnerMatchesDatadisAccount() throws IOException {
        // The supply owner NIF equals the Datadis account username, so no authorizedNif is sent.
        String url = captureRequestUrl(supplyOwnedBy(ACCOUNT_NIF));

        Assertions.assertFalse(url.contains(DatadisParams.AUTHORIZED_NIF));
    }

    @Test
    void testAuthorizedNifIsAddedWhenSupplyOwnerDiffersFromDatadisAccount() throws IOException {
        // The supply owner NIF differs from the Datadis account username, so authorizedNif is sent
        // and equals the owner NIF.
        String ownerNif = "differentOwnerNif";
        String url = captureRequestUrl(supplyOwnedBy(ownerNif));

        Assertions.assertTrue(url.contains(DatadisParams.AUTHORIZED_NIF + "=" + ownerNif));
    }

    @Test
    void testGetMonthlyConsumptionWithUnsuccessfulResponseAndEmptyBody() throws IOException {
        // Assemble
        final Supply supply = supplyOwnedBy("differentOwnerNif");
        final Month month = Month.APRIL;
        final int year = 2023;

        OkHttpClient client = Mockito.mock(OkHttpClient.class);
        Call call = Mockito.mock(Call.class);
        Response response = Mockito.mock(Response.class);
        ResponseBody body = Mockito.mock(ResponseBody.class);
        Mockito
                .when(conluzRestClientBuilder.build(false, Duration.ofSeconds(60)))
                .thenReturn(client);
        Mockito.when(client.newCall(Mockito.any(Request.class))).thenReturn(call);
        Mockito.when(call.execute()).thenReturn(response);
        Mockito.when(response.isSuccessful()).thenReturn(false);
        Mockito.when(response.code()).thenReturn(429);
        Mockito.when(response.body()).thenReturn(body);
        Mockito.when(body.string()).thenReturn("Consulta ya realizada en las últimas 24 horas.");

        // Act & Assert
        Assertions.assertDoesNotThrow(() -> repository.getHourlyConsumptionsByMonth(CONFIG, BEARER_TOKEN, supply, month, year));
    }

    @Test
    void testGetMonthlyConsumptionWithSuccessfulResponse() throws IOException {
        // Assemble
        final Supply supply = supplyOwnedBy(ACCOUNT_NIF);
        final Month month = Month.APRIL;
        final int year = 2023;

        OkHttpClient client = Mockito.mock(OkHttpClient.class);
        Call call = Mockito.mock(Call.class);
        Response response = Mockito.mock(Response.class);
        ResponseBody body = Mockito.mock(ResponseBody.class);
        Mockito
                .when(conluzRestClientBuilder.build(false, Duration.ofSeconds(60)))
                .thenReturn(client);
        Mockito.when(client.newCall(Mockito.any(Request.class))).thenReturn(call);
        Mockito.when(call.execute()).thenReturn(response);
        Mockito.when(response.isSuccessful()).thenReturn(true);
        Mockito.when(response.code()).thenReturn(200);
        Mockito.when(response.body()).thenReturn(body);
        Mockito.when(body.string()).thenReturn("""
                [ {
                   "cups" : "ES0031300329693002BQ0F",
                   "date" : "2023/10/01",
                   "time" : "01:00",
                   "consumptionKWh" : 0.012,
                   "obtainMethod" : "Real",
                   "surplusEnergyKWh" : 0.10,
                   "generationEnergyKWh" : 0.20,
                   "selfConsumptionEnergyKWh" : 0.40
                 }, {
                   "cups" : "ES0031300329693002BQ0F",
                   "date" : "2023/10/01",
                   "time" : "02:00",
                   "consumptionKWh" : 0.03,
                   "obtainMethod" : "Real",
                   "surplusEnergyKWh" : 0.0,
                   "generationEnergyKWh" : 0.0,
                   "selfConsumptionEnergyKWh" : 0.0
                 }, {
                   "cups" : "ES0031300329693002BQ0F",
                   "date" : "2023/10/01",
                   "time" : "03:00",
                   "consumptionKWh" : 0.026,
                   "obtainMethod" : "Real",
                   "surplusEnergyKWh" : 0.0,
                   "generationEnergyKWh" : 0.0,
                   "selfConsumptionEnergyKWh" : 0.0
                 }]
                """);

        // Act & Assert
        List<DatadisConsumption> result = repository.getHourlyConsumptionsByMonth(CONFIG, BEARER_TOKEN, supply, month, year);

        Assertions.assertFalse(result.isEmpty());
        Assertions.assertEquals(3, result.size());

        Assertions.assertEquals("ES0031300329693002BQ0F", result.get(0).getCups());
        Assertions.assertEquals("2023/10/01", result.get(0).getDate());
        Assertions.assertEquals("01:00", result.get(0).getTime());
        Assertions.assertEquals(0.012f, result.get(0).getConsumptionKWh());
        Assertions.assertEquals("Real", result.get(0).getObtainMethod());
        Assertions.assertEquals(0.10f, result.get(0).getSurplusEnergyKWh());
        Assertions.assertEquals(0.20f, result.get(0).getGenerationEnergyKWh());
        Assertions.assertEquals(0.40f, result.get(0).getSelfConsumptionEnergyKWh());

        Assertions.assertEquals("ES0031300329693002BQ0F", result.get(2).getCups());
        Assertions.assertEquals("2023/10/01", result.get(2).getDate());
        Assertions.assertEquals("03:00", result.get(2).getTime());
        Assertions.assertEquals(0.026f, result.get(2).getConsumptionKWh());
        Assertions.assertEquals("Real", result.get(2).getObtainMethod());
        Assertions.assertEquals(0.0f, result.get(2).getSurplusEnergyKWh());
        Assertions.assertEquals(0.0f, result.get(2).getGenerationEnergyKWh());
        Assertions.assertEquals(0.0f, result.get(2).getSelfConsumptionEnergyKWh());
    }


    @Test
    void testGetHourlyConsumptionWithUnsuccessfulResponse() throws IOException {
        // Assemble
        final Supply supply = supplyOwnedBy(ACCOUNT_NIF);
        final Month month = Month.APRIL;
        final int year = 2023;

        OkHttpClient client = Mockito.mock(OkHttpClient.class);
        Call call = Mockito.mock(Call.class);
        Response response = Mockito.mock(Response.class);
        Mockito
                .when(conluzRestClientBuilder.build(false, Duration.ofSeconds(60)))
                .thenReturn(client);
        Mockito.when(client.newCall(Mockito.any(Request.class))).thenReturn(call);
        Mockito.when(call.execute()).thenReturn(response);
        Mockito.when(response.isSuccessful()).thenReturn(false);

        // Act
        List<DatadisConsumption> result = repository.getHourlyConsumptionsByMonth(CONFIG, BEARER_TOKEN, supply, month, year);

        // Assert
        Assertions.assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("DHI-009 a failed read of a supply disabled today is logged at DEBUG, with its id and community, and "
            + "the CUPS Datadis echoes redacted")
    void aFailedReadOfADisabledSupplyIsLoggedAtDebug() throws IOException {
        Supply supply = supplyOwnedBy(ACCOUNT_NIF, false);
        answerWith(500, "No tiene permisos para el CUPS " + supply.getCode().toLowerCase());

        List<ILoggingEvent> events = logsOf(() -> repository.getHourlyConsumptionsByMonth(CONFIG, BEARER_TOKEN,
                supply, Month.APRIL, 2023));

        ILoggingEvent failure = failureOf(events, "Unable to get consumptions for supply");
        Assertions.assertEquals(Level.DEBUG, failure.getLevel());
        Assertions.assertTrue(failure.getFormattedMessage().contains(supply.getId().toString()));
        Assertions.assertTrue(failure.getFormattedMessage().contains(COMMUNITY_ID.toString()));
        Assertions.assertTrue(failure.getFormattedMessage().contains("<cups>"), failure::getFormattedMessage);
        assertNoWarningAndNoCups(events, supply);
    }

    @Test
    @DisplayName("DHI-009 a failed read of a supply enabled today keeps its ERROR, with the CUPS Datadis echoes "
            + "redacted")
    void aFailedReadOfAnEnabledSupplyIsLoggedAtError() throws IOException {
        Supply supply = supplyOwnedBy(ACCOUNT_NIF, true);
        answerWith(500, "No tiene permisos para el CUPS " + supply.getCode());

        List<ILoggingEvent> events = logsOf(() -> repository.getHourlyConsumptionsByMonth(CONFIG, BEARER_TOKEN,
                supply, Month.APRIL, 2023));

        ILoggingEvent failure = failureOf(events, "Unable to get consumptions for supply");
        Assertions.assertEquals(Level.ERROR, failure.getLevel());
        Assertions.assertTrue(failure.getFormattedMessage().contains(COMMUNITY_ID.toString()));
        assertNoCups(events, supply);
    }

    @Test
    @DisplayName("DHI-009 a read that cannot reach Datadis is logged by the exception's type, never its message, at "
            + "DEBUG for a supply disabled today and at ERROR for an enabled one")
    void aReadThatCannotReachDatadisIsLoggedByTheExceptionsType() throws IOException {
        for (boolean enabled : List.of(false, true)) {
            Supply supply = supplyOwnedBy(ACCOUNT_NIF, enabled);
            OkHttpClient client = Mockito.mock(OkHttpClient.class);
            Call call = Mockito.mock(Call.class);
            Mockito.when(conluzRestClientBuilder.build(false, Duration.ofSeconds(60))).thenReturn(client);
            Mockito.when(client.newCall(Mockito.any(Request.class))).thenReturn(call);
            // OkHttp's messages can name the request's URL, which holds the CUPS.
            Mockito.when(call.execute()).thenThrow(new IOException("unexpected end of stream on "
                    + DatadisConfig.DEFAULT_BASE_URL + "?cups=" + supply.getCode()));

            List<ILoggingEvent> events = logsOf(() -> repository.getHourlyConsumptionsByMonth(CONFIG, BEARER_TOKEN,
                    supply, Month.APRIL, 2023));

            ILoggingEvent failure = failureOf(events, "Unable to get consumptions from datadis");
            Assertions.assertEquals(enabled ? Level.ERROR : Level.DEBUG, failure.getLevel());
            Assertions.assertTrue(failure.getFormattedMessage().endsWith(": IOException"),
                    failure::getFormattedMessage);
            Assertions.assertNull(failure.getThrowableProxy());
            assertNoCups(events, supply);
        }
    }

    private Supply supplyOwnedBy(String personalId, boolean enabled) {
        return new Supply.Builder()
                .withId(UUID.randomUUID())
                .withCode("ES0000000000000000AA0F")
                .withEnabled(enabled)
                .withCommunity(new Community.Builder().withId(COMMUNITY_ID).build())
                .withUser(new User.Builder().personalId(personalId).build())
                .withDistributor(new SupplyDistributor.Builder()
                        .withCode("distributorCode")
                        .withPointType(5)
                        .build())
                .build();
    }

    /**
     * Datadis answers every request with {@code code} and {@code body}.
     */
    private void answerWith(int code, String body) throws IOException {
        OkHttpClient client = Mockito.mock(OkHttpClient.class);
        Call call = Mockito.mock(Call.class);
        Response response = Mockito.mock(Response.class);
        ResponseBody responseBody = Mockito.mock(ResponseBody.class);
        Mockito.when(conluzRestClientBuilder.build(false, Duration.ofSeconds(60))).thenReturn(client);
        Mockito.when(client.newCall(Mockito.any(Request.class))).thenReturn(call);
        Mockito.when(call.execute()).thenReturn(response);
        Mockito.when(response.isSuccessful()).thenReturn(false);
        Mockito.when(response.code()).thenReturn(code);
        Mockito.when(response.body()).thenReturn(responseBody);
        Mockito.when(responseBody.string()).thenReturn(body);
    }

    /**
     * Everything the repository logs while {@code read} runs, DEBUG included.
     */
    private static List<ILoggingEvent> logsOf(Runnable read) {
        Logger logger = (Logger) LoggerFactory.getLogger(GetConsumptionFromDatadisRepositoryRest.class);
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        try (LogCapture logs = LogCapture.of(GetConsumptionFromDatadisRepositoryRest.class)) {
            read.run();
            return logs.all();
        } finally {
            logger.setLevel(previousLevel);
        }
    }

    private static ILoggingEvent failureOf(List<ILoggingEvent> events, String prefix) {
        List<ILoggingEvent> failures = events.stream()
                .filter(event -> event.getMessage().startsWith(prefix))
                .toList();
        Assertions.assertEquals(1, failures.size(), () -> "failures: " + events);
        return failures.get(0);
    }

    private static void assertNoWarningAndNoCups(List<ILoggingEvent> events, Supply supply) {
        Assertions.assertTrue(events.stream().noneMatch(event -> event.getLevel().isGreaterOrEqual(Level.WARN)),
                () -> "a warning or an error was logged: " + events);
        assertNoCups(events, supply);
    }

    private static void assertNoCups(List<ILoggingEvent> events, Supply supply) {
        for (ILoggingEvent event : events) {
            String logged = event.getFormattedMessage().toLowerCase();
            Assertions.assertFalse(logged.contains(supply.getCode().toLowerCase()), () -> "the CUPS was logged: "
                    + event.getFormattedMessage());
        }
    }
}
