package org.lucoenergia.conluz.infrastructure.admin.user.password.reset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.shared.email.Email;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.EmailLayout;
import org.lucoenergia.conluz.infrastructure.shared.web.PublicWebUrl;
import org.springframework.context.MessageSource;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordResetEmailFactoryTest {

    private static final String LINK = "https://app.example.org/reset-password#Ab_9-xY";

    @Test
    void thePlainTextIsTheCopyOfBeforeTheLayout_followedByTheFooter() {
        Email email = factory().build("someone@example.org", LINK);

        assertThat(email.subject()).isEqualTo("Recupera tu contraseña");
        assertThat(email.body()).isEqualTo("""
                Hemos recibido una solicitud para restablecer la contraseña de tu cuenta.

                Para elegir una contraseña nueva, abre este enlace:
                %s

                El enlace es válido durante 1 día y solo puede usarse una vez.

                Si no lo has solicitado, ignora este mensaje: tu contraseña no cambiará.

                Recibes este correo porque se ha pedido restablecer la contraseña de tu cuenta de Conluz.
                Correo automático de Conluz""".formatted(LINK));
        assertThat(email.category()).isEqualTo(PasswordResetEmailFactory.CATEGORY);
    }

    @Test
    @DisplayName("EML-002 the password reset link is a button labelled with the action, not preceded by the plain "
            + "text's lead, and visible text below it")
    void theHtmlHasTheButtonTheVisibleLinkAndTheReason() {
        String html = factory().build("someone@example.org", LINK).htmlBody();

        assertThat(html)
                .doesNotContain("Para elegir una contraseña nueva, abre este enlace:")
                .contains(">Recupera tu contraseña</h1>")
                .containsPattern("<a href=\"" + java.util.regex.Pattern.quote(LINK)
                        + "\"[^>]*>Elegir contraseña nueva</a>")
                .containsPattern("<a href=\"" + java.util.regex.Pattern.quote(LINK) + "\"[^>]*>"
                        + java.util.regex.Pattern.quote(LINK) + "</a>")
                .contains("El enlace es válido durante 1 día y solo puede usarse una vez.")
                .contains("Recibes este correo porque se ha pedido restablecer la contraseña de tu cuenta de Conluz.")
                .contains("Correo automático de Conluz");
    }

    static PasswordResetEmailFactory factory() {
        MessageSource messages = messages();
        return new PasswordResetEmailFactory(messages,
                new EmailLayout(messages, PublicWebUrl.of("https://app.example.org")));
    }

    private static MessageSource messages() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        return messages;
    }
}
