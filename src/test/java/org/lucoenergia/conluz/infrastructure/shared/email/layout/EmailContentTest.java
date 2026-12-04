package org.lucoenergia.conluz.infrastructure.shared.email.layout;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailContentTest {

    @Test
    void requiresATitleAndTheParagraphLists() {
        assertThatThrownBy(() -> new EmailContent(null, List.of(), null, List.of(), null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new EmailContent("Título", null, null, List.of(), null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new EmailContent("Título", List.of(), null, null, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aCtaRequiresItsLeadLabelAndLink() {
        assertThatThrownBy(() -> new EmailContent.Cta(null, "Botón", "https://app.example.org/x"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new EmailContent.Cta("Guía", null, "https://app.example.org/x"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new EmailContent.Cta("Guía", "Botón", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void keepsTheParagraphsItWasGiven_unaffectedByLaterChanges() {
        List<String> paragraphs = new ArrayList<>(List.of("Uno."));

        EmailContent content = new EmailContent("Título", paragraphs, null, paragraphs, null, null);
        paragraphs.add("Dos.");

        assertThat(content.paragraphsBeforeCta()).containsExactly("Uno.");
        assertThat(content.paragraphsAfterCta()).containsExactly("Uno.");
    }
}
