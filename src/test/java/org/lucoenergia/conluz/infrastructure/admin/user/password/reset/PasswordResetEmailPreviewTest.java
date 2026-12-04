package org.lucoenergia.conluz.infrastructure.admin.user.password.reset;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.shared.email.Email;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Writes the password reset email, rendered from synthetic data, to {@code build/email-previews/}, so that it can be
 * opened in a browser and read as text without sending it (#672).
 */
class PasswordResetEmailPreviewTest {

    private static final Path PREVIEWS = Path.of("build", "email-previews");

    @Test
    void writesThePreviewsOfThePasswordResetEmail() throws Exception {
        Email email = PasswordResetEmailFactoryTest.factory()
                .build("someone@example.org", "https://app.example.org/reset-password#Ab_9-xY");

        Files.createDirectories(PREVIEWS);
        Path html = PREVIEWS.resolve(email.category() + ".html");
        Path text = PREVIEWS.resolve(email.category() + ".txt");
        Files.writeString(html, email.htmlBody(), StandardCharsets.UTF_8);
        Files.writeString(text, email.body(), StandardCharsets.UTF_8);

        assertThat(html.getFileName()).hasToString("PASSWORD_RESET.html");
        assertThat(Files.readString(html, StandardCharsets.UTF_8)).isEqualTo(email.htmlBody());
        assertThat(Files.readString(text, StandardCharsets.UTF_8)).isEqualTo(email.body());
    }
}
