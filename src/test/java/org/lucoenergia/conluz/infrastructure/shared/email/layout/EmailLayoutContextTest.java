package org.lucoenergia.conluz.infrastructure.shared.email.layout;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.web.servlet.ViewResolver;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.templateresolver.ITemplateResolver;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Thymeleaf renders emails only: the application resolves no web view from a template, and exposes no template
 * engine another component could render with (#672).
 */
class EmailLayoutContextTest extends BaseIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void noViewIsResolvedByThymeleaf_andNoTemplateEngineIsABean() {
        assertThat(context.getBeansOfType(ViewResolver.class).values())
                .noneMatch(resolver -> resolver.getClass().getName().startsWith("org.thymeleaf"));
        assertThat(context.getBeanNamesForType(ITemplateEngine.class)).isEmpty();
        assertThat(context.getBeanNamesForType(ITemplateResolver.class)).isEmpty();
        assertThat(Arrays.stream(context.getBeanDefinitionNames()).map(context::getType))
                .noneMatch(type -> type != null && type.getName().startsWith("org.thymeleaf"));
        assertThat(context.getBean(EmailLayout.class)).isNotNull();
    }
}
