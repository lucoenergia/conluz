package org.lucoenergia.conluz.infrastructure.shared.web.apidocs;

import io.swagger.v3.core.util.Json31;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Constructor parameter names are left out of the mappers that resolve the contract's schemas, and only of those: the
 * mapper Spring Boot builds for the application keeps detecting them.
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
    void theApplicationMapperStillDetectsConstructorParameterNames() {
        assertTrue(applicationMapper.isEnabled(MapperFeature.DETECT_PARAMETER_NAMES));
    }
}
