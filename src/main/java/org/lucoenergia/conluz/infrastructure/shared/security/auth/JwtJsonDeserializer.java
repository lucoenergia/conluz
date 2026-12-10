package org.lucoenergia.conluz.infrastructure.shared.security.auth;

import com.google.gson.JsonParseException;
import io.jsonwebtoken.gson.io.GsonDeserializer;
import io.jsonwebtoken.io.DeserializationException;
import io.jsonwebtoken.io.Deserializer;

import java.util.Map;

/**
 * Reads the JSON of a token's header and claims with Gson, and refuses JSON it cannot read with jjwt's own
 * {@link DeserializationException}, as jjwt does with Jackson. jjwt-gson lets Gson's exception through, which would
 * not be recognised as a rejected token, and a token that is not JSON would fail the request instead of being
 * rejected (#679).
 */
final class JwtJsonDeserializer implements Deserializer<Map<String, ?>> {

    private final Deserializer<Map<String, ?>> gson = new GsonDeserializer<>();

    @Override
    public Map<String, ?> deserialize(byte[] bytes) {
        try {
            return gson.deserialize(bytes);
        } catch (JsonParseException e) {
            throw new DeserializationException("Unable to read the token's JSON", e);
        }
    }
}
