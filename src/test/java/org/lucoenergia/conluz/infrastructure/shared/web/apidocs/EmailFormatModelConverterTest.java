package org.lucoenergia.conluz.infrastructure.shared.web.apidocs;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import org.junit.jupiter.api.Test;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.providers.ObjectMapperProvider;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The format an {@code @Email} publishes in the contract, read from the schemas swagger-core resolves with the
 * converter registered, over classes that exist only for this test.
 */
class EmailFormatModelConverterTest {

    @Test
    void swaggerCorePublishesAnEmailAsTheEmailFormat() {
        Map<String, io.swagger.v3.oas.models.media.Schema> models =
                new ModelConverters(true).readAll(new AnnotatedType(WithEmail.class));

        assertEquals("email", propertyOf(models, "WithEmail", "value").getFormat());
    }

    @Test
    void anEmailPublishesNoFormat() {
        assertNull(property(WithEmail.class, "value").getFormat());
    }

    @Test
    void anEmailOfAnotherGroupIsLeftAsSwaggerCorePublishesIt() {
        Map<String, io.swagger.v3.oas.models.media.Schema> with =
                withConverter().readAll(new AnnotatedType(WithEmailOfAnotherGroup.class));
        Map<String, io.swagger.v3.oas.models.media.Schema> without =
                new ModelConverters(true).readAll(new AnnotatedType(WithEmailOfAnotherGroup.class));

        assertEquals(without, with);
    }

    @Test
    void anEmailFormatDeclaredWithoutAnEmailIsKept() {
        assertEquals("email", property(WithDeclaredFormat.class, "value").getFormat());
    }

    // --- helpers ---

    private static ModelConverters withConverter() {
        ModelConverters converters = new ModelConverters(true);
        converters.addConverter(
                new EmailFormatModelConverter(new ObjectMapperProvider(new SpringDocConfigProperties())));
        return converters;
    }

    private static io.swagger.v3.oas.models.media.Schema<?> property(Class<?> model, String name) {
        return propertyOf(withConverter().readAll(new AnnotatedType(model)), model.getSimpleName(), name);
    }

    private static io.swagger.v3.oas.models.media.Schema<?> propertyOf(
            Map<String, io.swagger.v3.oas.models.media.Schema> models, String model, String name) {
        io.swagger.v3.oas.models.media.Schema<?> property =
                (io.swagger.v3.oas.models.media.Schema<?>) models.get(model).getProperties().get(name);
        assertTrue(property != null, model + "." + name + " is not in the schema");
        return property;
    }

    // --- test-only models ---

    static class WithEmail {
        @Email
        public String value;
    }

    interface OtherGroup {
    }

    static class WithEmailOfAnotherGroup {
        @Email(groups = OtherGroup.class)
        public String value;
    }

    static class WithDeclaredFormat {
        @Schema(format = "email")
        public String value;
    }
}
