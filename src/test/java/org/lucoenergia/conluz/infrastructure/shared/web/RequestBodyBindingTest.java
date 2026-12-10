package org.lucoenergia.conluz.infrastructure.shared.web;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.bean.BeanDeserializerBase;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Modifier;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A request body that has a no-argument constructor is bound through it and its setters, never through another
 * constructor (#679). A setter may normalise a value, and an absent property must stay unset, which a constructor
 * would receive as {@code null}. Jackson 3, detecting constructor parameter names as the application's mapper does,
 * prefers the only other constructor of a class to its no-argument one, which Jackson 2 did not.
 */
class RequestBodyBindingTest {

    @Test
    void aRequestBodyWithANoArgumentConstructorIsBoundThroughIt() {
        JsonMapper mapper = ApplicationJsonMapper.build();

        List<String> boundThroughAnotherConstructor = requestBodies().stream()
                .filter(RequestBodyBindingTest::hasAPublicNoArgumentConstructor)
                .filter(body -> !isBoundThroughItsNoArgumentConstructor(mapper, body))
                .map(Class::getName)
                .toList();

        assertThat(requestBodies()).isNotEmpty();
        assertThat(boundThroughAnotherConstructor).isEmpty();
    }

    private static List<Class<?>> requestBodies() {
        return new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("org.lucoenergia.conluz")
                .stream()
                .filter(javaClass -> javaClass.getSimpleName().endsWith("Body")
                        || javaClass.getSimpleName().equals("LoginRequest"))
                .filter(javaClass -> !javaClass.isInterface()
                        && !javaClass.getModifiers().contains(JavaModifier.ABSTRACT))
                .<Class<?>>map(JavaClass::reflect)
                .toList();
    }

    private static boolean hasAPublicNoArgumentConstructor(Class<?> body) {
        try {
            return Modifier.isPublic(body.getConstructor().getModifiers());
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static boolean isBoundThroughItsNoArgumentConstructor(JsonMapper mapper, Class<?> body) {
        ValueDeserializer<Object> deserializer =
                mapper._deserializationContext().findRootValueDeserializer(mapper.constructType(body));
        return deserializer instanceof BeanDeserializerBase bean
                && bean.getValueInstantiator().canCreateUsingDefault()
                && !bean.getValueInstantiator().canCreateFromObjectWith();
    }
}
