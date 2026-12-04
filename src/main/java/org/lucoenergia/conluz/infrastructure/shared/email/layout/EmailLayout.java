package org.lucoenergia.conluz.infrastructure.shared.email.layout;

import org.lucoenergia.conluz.infrastructure.shared.web.PublicWebUrl;
import org.springframework.context.MessageSource;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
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
    private final PublicWebUrl publicWebUrl;
    private final String logoUrl;

    public EmailLayout(MessageSource messageSource, PublicWebUrl publicWebUrl) {
        this.publicWebUrl = publicWebUrl;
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
        Context html = htmlContext(content.title(), lines(content.paragraphsBeforeCta()), content.cta(),
                lines(content.paragraphsAfterCta()), content.notice(), content.reason(), locale);

        Context text = new Context(locale);
        text.setVariable("before", content.paragraphsBeforeCta());
        text.setVariable("cta", content.cta());
        text.setVariable("after", content.paragraphsAfterCta());
        text.setVariable("notice", content.notice());
        text.setVariable("reason", content.reason());

        return new RenderedEmail(engine.process(TEXT_TEMPLATE, text), engine.process(HTML_TEMPLATE, html));
    }

    /**
     * The HTML body of an email whose plain-text body is written as one block, until it is given the structure of
     * {@link EmailContent} (#673): the layout with the body's paragraphs, separated by blank lines, and no call to
     * action. A line that is only an address of the web client is a link; no other text is.
     *
     * @param locale the locale the body was resolved in
     */
    public String renderPlainBody(String title, String body, Locale locale) {
        List<List<Line>> paragraphs = Arrays.stream(body.split("\n\n"))
                .filter(paragraph -> !paragraph.isBlank())
                .map(paragraph -> Arrays.stream(paragraph.split("\n")).map(this::line).toList())
                .toList();
        return engine.process(HTML_TEMPLATE, htmlContext(title, paragraphs, null, List.of(), null, null, locale));
    }

    private Context htmlContext(String title, List<List<Line>> before, EmailContent.Cta cta, List<List<Line>> after,
                                String notice, String reason, Locale locale) {
        Context context = new Context(locale);
        context.setVariable("lang", locale.getLanguage());
        context.setVariable("logoUrl", logoUrl);
        context.setVariable("title", title);
        context.setVariable("before", before);
        context.setVariable("cta", cta);
        context.setVariable("after", after);
        context.setVariable("notice", notice);
        context.setVariable("reason", reason);
        return context;
    }

    private Line line(String text) {
        String trimmed = text.trim();
        return publicWebUrl.isLink(trimmed) ? new Line(trimmed, trimmed) : new Line(text, null);
    }

    private static List<List<Line>> lines(List<String> paragraphs) {
        return paragraphs.stream().map(paragraph -> List.of(new Line(paragraph, null))).toList();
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

    /**
     * One line of a paragraph of the HTML body.
     *
     * @param text the text shown
     * @param href where the line links to, or null when it is not a link
     */
    public record Line(String text, String href) {
    }
}
