package org.lucoenergia.conluz.infrastructure.shared.web.apidocs;

import io.swagger.v3.oas.models.media.Schema;
import jakarta.validation.constraints.Email;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.introspect.BeanPropertyDefinition;

import java.util.Map;

/**
 * Keeps an {@code @Email} out of the contract.
 *
 * <p>swagger-core 3 publishes an {@code @Email} as {@code "format": "email"}. The request bodies that carry one accept
 * an empty or blank string as no email address, which a client checking that format would refuse before sending it.
 * This converter removes the {@code email} format from every property that carries an {@code @Email}, so the contract
 * describes these properties as it did before (#679).</p>
 *
 * <p>It is a {@link BeanValidationModelConverter} because swagger-core applies bean validation after property
 * customizers have run.</p>
 */
@Component
public class EmailFormatModelConverter extends BeanValidationModelConverter {

    private static final String EMAIL_FORMAT = "email";

    public EmailFormatModelConverter(ObjectMapperProvider objectMapperProvider) {
        super(objectMapperProvider);
    }

    @Override
    protected void correct(BeanDescription bean, Schema model) {
        Map<String, Schema> properties = model.getProperties();
        for (BeanPropertyDefinition property : bean.findProperties()) {
            boolean carriesEmail = annotationsOf(property).stream()
                    .anyMatch(annotation -> annotation instanceof Email email && appliesByDefault(email.groups()));
            if (!carriesEmail) {
                continue;
            }
            Schema schema = properties.get(property.getName());
            if (schema == null) {
                throw new IllegalStateException(String.format(
                        "%s.%s carries an @Email but its schema has no property of that name",
                        bean.getBeanClass().getName(), property.getName()));
            }
            if (EMAIL_FORMAT.equals(schema.getFormat())) {
                schema.setFormat(null);
            }
        }
    }
}
