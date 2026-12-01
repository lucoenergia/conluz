package org.lucoenergia.conluz.infrastructure.datadis.report;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionInfluxFixture;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.lucoenergia.conluz.infrastructure.shared.security.auth.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lucoenergia.conluz.infrastructure.datadis.DatadisConsumptionInfluxFixture.hourlyRecord;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The community Datadis CSV report end to end over a real PostgreSQL and InfluxDB. The clock is at 2026-11-10 in
 * Madrid, the configured zone. Records are stored through the production Datadis persistence, by the fixture: a lone
 * record goes one hour before its Datadis label.
 *
 * <p>Three supplies are created in descending CUPS order, so an order taken from the database instead of from the
 * CUPS would show.
 */
class GetDatadisConsumptionCsvReportControllerTest extends BaseControllerTest {

    private static final String PATH = "/api/v1/communities/{communityId}/consumption/datadis/report/hourly/csv";
    private static final String SUPPLY_PATH = "/api/v1/supplies/{supplyId}/consumption/datadis/hourly/csv";
    private static final Instant NOW = Instant.parse("2026-11-10T09:30:00Z");
    private static final String BOM = "﻿";
    private static final String HEADER = "cups;date;time;consumptionKWh;obtainMethod;surplusEnergyKWh;"
            + "generationEnergyKWh;selfConsumptionEnergyKWh";

    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private DeleteSupplyRepository deleteSupplyRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private DisableSupplyService disableSupplyService;
    @Autowired
    private DatadisConsumptionInfluxFixture datadis;

    private Community community;
    private User owner;
    private final List<Supply> created = new ArrayList<>();
    /**
     * The community's supplies in ascending CUPS order.
     */
    private String first;
    private String second;
    private String third;
    private Supply secondSupply;

    @BeforeEach
    void setUp() {
        travelTo(NOW);
        // A community of its own: the test commits what it creates, and other tests count the default community's
        // supplies. The supplies are deleted after each test, since other tests count every supply.
        community = createCommunityRepository.create(CommunityMother.random().build());
        owner = UserMother.randomUser();
        owner.enable();
        createUserRepository.create(owner);
        createMembershipRepository.create(community.getId(), owner.getId(), CommunityRole.COMMUNITY_MEMBER);

        List<String> cups = new ArrayList<>(List.of(SupplyMother.randomCups(), SupplyMother.randomCups(),
                SupplyMother.randomCups()));
        cups.sort(null);
        first = cups.get(0);
        second = cups.get(1);
        third = cups.get(2);
        createSupply(third, community);
        secondSupply = createSupply(second, community);
        createSupply(first, community);
    }

    @AfterEach
    void tearDown() {
        for (Supply supply : created) {
            datadis.clear(supply.getCode());
            deleteSupplyRepository.delete(SupplyId.of(supply.getId()));
        }
        created.clear();
    }

