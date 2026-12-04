package org.lucoenergia.conluz.infrastructure.shared.i18n;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The messages of password recovery (#362, #672) exist in both shipped locales. The Spanish ones address the member
 * informally.
 */
class PasswordResetMessagesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "messages.properties    | error.user.password.reset.token.invalid | The password reset link is invalid or has expired. Please request a new one.",
            "messages.properties    | email.password.reset.subject            | Recover your password",
            "messages.properties    | email.password.reset.title              | Recover your password",
            "messages.properties    | email.password.reset.intro              | We have received a request to reset the password of your account.",
            "messages.properties    | email.password.reset.link-lead          | To choose a new password, open this link:",
            "messages.properties    | email.password.reset.cta                | Choose a new password",
            "messages.properties    | email.password.reset.expiry             | The link is valid for 1 day and can only be used once.",
            "messages.properties    | email.password.reset.ignore             | If you did not ask for this, ignore this message: your password will not change.",
            "messages.properties    | email.password.reset.reason             | You receive this email because a password reset was requested for your Conluz account.",
            "messages_es.properties | error.user.password.reset.token.invalid | El enlace para restablecer tu contraseña no es válido o ha caducado. Solicita uno nuevo.",
            "messages_es.properties | email.password.reset.subject            | Recupera tu contraseña",
            "messages_es.properties | email.password.reset.title              | Recupera tu contraseña",
            "messages_es.properties | email.password.reset.intro              | Hemos recibido una solicitud para restablecer la contraseña de tu cuenta.",
            "messages_es.properties | email.password.reset.link-lead          | Para elegir una contraseña nueva, abre este enlace:",
            "messages_es.properties | email.password.reset.cta                | Elegir contraseña nueva",
            "messages_es.properties | email.password.reset.expiry             | El enlace es válido durante 1 día y solo puede usarse una vez.",
            "messages_es.properties | email.password.reset.ignore             | Si no lo has solicitado, ignora este mensaje: tu contraseña no cambiará.",
            "messages_es.properties | email.password.reset.reason             | Recibes este correo porque se ha pedido restablecer la contraseña de tu cuenta de Conluz."
    })
    void eachLocaleHasTheMessage(String bundle, String key, String expected) throws IOException {
        Properties messages = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(bundle)) {
            messages.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        assertEquals(expected.replace("\\n", "\n"), messages.getProperty(key));
    }
}
