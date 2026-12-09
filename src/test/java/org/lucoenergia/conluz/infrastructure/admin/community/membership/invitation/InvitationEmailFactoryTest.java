package org.lucoenergia.conluz.infrastructure.admin.community.membership.invitation;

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
 * The invitation email and the email inviting an access-closed member back, both from the shared layout (#673).
 */
class InvitationEmailFactoryTest {

    private static final String RECIPIENT = "someone@example.org";
    private static final String COMMUNITY = "Calle Solar";
    private static final String LINK = "https://app.example.org/accept-invitation#Ab_9-xY";
    private static final String HOSTILE = "<b>x</b> \"&'";
    private static final String HOSTILE_ESCAPED = "&lt;b&gt;x&lt;/b&gt; &quot;&amp;&#39;";

    @Test
    @DisplayName("EML-001 the plain text of the invitation is its text before the layout, followed by the reason and "
            + "the footer")
    void thePlainTextOfTheInvitation_isItsTextBeforeTheLayout_followedByTheFooter() {
        Email email = factory().build(RECIPIENT, COMMUNITY, LINK);

        assertThat(email.subject()).isEqualTo("Te han invitado a Calle Solar en Conluz");
        assertThat(email.body()).isEqualTo("""
                Hola:

                Te han dado de alta como miembro de Calle Solar en Conluz.

                Para aceptar la invitación, abre este enlace:
                %s

                El enlace es válido durante 7 días y solo puede usarse una vez.

                Si no esperabas este mensaje, puedes ignorarlo.

                Recibes este correo porque te han invitado a Calle Solar en Conluz.
                Correo automático de Conluz""".formatted(LINK));
        assertThat(email.recipient()).isEqualTo(RECIPIENT);
        assertThat(email.category()).isEqualTo(InvitationEmailFactory.CATEGORY);
    }

    @Test
    @DisplayName("EML-001 the plain text of the invitation back is its text before the layout, followed by the reason "
            + "and the footer")
    void thePlainTextOfTheInvitationBack_isItsTextBeforeTheLayout_followedByTheFooter() {
        Email email = factory().buildBack(RECIPIENT, COMMUNITY, LINK);

        assertThat(email.subject()).isEqualTo("Vuelve a entrar en Conluz");
        assertThat(email.body()).isEqualTo("""
                Hola:

                Calle Solar te invita a volver a entrar en Conluz. Sigues siendo miembro de la comunidad y tus datos \
                se han conservado.

                Crea una contraseña nueva con este enlace:
                %s

                El enlace caduca en 7 días y solo puede usarse una vez.

                Si no esperabas este mensaje, puedes ignorarlo.

                Recibes este correo porque Calle Solar te invita a volver a entrar en Conluz.
                Correo automático de Conluz""".formatted(LINK));
        assertThat(email.recipient()).isEqualTo(RECIPIENT);
        assertThat(email.category()).isEqualTo(InvitationEmailFactory.CATEGORY);
    }

    @Test
    @DisplayName("EML-002 the invitation link is a button labelled \"Aceptar invitación\", not preceded by the plain "
            + "text's lead, and visible text below it, with the reason in the footer")
    void theInvitationHtml_hasTheButtonAndTheVisibleLink() {
        String html = factory().build(RECIPIENT, COMMUNITY, LINK).htmlBody();

        assertThat(html).containsPattern(button(LINK, "Aceptar invitación"))
                .contains(">Te han invitado a Calle Solar en Conluz</h1>")
                .doesNotContain("Para aceptar la invitación, abre este enlace:")
                .containsSubsequence("Te han dado de alta como miembro de Calle Solar en Conluz.",
                        ">Aceptar invitación</a>", visibleLink(LINK),
                        "El enlace es válido durante 7 días y solo puede usarse una vez.",
                        "Si no esperabas este mensaje, puedes ignorarlo.",
                        ">Recibes este correo porque te han invitado a Calle Solar en Conluz.</p>",
                        ">Correo automático de Conluz</p>");
    }

    @Test
    @DisplayName("EML-002 the invitation back link is a button labelled \"Crear contraseña nueva\", not preceded by "
            + "the plain text's lead, and visible text below it, with the reason in the footer")
    void theInvitationBackHtml_hasTheButtonAndTheVisibleLink() {
        String html = factory().buildBack(RECIPIENT, COMMUNITY, LINK).htmlBody();

        assertThat(html).containsPattern(button(LINK, "Crear contraseña nueva"))
                .contains(">Vuelve a entrar en Conluz</h1>")
                .doesNotContain("Crea una contraseña nueva con este enlace:")
                .containsSubsequence("Calle Solar te invita a volver a entrar en Conluz.",
                        ">Crear contraseña nueva</a>", visibleLink(LINK),
                        "El enlace caduca en 7 días y solo puede usarse una vez.",
                        ">Recibes este correo porque Calle Solar te invita a volver a entrar en Conluz.</p>",
                        ">Correo automático de Conluz</p>");
    }

    @Test
    @DisplayName("EML-003 a community name is escaped in the HTML of both invitations and verbatim in their text")
    void aCommunityName_isEscapedInHtml_andVerbatimInText() {
        String community = "Comunidad " + HOSTILE;
        InvitationEmailFactory factory = factory();

        for (Email email : new Email[]{factory.build(RECIPIENT, community, LINK),
                factory.buildBack(RECIPIENT, community, LINK)}) {
            assertThat(email.htmlBody()).doesNotContain("<b>x</b>").contains("Comunidad " + HOSTILE_ESCAPED);
            assertThat(email.body()).contains("Comunidad " + HOSTILE)
                    .doesNotContain("&lt;", "&amp;", "&quot;", "&#39;");
        }
    }

    @Test
    @DisplayName("EML-003 a community name that looks like an address is text, never a link")
    void aCommunityNameThatLooksLikeAnAddress_isNotALink() {
        String html = factory().build(RECIPIENT, "https://evil.example.org", LINK).htmlBody();

        assertThat(html).contains("miembro de https://evil.example.org en Conluz")
                .doesNotContain("href=\"https://evil.example.org");
    }

    /**
     * The CTA button: a link styled as a button, on a cell carrying its colour.
     */
    private static Pattern button(String link, String label) {
        return Pattern.compile("<td bgcolor=\"#5267cd\"[^>]*><a href=\"" + Pattern.quote(link)
                + "\"[^>]*>" + Pattern.quote(label) + "</a></td>");
    }

    private static String visibleLink(String link) {
        return ">" + link + "</a>";
    }

    private static InvitationEmailFactory factory() {
        MessageSource messages = messages();
        return new InvitationEmailFactory(messages,
                new EmailLayout(messages, PublicWebUrl.of("https://app.example.org")));
    }

    private static MessageSource messages() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        return messages;
    }
}
