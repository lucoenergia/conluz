package org.lucoenergia.conluz.domain.shared.email;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailTest {

    private static final EmailCategory CATEGORY = new EmailCategory("PASSWORD_RESET");

    @Test
    void printsItsCategoryOnly() {
        Email email = new Email("someone@example.org", "Asunto", "Cuerpo con token", "<p>Cuerpo con token</p>",
                CATEGORY);

        assertThat(email).hasToString("Email{category=PASSWORD_RESET}");
    }

    @Test
    void requiresEveryPart() {
        assertThatThrownBy(() -> new Email(" ", "Asunto", "Cuerpo", "<p>Cuerpo</p>", CATEGORY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Email("someone@example.org", null, "Cuerpo", "<p>Cuerpo</p>", CATEGORY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Email("someone@example.org", "Asunto", "", "<p>Cuerpo</p>", CATEGORY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Email("someone@example.org", "Asunto", "Cuerpo", " ", CATEGORY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Email("someone@example.org", "Asunto", "Cuerpo", null, CATEGORY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Email("someone@example.org", "Asunto", "Cuerpo", "<p>Cuerpo</p>", null))
                .isInstanceOf(NullPointerException.class);
    }
}