    @Test
    @DisplayName("DCX-001 DCX-002 DCX-009 AC1 an admin gets the month as one ; separated UTF-8 CSV with a BOM and CRLF line ends, grouped by supply in ascending CUPS order, chronological within each supply")
    void anAdminGetsTheMonthGroupedBySupply() throws Exception {
        datadis.write(List.of(
                hourlyRecord(third, "2026/09/20", "10:00", 4f, 0f, 0f),
                hourlyRecord(first, "2026/09/30", "24:00", 3f, 0f, 0f),
                hourlyRecord(third, "2026/09/02", "05:00", 5f, 0.5f, 0f),
                hourlyRecord(first, "2026/09/01", "13:00", 0.5f, 0.125f, 0.25f),
                hourlyRecord(first, "2026/09/15", "08:00", 2f, 0.75f, 0f)));

        MockHttpServletResponse response = csv(loginAsCommunityAdmin(community.getId()), "2026-09")
                .andExpect(status().isOk()).andReturn().getResponse();

        assertEquals("text/csv;charset=UTF-8", response.getContentType());
        assertEquals("community-consumptions-2026-09.csv",
                ContentDisposition.parse(response.getHeader(HttpHeaders.CONTENT_DISPOSITION)).getFilename());
        byte[] body = response.getContentAsByteArray();
        assertArrayEquals(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, Arrays.copyOf(body, 3));
        assertEquals(BOM + HEADER + "\r\n"
                        + first + ";2026/09/01;12:00;0,5;Real;0,25;;0,125\r\n"
                        + first + ";2026/09/15;07:00;2;Real;0;;0,75\r\n"
                        + first + ";2026/09/30;23:00;3;Real;0;;0\r\n"
                        + third + ";2026/09/02;04:00;5;Real;0;;0,5\r\n"
                        + third + ";2026/09/20;09:00;4;Real;0;;0\r\n",
                new String(body, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("DCX-001 DCX-002 AC2 a supply's lines in the report are, byte for byte, the lines of its own export for the month")
    void aSupplysLinesAreTheLinesOfItsOwnExport() throws Exception {
        datadis.write(List.of(
                hourlyRecord(first, "2026/09/03", "02:00", 0.0005f, 12.345f, null),
                hourlyRecord(second, "2026/09/30", "24:00", 7f, null, 1f),
                hourlyRecord(second, "2026/09/01", "01:00", 1.25f, 0f, 0f),
                hourlyRecord(third, "2026/09/12", "18:00", 3f, 1f, 0.5f)));
        String token = loginAsCommunityAdmin(community.getId());

        List<String> report = lines(csvBody(token, "2026-09"));

        for (Supply supply : created) {
            List<String> own = lines(new String(mockMvc.perform(get(SUPPLY_PATH, supply.getId())
                            .header(HttpHeaders.AUTHORIZATION, token).queryParam("month", "2026-09"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(),
                    StandardCharsets.UTF_8));
            assertFalse(own.isEmpty());
            assertEquals(own, report.stream().filter(line -> line.startsWith(supply.getCode() + ";")).toList(),
                    supply.getCode());
        }
        assertEquals(4, report.size());
    }

    @Test
    @DisplayName("DCX-003 AC3 startDate and endDate without month, a missing month or a malformed one are a bad request with the standard code")
    void theOldParametersOrABadMonthAreABadRequest() throws Exception {
        String token = loginAsCommunityAdmin(community.getId());
        mockMvc.perform(get(PATH, community.getId()).header(HttpHeaders.AUTHORIZATION, token)
                        .queryParam("startDate", "2026-09-01T00:00:00+02:00")
                        .queryParam("endDate", "2026-09-30T23:00:00+02:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value(nullValue()));
        mockMvc.perform(get(PATH, community.getId()).header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value(nullValue()));
        for (String month : new String[]{"2026-13", "2026-9", "2026/09", "2026-09-01", "september", ""}) {
            csv(token, month)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].code").value(nullValue()));
        }
    }

    @Test
    @DisplayName("DCX-003 AC4 a month after the current one is CONSUMPTION_CSV_MONTH_IN_FUTURE, the current month taken in the application's time zone")
    void aFutureMonthIsRefused() throws Exception {
        String token = loginAsCommunityAdmin(community.getId());
        for (String month : new String[]{"2026-12", "2027-01", "2030-06"}) {
            csv(token, month)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].code").value("CONSUMPTION_CSV_MONTH_IN_FUTURE"));
        }

        // Still November in UTC, already December in Madrid.
        travelTo(Instant.parse("2026-11-30T23:30:00Z"));
        token = loginAsCommunityAdmin(community.getId());
        csv(token, "2026-12").andExpect(status().isOk());
        csv(token, "2027-01")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("CONSUMPTION_CSV_MONTH_IN_FUTURE"));
    }

    @Test
    @DisplayName("DCX-003 AC4 the current month is written with the records stored so far")
    void theCurrentMonthIsAllowed() throws Exception {
        datadis.write(List.of(hourlyRecord(second, "2026/11/09", "21:00", 2f, null, 0f),
                hourlyRecord(first, "2026/11/02", "05:00", 1f, null, 0f)));

        assertEquals(List.of(first + ";2026/11/02;04:00;1;Real;0;;", second + ";2026/11/09;20:00;2;Real;0;;"),
                lines(csvBody(loginAsCommunityAdmin(community.getId()), "2026-11")));
    }

    @Test
    @DisplayName("DCX-003 the month is half-open over its local midnights: the hours just before and just after it are not written")
    void theNeighbouringMonthsHoursAreNotWritten() throws Exception {
        datadis.writeAt(first, List.of(
                Instant.parse("2026-08-31T21:00:00Z"),   // 2026-08-31 23:00 local
                Instant.parse("2026-08-31T22:00:00Z"),   // 2026-09-01 00:00 local
                Instant.parse("2026-09-30T21:00:00Z"),   // 2026-09-30 23:00 local
                Instant.parse("2026-09-30T22:00:00Z")),  // 2026-10-01 00:00 local
                1f, 0f, 0f);

        assertEquals(List.of(
                        first + ";2026/09/01;00:00;1;Real;0;;0",
                        first + ";2026/09/30;23:00;1;Real;0;;0"),
                lines(csvBody(loginAsCommunityAdmin(community.getId()), "2026-09")));
    }

    @Test
    @DisplayName("DCX-004 AC4 a month in which no supply has a record is the header line only")
    void aMonthWithoutRecordsIsTheHeaderOnly() throws Exception {
        datadis.write(List.of(hourlyRecord(first, "2026/08/31", "24:00", 1f, 0f, 0f),
                hourlyRecord(second, "2026/10/01", "01:00", 1f, 0f, 0f)));

        assertEquals(BOM + HEADER + "\r\n", csvBody(loginAsCommunityAdmin(community.getId()), "2026-09"));
    }

    @Test
    @DisplayName("DCX-004 AC4 a supply without records in the month writes no line while another supply's records are written")
    void aSupplyWithoutRecordsInTheMonthWritesNoLine() throws Exception {
        datadis.write(List.of(hourlyRecord(first, "2026/08/31", "24:00", 1f, 0f, 0f),
                hourlyRecord(second, "2026/09/10", "11:00", 2f, 0f, 0f),
                hourlyRecord(second, "2026/09/11", "11:00", 3f, 0f, 0f)));

        assertEquals(List.of(second + ";2026/09/10;10:00;2;Real;0;;0", second + ";2026/09/11;10:00;3;Real;0;;0"),
                lines(csvBody(loginAsCommunityAdmin(community.getId()), "2026-09")));
    }

    @Test
    @DisplayName("DCX-001 AC5 a stored null value is an empty field on a record still written")
    void aNullValueIsAnEmptyField() throws Exception {
        datadis.write(List.of(
                hourlyRecord(first, "2026/09/10", "12:00", 1f, null, 0f),
                hourlyRecord(second, "2026/09/10", "12:00", null, 0.25f, null)));

        assertEquals(List.of(first + ";2026/09/10;11:00;1;Real;0;;", second + ";2026/09/10;11:00;;Real;;;0,25"),
                lines(csvBody(loginAsCommunityAdmin(community.getId()), "2026-09")));
    }

    @Test
    @DisplayName("DCX-009 every supply of the community is written, a disabled one included, and no supply of another community")
    void everySupplyOfTheCommunityAndNoOtherIsWritten() throws Exception {
        Community otherCommunity = createCommunityRepository.create(CommunityMother.random().build());
        User otherOwner = createUserRepository.create(UserMother.randomUser());
        Supply foreign = createSupply(SupplyMother.randomCups(), otherCommunity, otherOwner);
        datadis.write(List.of(hourlyRecord(first, "2026/09/10", "11:00", 1f, 0f, 0f),
                hourlyRecord(second, "2026/09/10", "11:00", 2f, 0f, 0f),
                hourlyRecord(third, "2026/09/10", "11:00", 3f, 0f, 0f),
                hourlyRecord(foreign.getCode(), "2026/09/10", "11:00", 4f, 0f, 0f)));
        disableSupplyService.disable(SupplyId.of(secondSupply.getId()), LocalDate.of(2026, 11, 1), UserId.of(owner.getId()));

        assertEquals(List.of(first + ";2026/09/10;10:00;1;Real;0;;0", second + ";2026/09/10;10:00;2;Real;0;;0",
                        third + ";2026/09/10;10:00;3;Real;0;;0"),
                lines(csvBody(loginAsCommunityAdmin(community.getId()), "2026-09")));
    }

    /**
     * The CSV is a Datadis pass-through and keeps the Datadis names, unlike the consumption series (#460).
     */
    @Test
    @DisplayName("EVL-003 the CSV report keeps the Datadis names in its header")
    void theReportKeepsTheDatadisNames() throws Exception {
        datadis.write(List.of(hourlyRecord(first, "2026/09/10", "11:00", 1f, 0f, 0f)));

        String body = csvBody(loginAsCommunityAdmin(community.getId()), "2026-09");

        assertEquals(BOM + HEADER, body.substring(0, body.indexOf("\r\n")));
    }

    @Test
    @DisplayName("DCX-003 AC7 the 200 and the 400 responses are the ones api-docs publishes for the operation")
    void theResponsesMatchTheContract() throws Exception {
        String token = loginAsCommunityAdmin(community.getId());
        JsonNode document = objectMapper.readTree(mockMvc.perform(get("/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        JsonNode operation = document.path("paths")
                .path("/api/v1/communities/{communityId}/consumption/datadis/report/hourly/csv").path("get");
        assertEquals("getDatadisConsumptionHourlyCsvReport", operation.path("operationId").asText());

        MockHttpServletResponse ok = csv(token, "2026-09").andExpect(status().isOk()).andReturn().getResponse();
        JsonNode csvSchema = operation.path("responses").path("200").path("content").path("text/csv").path("schema");
        assertEquals("string", csvSchema.path("type").asText());
        assertEquals("binary", csvSchema.path("format").asText());
        assertTrue(ok.getContentType().startsWith("text/csv"));

        assertFalse(operation.path("responses").path("400").path("content").path("application/json").isMissingNode());
        JsonNode future = objectMapper.readTree(csv(token, "2027-01").andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString());
        assertMatchesErrorSchemas(document, future);
        assertEquals("CONSUMPTION_CSV_MONTH_IN_FUTURE", future.path("errors").get(0).path("code").asText());
        assertMatchesErrorSchemas(document, objectMapper.readTree(csv(token, "2026-13")
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString()));
    }

    @Test
    @DisplayName("AC6 a member of the community who is not one of its admins is refused with 403")
    void aMemberWhoIsNotAnAdminIsForbidden() throws Exception {
        csv(loginUser(owner), "2026-09")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(HttpStatus.FORBIDDEN.value()));
    }

    @Test
    @DisplayName("AC6 a caller who is not a member of the community, or a community that does not exist, is answered 404")
    void aNonMemberOrAMissingCommunityIsNotFound() throws Exception {
        Community otherCommunity = createCommunityRepository.create(CommunityMother.random().build());
        String otherAdmin = loginAsCommunityAdmin(otherCommunity.getId());

        csv(otherAdmin, "2026-09")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(HttpStatus.NOT_FOUND.value()));
        mockMvc.perform(get(PATH, UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, otherAdmin)
                        .queryParam("month", "2026-09"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("AC6 a request without a token, with a wrong one or with an expired one is answered 401")
    void aMissingWrongOrExpiredTokenIsUnauthorized() throws Exception {
        String expiredToken = JwtAuthenticationFilter.AUTHORIZATION_HEADER_PREFIX
                + "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiQURNSU4iLCJzdWIiOiJiMTFlMTgxNS1mNzE0LTRmNGEtOGZjMS0yNjQxM2FmM2YzYmIiLCJpYXQiOjE3MDQyNzkzNzIsImV4cCI6MTcwNDI4MTE3Mn0.xvJF4LjS7oIcMUXjI7WbHkuxTnmuJn-3JVcwWm6qbok";
        for (String token : new String[]{null, JwtAuthenticationFilter.AUTHORIZATION_HEADER_PREFIX + "wrong",
                expiredToken}) {
            MockHttpServletRequestBuilder request = get(PATH, community.getId()).queryParam("month", "2026-09");
            if (token != null) {
                request.header(HttpHeaders.AUTHORIZATION, token);
            }
            mockMvc.perform(request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(HttpStatus.UNAUTHORIZED.value()))
                    .andExpect(jsonPath("$.message").isNotEmpty())
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }
    }

    /**
     * The operation's 400 publishes the shared error example without a schema, so the body is checked against the
     * published {@code RestError} and {@code RestErrorDetail} schemas, as for the per-supply export.
     */
    private static void assertMatchesErrorSchemas(JsonNode document, JsonNode body) {
        JsonNode schemas = document.path("components").path("schemas");
        assertEquals(propertyNames(schemas.path("RestError")), fieldNames(body));
        JsonNode detailSchema = schemas.path("RestErrorDetail");
        List<String> codes = new ArrayList<>();
        detailSchema.path("properties").path("code").path("enum").forEach(code -> codes.add(code.asText()));
        assertFalse(body.path("errors").isEmpty());
        for (JsonNode detail : body.path("errors")) {
            assertEquals(propertyNames(detailSchema), fieldNames(detail));
            assertTrue(detail.path("code").isNull() || codes.contains(detail.path("code").asText()),
                    () -> detail.path("code") + " is not a published error code");
        }
    }

    private static Set<String> propertyNames(JsonNode schema) {
        Set<String> names = new TreeSet<>();
        schema.path("properties").fieldNames().forEachRemaining(names::add);
        assertFalse(names.isEmpty());
        return names;
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new TreeSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private Supply createSupply(String cups, Community target) {
        return createSupply(cups, target, owner);
    }

    private Supply createSupply(String cups, Community target, User supplyOwner) {
        Supply supply = createSupplyRepository.create(SupplyMother.random(supplyOwner).withCode(cups).withEnabled(true).build(),
                UserId.of(supplyOwner.getId()), target.getId());
        created.add(supply);
        return supply;
    }

    private ResultActions csv(String token, String month) throws Exception {
        return mockMvc.perform(get(PATH, community.getId()).header(HttpHeaders.AUTHORIZATION, token)
                .queryParam("month", month));
    }

    private String csvBody(String token, String month) throws Exception {
        return new String(csv(token, month).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * The record lines, without the BOM, the header and the final line end.
     */
    private static List<String> lines(String body) {
        assertTrue(body.startsWith(BOM + HEADER + "\r\n"));
        assertTrue(body.endsWith("\r\n"));
        assertFalse(body.replace("\r\n", "").contains("\n"));
        List<String> lines = new ArrayList<>(List.of(body.split("\r\n")));
        lines.remove(0);
        return lines;
    }
}
