package org.lucoenergia.conluz.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lucoenergia.conluz.architecture.jackson2.fixture.UsesJackson3;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Architecture test enforcing that JSON is processed with Jackson 3 only, in main and test code (#679). The two
 * versions must not live together: their exceptions, mappers and defaults differ, and code on Jackson 2 would not see
 * what the application configures. Only {@code com.fasterxml.jackson.annotation} is allowed, because Jackson 3 uses
 * those annotations itself.
 *
 * <p>Jackson 2 is not on the classpath, so the class that proves the rule fails cannot be a fixture in the test
 * sources: it is compiled here, against stand-ins of a Jackson 2 class in each forbidden package.</p>
 */
public class Jackson2ArchTest {

    static final String MESSAGE = "Process JSON with Jackson 3 (tools.jackson); of Jackson 2, only "
            + "com.fasterxml.jackson.annotation may be used";

    private static final JavaClasses MAIN_AND_TEST_CLASSES = new ClassFileImporter()
            .importPackages(BaseArchTest.BASE_PACKAGE);

    private static final String FIXTURE = "org.lucoenergia.conluz.architecture.jackson2.fixture.UsesJackson2";

    @Test
    void noClassUsesJackson2() {
        jackson2Rule().check(MAIN_AND_TEST_CLASSES);
    }

    @Test
    void theRuleFails_forAClassUsingJackson2(@TempDir Path directory) throws IOException {
        JavaClasses classes = new ClassFileImporter().importPath(compileUsingJackson2(directory));

        EvaluationResult result = jackson2Rule().evaluate(classes);
        assertEquals(3, result.getFailureReport().getDetails().size(),
                () -> String.join("\n", result.getFailureReport().getDetails()));

        AssertionError error = assertThrows(AssertionError.class, () -> jackson2Rule().check(classes));
        assertTrue(error.getMessage().contains(MESSAGE), error::getMessage);
    }

    @Test
    void theRulePasses_forAClassUsingJackson3AndTheSharedAnnotations() {
        EvaluationResult result = jackson2Rule().evaluate(new ClassFileImporter().importClasses(UsesJackson3.class));

        assertFalse(result.hasViolation(), () -> String.join("\n", result.getFailureReport().getDetails()));
    }

    static ArchRule jackson2Rule() {
        return noClasses()
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.fasterxml.jackson.core..",
                        "com.fasterxml.jackson.databind..",
                        "com.fasterxml.jackson.datatype..")
                .as(MESSAGE);
    }

    /**
     * Compiles a class with a field of a Jackson 2 type from each forbidden package, and returns its class file. The
     * stand-ins of the Jackson 2 types are compiled next to it, but only the class file of the fixture is returned.
     */
    private static Path compileUsingJackson2(Path directory) throws IOException {
        Map<String, String> sources = Map.of(
                "com/fasterxml/jackson/core/JsonParser.java",
                "package com.fasterxml.jackson.core; public class JsonParser {}",
                "com/fasterxml/jackson/databind/ObjectMapper.java",
                "package com.fasterxml.jackson.databind; public class ObjectMapper {}",
                "com/fasterxml/jackson/datatype/jsr310/JavaTimeModule.java",
                "package com.fasterxml.jackson.datatype.jsr310; public class JavaTimeModule {}",
                FIXTURE.replace('.', '/') + ".java",
                "package org.lucoenergia.conluz.architecture.jackson2.fixture; public class UsesJackson2 {"
                        + " com.fasterxml.jackson.core.JsonParser parser;"
                        + " com.fasterxml.jackson.databind.ObjectMapper mapper;"
                        + " com.fasterxml.jackson.datatype.jsr310.JavaTimeModule module; }");
        Path sourceDirectory = Files.createDirectories(directory.resolve("src"));
        Path classDirectory = Files.createDirectories(directory.resolve("classes"));
        List<String> arguments = new ArrayList<>(List.of("-d", classDirectory.toString()));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = sourceDirectory.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            arguments.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, arguments.toArray(String[]::new)), "The fixture did not compile");
        return classDirectory.resolve(FIXTURE.replace('.', '/') + ".class");
    }
}
