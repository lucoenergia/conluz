package org.lucoenergia.conluz.architecture.jackson2.fixture;

import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.json.JsonMapper;

/**
 * Uses Jackson 3 and the annotations Jackson 3 shares with Jackson 2.
 */
public class UsesJackson3 {

    @JsonProperty("value")
    private String value;

    String write(JsonMapper mapper) {
        return mapper.writeValueAsString(this);
    }
}
