package org.lucoenergia.conluz.infrastructure.shared.web;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The health endpoint answers only the application's status, and publishes no liveness or readiness probe, which
 * Spring Boot 4 would otherwise turn on (#679).
 */
class HealthEndpointTest extends BaseControllerTest {

    @Test
    void healthAnswersOnlyTheStatus() throws Exception {
        String body = mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(body).propertyNames()).containsExactly("status");
    }

    @Test
    void noProbeIsPublished() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isNotFound());
    }
}
