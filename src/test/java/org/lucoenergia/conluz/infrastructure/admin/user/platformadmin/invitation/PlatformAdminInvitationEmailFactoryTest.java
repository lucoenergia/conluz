package org.lucoenergia.conluz.infrastructure.admin.user.platformadmin.invitation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.shared.email.Email;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.EmailLayout;
import org.lucoenergia.conluz.infrastructure.shared.web.PublicWebUrl;
import org.springframework.context.MessageSource;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The platform-admin invitation email, from the shared layout (#673).
 */
class PlatformAdminInvitationEmailFactoryTest {

    private static final String RECIPIENT = "someone@example.org";
    private static final String LINK = "https://app.example.org/accept-platform-admin-invitation#Ab_9-xY";
    private static final String CODE_SENTENCE = "Al aceptarla, te pediremos un código de confirmación. Te lo dará "
            + "quien te ha invitado, por teléfono o en persona: nunca te llegará por email.";

    @Test
    @DisplayName("EML-001 the plain text is the text before the layout, the code sentence still right after the link, "
            + "followed by the reason and the footer")
    void thePlainText_isTheTextBeforeTheLayout_followedByTheFooter() {
        Email email = factory().build(RECIPIENT, LINK);

        assertThat(email.subject()).isEqualTo("Te han invitado a administrar Conluz");
        assertThat(email.body()).isEqualTo("""
                Hola:

                Te han invitado a ser administrador de la plataforma Conluz.

                Para aceptar la invitación, abre este enlace:
                %s

                %s

                El enlace es válido durante 7 días y solo puede usarse una vez.

                Si no esperabas este mensaje, puedes ignorarlo.

                Recibes este correo porque te han invitado a administrar Conluz.
                Correo automático de Conluz""".formatted(LINK, CODE_SENTENCE));
        assertThat(email.recipient()).isEqualTo(RECIPIENT);
        assertThat(email.category()).isEqualTo(PlatformAdminInvitationEmailFactory.CATEGORY);
    }

    @Test
    @DisplayName("EML-002 the link is a button labelled \"Aceptar invitación\", not preceded by the plain text's "
            + "lead, and visible text below it, with the reason in the footer")
    void theHtml_hasTheButtonAndTheVisibleLink() {
        String html = factory().build(RECIPIENT, LINK).htmlBody();

        assertThat(html)
                .containsPattern("<td bgcolor=\"#5267cd\"[^>]*><a href=\"" + Pattern.quote(LINK)
                        + "\"[^>]*>Aceptar invitación</a></td>")
                .contains(">Te han invitado a administrar Conluz</h1>")
                .doesNotContain("Para aceptar la invitación, abre este enlace:")
                .containsSubsequence("Te han invitado a ser administrador de la plataforma Conluz.",
                        ">Aceptar invitación</a>", ">" + LINK + "</a>",
                        ">Recibes este correo porque te han invitado a administrar Conluz.</p>",
                        ">Correo automático de Conluz</p>");
    }

    @Test
    @DisplayName("EML-002 the code sentence is the notice, emphasised right after the visible link and before the "
            + "expiry sentence")
    void theCodeSentence_isTheNotice_rightAfterTheLink() {
        String html = factory().build(RECIPIENT, LINK).htmlBody();

        assertThat(html).containsSubsequence("Si el botón no funciona, copia este enlace:", ">" + LINK + "</a>",
                "<strong>" + CODE_SENTENCE + "</strong>",
                "El enlace es válido durante 7 días y solo puede usarse una vez.",
                "Si no esperabas este mensaje, puedes ignorarlo.");
    }

    @Test
    @DisplayName("EML-003 the link is escaped in the HTML and verbatim in the text")
    void theLink_isEscapedInHtml_andVerbatimInText() {
        String link = LINK + "?a=1&b=\"x\"<b>x</b>'";

        Email email = factory().build(RECIPIENT, link);

        assertThat(email.htmlBody()).doesNotContain("<b>x</b>")
                .contains("href=\"" + LINK + "?a=1&amp;b=&quot;x&quot;&lt;b&gt;x&lt;/b&gt;&#39;\"");
        assertThat(email.body()).contains("abre este enlace:\n" + link + "\n");
    }

    private static PlatformAdminInvitationEmailFactory factory() {
        MessageSource messages = messages();
        return new PlatformAdminInvitationEmailFactory(messages,
                new EmailLayout(messages, PublicWebUrl.of("https://app.example.org")));
    }

    private static MessageSource messages() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        return messages;
    }
}
