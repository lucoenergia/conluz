package org.lucoenergia.conluz.infrastructure.shared.web.apidocs;

import io.swagger.v3.core.util.Json31;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.lucoenergia.conluz.infrastructure.shared.web.ApplicationJsonMapper;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Constructor parameter names are left out of the mappers that resolve the contract's schemas, and only of those: the
 * mapper the application reads and writes JSON with is the one Spring Boot builds from the application's properties.
 */
class SchemaMapperConfigurationTest extends BaseIntegrationTest {

    @Autowired
    private ObjectMapperProvider objectMapperProvider;
    @Autowired
    private JsonMapper applicationMapper;

    @Test
    void theSchemaMappersDoNotDetectConstructorParameterNames() {
        assertFalse(objectMapperProvider.jsonMapper().isEnabled(MapperFeature.DETECT_PARAMETER_NAMES));
        assertFalse(Json31.mapper().isEnabled(MapperFeature.DETECT_PARAMETER_NAMES));
    }

    @Test
    void theApplicationMapperIsLeftAsSpringBootBuildsIt() {
        JsonMapper builtBySpringBoot = ApplicationJsonMapper.build();

        for (MapperFeature feature : MapperFeature.values()) {
            assertEquals(builtBySpringBoot.isEnabled(feature), applicationMapper.isEnabled(feature), feature.name());
        }
        for (DeserializationFeature feature : DeserializationFeature.values()) {
            assertEquals(builtBySpringBoot.isEnabled(feature), applicationMapper.isEnabled(feature), feature.name());
        }
        for (SerializationFeature feature : SerializationFeature.values()) {
            assertEquals(builtBySpringBoot.isEnabled(feature), applicationMapper.isEnabled(feature), feature.name());
        }
    }
}
