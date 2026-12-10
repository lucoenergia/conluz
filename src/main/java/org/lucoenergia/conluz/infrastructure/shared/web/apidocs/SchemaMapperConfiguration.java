package org.lucoenergia.conluz.infrastructure.shared.web.apidocs;

import io.swagger.v3.core.util.MapperCustomizer;
import io.swagger.v3.core.util.ObjectMapperFactory;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.MapperFeature;

/**
 * Configures the mappers swagger-core and springdoc build to resolve the schemas of the contract. It changes none of
 * the mappers that read requests or write responses.
 *
 * <p>swagger-core rebuilds its mappers, and springdoc's, whenever a customizer is added, so the customizer applies to
 * every document generated after this configuration is created.</p>
 */
@Configuration
public class SchemaMapperConfiguration {

    // swagger-core 3 runs on Jackson 3, which detects constructor parameter names by default; the contract must
    // describe JSON properties only, never a constructor's parameters (#679)
    static final MapperCustomizer WITHOUT_PARAMETER_NAMES =
            (builder, target) -> builder.disable(MapperFeature.DETECT_PARAMETER_NAMES);

    public SchemaMapperConfiguration() {
        register();
    }

    private static synchronized void register() {
        // Once per JVM: every Spring context of a test run creates this configuration, and the customizers are static
        if (!ObjectMapperFactory.getCustomizers().contains(WITHOUT_PARAMETER_NAMES)) {
            ObjectMapperFactory.addCustomizer(WITHOUT_PARAMETER_NAMES);
        }
    }
}
