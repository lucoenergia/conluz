package org.lucoenergia.conluz.infrastructure.shared.web.apidocs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Checks an error body against the published OpenAPI document: the {@code RestError} and {@code RestErrorDetail}
 * schemas, and the operation's documented answer for that status. {@link ResponseContractAssertions} does not apply:
 * an error's {@code params} is a free map, whose keys no schema declares.
 */
public final class ErrorContractAssertions {

    private ErrorContractAssertions() {
    }

    /**
     * Asserts that {@code body} matches the published error schemas, that its codes are published ones, and that the
     * operation documents an example of the status with each of its codes, carrying the same param names.
     */
    public static void assertMatchesErrorContract(MockMvc mockMvc, ObjectMapper objectMapper, String operationId,
                                                  int status, String body) throws Exception {
        String document = mockMvc.perform(get("/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertMatchesErrorContract(objectMapper.readTree(document), operationId, status, objectMapper.readTree(body));
    }

    static void assertMatchesErrorContract(JsonNode document, String operationId, int status, JsonNode body) {
        JsonNode schemas = document.path("components").path("schemas");
        assertEquals(propertyNames(schemas.path("RestError")), fieldNames(body));
        JsonNode detailSchema = schemas.path("RestErrorDetail");
        List<String> codes = new ArrayList<>();
        detailSchema.path("properties").path("code").path("enum").forEach(code -> codes.add(code.asText()));
        assertFalse(body.path("errors").isEmpty());

        List<JsonNode> documented = documentedDetails(document, operationId, status);
        for (JsonNode detail : body.path("errors")) {
            assertEquals(propertyNames(detailSchema), fieldNames(detail));
            String code = detail.path("code").asText();
            assertTrue(codes.contains(code), () -> code + " is not a published error code");
            assertTrue(documented.stream().anyMatch(example -> example.path("code").asText().equals(code)
                            && fieldNames(example.path("params")).equals(fieldNames(detail.path("params")))),
                    () -> operationId + " documents no " + status + " example of " + code + " with the params "
                            + fieldNames(detail.path("params")));
        }
    }

    private static List<JsonNode> documentedDetails(JsonNode document, String operationId, int status) {
        List<JsonNode> details = new ArrayList<>();
        document.path("paths").forEach(path -> path.forEach(operation -> {
            if (operationId.equals(operation.path("operationId").asText())) {
                operation.path("responses").path(String.valueOf(status)).path("content")
                        .forEach(media -> media.path("examples").forEach(example ->
                                example.path("value").path("errors").forEach(details::add)));
            }
        }));
        assertFalse(details.isEmpty(), () -> operationId + " documents no " + status + " example");
        return details;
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
}
