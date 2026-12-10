package org.lucoenergia.conluz.infrastructure.shared.web;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every response is labelled UTF-8, the error a filter writes before any controller runs included: without it, an
 * error message with an accent would be read in another charset (#679).
 */
@Transactional
class ResponseEncodingTest extends BaseControllerTest {

    private static final String JSON_IN_UTF_8 = "application/json;charset=UTF-8";

    @Test
    void anAnswerIsLabelledUtf8() throws Exception {
        mockMvc.perform(get("/api/v1/users/current").header(HttpHeaders.AUTHORIZATION, loginAsPartner()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, JSON_IN_UTF_8));
    }

    @Test
    void aRefusalWrittenByTheSecurityFiltersIsLabelledUtf8() throws Exception {
        mockMvc.perform(get("/api/v1/users/current"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, JSON_IN_UTF_8));
    }
}
