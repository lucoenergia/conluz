package org.lucoenergia.conluz.infrastructure.shared.email.layout;

import java.util.List;
import java.util.Objects;

/**
 * What one email says, laid out by {@link EmailLayout}. Every text is inserted as it is: escaped in the HTML body,
 * verbatim in the plain-text one. Each paragraph is a single line of text: the HTML body does not keep a line break
 * inside one, so text that needs a break is split into separate paragraphs.
 *
 * @param title              the heading of the HTML body; the plain-text body leaves it out, since the subject says
 *                           it already
 * @param paragraphsBeforeCta the paragraphs before the call to action
 * @param cta                the call to action, or null when the email has no link
 * @param paragraphsAfterCta the paragraphs after the call to action
 * @param notice             a sentence emphasised right after the call to action, or between the paragraphs before
 *                           and after it when there is none; or null
 * @param reason             why the person receives the email, in the footer, or null
 */
public record EmailContent(String title, List<String> paragraphsBeforeCta, Cta cta, List<String> paragraphsAfterCta,
                           String notice, String reason) {

    public EmailContent {
        Objects.requireNonNull(title, "title");
        paragraphsBeforeCta = List.copyOf(paragraphsBeforeCta);
        paragraphsAfterCta = List.copyOf(paragraphsAfterCta);
    }

    /**
     * A link shown as a button, and below it as visible text.
     *
     * @param lead  the sentence before the link in the plain-text body; the HTML body leaves it out, since the
     *              button's label says what the link does
     * @param label the text of the button
     * @param url   the link
     */
    public record Cta(String lead, String label, String url) {

        public Cta {
            Objects.requireNonNull(lead, "lead");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(url, "url");
        }
    }
}
