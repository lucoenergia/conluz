package org.lucoenergia.conluz;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Thymeleaf is on the classpath only to render emails, with an engine of their own (ADR-0010). Spring Boot's Thymeleaf
 * module, which holds its auto-configuration, is deliberately not a dependency, so that no web view is ever resolved
 * from a template.
 */
@SpringBootApplication
public class ConLuzApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConLuzApplication.class, args);
    }
}
