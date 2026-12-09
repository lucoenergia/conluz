package org.lucoenergia.conluz.infrastructure.shared.email.layout;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.lucoenergia.conluz.infrastructure.admin.community.membership.invitation.InvitationEmailFactory;
import org.lucoenergia.conluz.infrastructure.shared.web.PublicWebUrl;
import org.springframework.context.MessageSource;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shared layout, rendered by the real template engine from the real templates and messages (#672).
 */
class EmailLayoutTest {

    private static final Locale SPANISH = Locale.forLanguageTag("es");
    private static final String PUBLIC_URL = "https://app.example.org";
    private static final String LOGO = PUBLIC_URL + "/email/logo.png";
    private static final String LINK = PUBLIC_URL + "/reset-password#Ab_9-xY";
    private static final String HOSTILE = "<b>x</b> \"&'";
    private static final String HOSTILE_ESCAPED = "&lt;b&gt;x&lt;/b&gt; &quot;&amp;&#39;";
    private static final Pattern IMG = Pattern.compile("<img\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANCHOR = Pattern.compile("<a\\b[^>]*\\bhref=\"([^\"]*)\"[^>]*>([^<]*)</a>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTRIBUTE = Pattern.compile("\\b([a-z-]+)=\"([^\"]*)\"");

    private static final EmailContent CONTENT = new EmailContent("Recupera tu contraseña",
            List.of("Primer párrafo."), new EmailContent.Cta("Abre este enlace:", "Elegir contraseña nueva", LINK),
            List.of("Segundo párrafo.", "Tercer párrafo."), "Un aviso importante.", "Recibes este correo porque sí.");

    @Test
    @DisplayName("EML-002 the header shows the logo from the public web URL and the text Conluz, the link is a CTA "
            + "button and visible text, and the footer gives the reason")
    void theHtmlBodyUsesTheSharedLayout() {
        String html = layout(PUBLIC_URL).render(CONTENT, SPANISH).html();

        List<String> images = images(html);
        assertThat(images).hasSize(1);
        assertThat(attributes(images.get(0)))
                .containsEntry("src", LOGO)
                .containsEntry("alt", "Conluz")
                .containsEntry("width", "48")
                .containsEntry("height", "48");
        assertThat(html).contains(">Conluz</td>");
        assertThat(html).contains(">Recupera tu contraseña</h1>");
        assertThat(anchors(html)).containsExactly(
                List.of(LINK, "Elegir contraseña nueva"),
                List.of(LINK, LINK));
        assertThat(html).contains("Si el botón no funciona, copia este enlace:");
        assertThat(html).contains(">Recibes este correo porque sí.</p>");
        assertThat(html).contains(">Correo automático de Conluz</p>");
    }

    @Test
    @DisplayName("EML-002 the CTA button is not preceded by the plain text's lead sentence, and the notice follows the "
            + "CTA, before the paragraphs after it")
    void theButtonHasNoLead_andTheNoticeFollowsTheCta() {
        String html = layout(PUBLIC_URL).render(CONTENT, SPANISH).html();

        assertThat(html).doesNotContain("Abre este enlace:");
        assertThat(html).containsSubsequence("Primer párrafo.", ">Elegir contraseña nueva</a>",
                "Si el botón no funciona, copia este enlace:", ">" + LINK + "</a>",
                "<strong>Un aviso importante.</strong>", "Segundo párrafo.", "Tercer párrafo.",
                "Recibes este correo porque sí.");
    }

    @Test
    @DisplayName("EML-002 without a CTA, the notice follows the paragraphs before it and precedes those after it")
    void withoutCta_theNoticeIsBetweenTheParagraphsBeforeAndAfter() {
        EmailContent content = new EmailContent("Título", List.of("Antes uno.", "Antes dos."), null,
                List.of("Después uno.", "Después dos."), "Un aviso.", "Motivo.");

        RenderedEmail rendered = layout(PUBLIC_URL).render(content, SPANISH);

        assertThat(rendered.html()).containsSubsequence("Antes uno.", "Antes dos.", "<strong>Un aviso.</strong>",
                "Después uno.", "Después dos.", "Motivo.");
        assertThat(rendered.text()).isEqualTo("""
                Antes uno.

                Antes dos.

                Un aviso.

                Después uno.

                Después dos.

                Motivo.
                Correo automático de Conluz""");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "app.example.org"})
    @DisplayName("EML-002 without a valid public web URL the header has no image and still reads Conluz")
    void withoutAPublicWebUrl_theHeaderIsTheTextAlone(String publicUrl) {
        String html = layout(publicUrl).render(CONTENT, SPANISH).html();

        assertThat(images(html)).isEmpty();
        assertThat(html).contains(">Conluz</td>");
    }

    @Test
    @DisplayName("EML-002 the CTA button carries its colour on its table cell, so that it shows in every client")
    void theButtonColourIsOnItsCell() {
        String html = layout(PUBLIC_URL).render(CONTENT, SPANISH).html();

        assertThat(html).containsPattern("<td bgcolor=\"#5267cd\" style=\"background-color:#5267cd;[^\"]*\"><a "
                + "[^>]*style=\"display:inline-block;padding:12px 24px;[^\"]*line-height:20px;[^\"]*color:#ffffff;");
    }

    @Test
    @DisplayName("EML-002 (accepted exception until #673) in an email written as one block, a line that is only a "
            + "link to the web client is a link, and a name that looks like an address is not")
    void inAPlainBody_onlyALineThatIsALinkToTheWebClientIsALink() {
        String invitationLink = PUBLIC_URL + "/accept-invitation#Ab_9-xY";
        EmailLayout layout = layout(PUBLIC_URL);
        InvitationEmailFactory factory = new InvitationEmailFactory(messages(), layout);

        String html = factory.build("someone@example.org", "https://evil.example.org", invitationLink).htmlBody();
        String standalone = layout.renderPlainBody("Asunto", "https://evil.example.org\n\n" + invitationLink
                + "\n\n" + PUBLIC_URL + ".evil.example.org/x", SPANISH);

        assertThat(anchors(html)).containsExactly(List.of(invitationLink, invitationLink));
        assertThat(html).contains("miembro de https://evil.example.org en Conluz");
        assertThat(anchors(standalone)).containsExactly(List.of(invitationLink, invitationLink));
    }

    @Test
    @DisplayName("EML-003 a value in the title, a paragraph, the CTA, the notice or the reason is escaped in HTML and "
            + "verbatim in plain text")
    void everyValueIsEscapedInHtmlAndVerbatimInText() {
        EmailContent hostile = new EmailContent("Título " + HOSTILE, List.of("Párrafo " + HOSTILE),
                new EmailContent.Cta("Guía " + HOSTILE, "Botón " + HOSTILE, LINK + "?a=1&b=" + "\"x\""),
                List.of(), "Aviso " + HOSTILE, "Motivo " + HOSTILE);

        RenderedEmail rendered = layout(PUBLIC_URL).render(hostile, SPANISH);

        assertThat(rendered.html())
                .doesNotContain("<b>x</b>")
                .contains("Título " + HOSTILE_ESCAPED, "Párrafo " + HOSTILE_ESCAPED, "Botón " + HOSTILE_ESCAPED,
                        "Aviso " + HOSTILE_ESCAPED, "Motivo " + HOSTILE_ESCAPED)
                .contains("href=\"" + LINK + "?a=1&amp;b=&quot;x&quot;\"");
        assertThat(rendered.text())
                .contains("Párrafo " + HOSTILE, "Guía " + HOSTILE, "Aviso " + HOSTILE, "Motivo " + HOSTILE)
                .contains(LINK + "?a=1&b=\"x\"")
                .doesNotContain("&lt;", "&amp;", "&quot;", "&#39;");
    }

    @Test
    @DisplayName("EML-003 a value in an email written as one block is escaped in HTML")
    void aPlainBodyIsEscaped() {
        String html = layout(PUBLIC_URL).renderPlainBody("Asunto " + HOSTILE, "Hola " + HOSTILE, SPANISH);

        assertThat(html).doesNotContain("<b>x</b>").contains("Asunto " + HOSTILE_ESCAPED, "Hola " + HOSTILE_ESCAPED);
    }

    @ParameterizedTest
    @ValueSource(strings = {PUBLIC_URL, ""})
    @DisplayName("EML-004 the HTML body has no script, stylesheet or web font, and no image but the logo")
    void theHtmlBodyLoadsNothingButTheLogo(String publicUrl) {
        EmailLayout layout = layout(publicUrl);

        for (String html : List.of(layout.render(CONTENT, SPANISH).html(),
                layout.renderPlainBody("Asunto", "Hola:\n\n" + LINK, SPANISH))) {
            assertThat(html.toLowerCase(Locale.ROOT))
                    .doesNotContain("<script", "<style", "<link", "@font-face", "@import", "url(", "<iframe",
                            "<object", "<embed", "<video", "<audio", "background=");
            List<String> images = images(html);
            assertThat(images).hasSizeLessThanOrEqualTo(1);
            images.forEach(image -> assertThat(attributes(image)).containsEntry("src", LOGO));
        }
    }

    @Test
    @DisplayName("EML-005 the content is one column at most 600 px wide")
    void theContentIsAtMost600PxWide() {
        String html = layout(PUBLIC_URL).render(CONTENT, SPANISH).html();

        assertThat(html).contains("style=\"width:100%;max-width:600px;");
        Matcher widths = Pattern.compile("width[:=]\"?(\\d+)(px)?").matcher(html);
        while (widths.find()) {
            assertThat(Integer.parseInt(widths.group(1))).as(widths.group()).isLessThanOrEqualTo(600);
        }
        assertThat(html).doesNotContain("float:", "display:flex", "display:grid", "column-count");
    }

    @Test
    @DisplayName("EML-001 the plain-text body carries the paragraphs, the lead right before the link, the notice "
            + "right after it, and the footer, in order")
    void thePlainTextBodyCarriesTheSameInformation() {
        String text = layout(PUBLIC_URL).render(CONTENT, SPANISH).text();

        assertThat(text).isEqualTo("""
                Primer párrafo.

                Abre este enlace:
                %s

                Un aviso importante.

                Segundo párrafo.

                Tercer párrafo.

                Recibes este correo porque sí.
                Correo automático de Conluz""".formatted(LINK));
    }

    @Test
    void withoutCtaNoticeOrReason_thePlainTextBodyEndsWithTheFooterLine() {
        EmailContent bare = new EmailContent("Título", List.of("Uno.", "Dos."), null, List.of(), null, null);

        RenderedEmail rendered = layout(PUBLIC_URL).render(bare, SPANISH);

        assertThat(rendered.text()).isEqualTo("Uno.\n\nDos.\n\nCorreo automático de Conluz");
        assertThat(anchors(rendered.html())).isEmpty();
        assertThat(rendered.html()).doesNotContain("Si el botón no funciona", "<strong>");
    }

    @Test
    void theLayoutCopyIsInTheLocaleOfTheEmail() {
        RenderedEmail rendered = layout(PUBLIC_URL).render(CONTENT, Locale.ENGLISH);

        assertThat(rendered.text()).endsWith("\nAutomatic email from Conluz");
        assertThat(rendered.html()).contains("If the button does not work, copy this link:")
                .contains("<html lang=\"en\">");
    }

    private static EmailLayout layout(String publicUrl) {
        return new EmailLayout(messages(), PublicWebUrl.of(publicUrl));
    }

    private static MessageSource messages() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);
        return messages;
    }

    private static List<String> images(String html) {
        List<String> images = new ArrayList<>();
        Matcher matcher = IMG.matcher(html);
        while (matcher.find()) {
            images.add(matcher.group());
        }
        return images;
    }

    private static java.util.Map<String, String> attributes(String tag) {
        java.util.Map<String, String> attributes = new java.util.HashMap<>();
        Matcher matcher = ATTRIBUTE.matcher(tag);
        while (matcher.find()) {
            attributes.put(matcher.group(1), matcher.group(2));
        }
        return attributes;
    }

    private static List<List<String>> anchors(String html) {
        List<List<String>> anchors = new ArrayList<>();
        Matcher matcher = ANCHOR.matcher(html);
        while (matcher.find()) {
            anchors.add(List.of(matcher.group(1), matcher.group(2)));
        }
        return anchors;
    }
}
