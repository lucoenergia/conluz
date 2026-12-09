package org.lucoenergia.conluz.infrastructure.shared.email.layout;

import org.lucoenergia.conluz.infrastructure.shared.web.PublicWebUrl;
import org.springframework.context.MessageSource;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * Renders every email from one shared layout, in HTML and in plain text, from the templates in {@code email/}
 * (ADR-0010). Their fixed copy is read from the {@link MessageSource}; the templates hold structure only.
 *
 * <p>The template engine is its own, and is never a bean: it renders emails only, never a web view.</p>
 */
public class EmailLayout {

    /**
     * Where the web client serves the logo, under its public URL.
     */
    static final String LOGO_PATH = "/email/logo.png";

    private static final String HTML_TEMPLATE = "layout.html";
    private static final String TEXT_TEMPLATE = "layout.txt";

    private final SpringTemplateEngine engine;
    private final String logoUrl;

    public EmailLayout(MessageSource messageSource, PublicWebUrl publicWebUrl) {
        this.logoUrl = publicWebUrl.resolve(LOGO_PATH).orElse(null);
        this.engine = new SpringTemplateEngine();
        engine.setTemplateEngineMessageSource(messageSource);
        engine.addTemplateResolver(resolver("*.html", TemplateMode.HTML, 1));
        engine.addTemplateResolver(resolver("*.txt", TemplateMode.TEXT, 2));
    }

    /**
     * @param locale the locale the email's own copy was resolved in, so that the layout's copy is in the same language
     */
    public RenderedEmail render(EmailContent content, Locale locale) {
        Context html = context(content, locale);
        html.setVariable("lang", locale.getLanguage());
        html.setVariable("logoUrl", logoUrl);
        html.setVariable("title", content.title());

        return new RenderedEmail(engine.process(TEXT_TEMPLATE, context(content, locale)),
                engine.process(HTML_TEMPLATE, html));
    }

    private static Context context(EmailContent content, Locale locale) {
        Context context = new Context(locale);
        context.setVariable("before", content.paragraphsBeforeCta());
        context.setVariable("cta", content.cta());
        context.setVariable("after", content.paragraphsAfterCta());
        context.setVariable("notice", content.notice());
        context.setVariable("reason", content.reason());
        return context;
    }

    private static ClassLoaderTemplateResolver resolver(String pattern, TemplateMode mode, int order) {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("email/");
        resolver.setResolvablePatterns(Set.of(pattern));
        resolver.setTemplateMode(mode);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(true);
        resolver.setCheckExistence(true);
        resolver.setOrder(order);
        return resolver;
    }
}
