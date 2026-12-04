package org.lucoenergia.conluz;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.thymeleaf.ThymeleafAutoConfiguration;

/**
 * Thymeleaf is on the classpath only to render emails, with an engine of their own (ADR-0010). Its
 * auto-configuration is excluded so that no web view is ever resolved from a template.
 */
@SpringBootApplication(exclude = ThymeleafAutoConfiguration.class)
public class ConLuzApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConLuzApplication.class, args);
    }
}
