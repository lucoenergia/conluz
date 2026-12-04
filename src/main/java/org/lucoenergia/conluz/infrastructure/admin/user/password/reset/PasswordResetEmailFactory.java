package org.lucoenergia.conluz.infrastructure.admin.user.password.reset;

import org.lucoenergia.conluz.domain.shared.email.Email;
import org.lucoenergia.conluz.domain.shared.email.EmailCategory;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.EmailContent;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.EmailLayout;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.RenderedEmail;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * Writes the password reset email from the shared layout: always in Spanish, whatever the language of the request.
 */
@Component
public class PasswordResetEmailFactory {

    public static final EmailCategory CATEGORY = new EmailCategory("PASSWORD_RESET");

    static final Locale LOCALE = Locale.forLanguageTag("es");
    private static final String PREFIX = "email.password.reset.";

    private final MessageSource messageSource;
    private final EmailLayout layout;

    public PasswordResetEmailFactory(MessageSource messageSource, EmailLayout layout) {
        this.messageSource = messageSource;
        this.layout = layout;
    }

    public Email build(String recipient, String link) {
        EmailContent content = new EmailContent(text("title"),
                List.of(text("intro")),
                new EmailContent.Cta(text("link-lead"), text("cta"), link),
                List.of(text("expiry"), text("ignore")),
                null,
                text("reason"));
        RenderedEmail rendered = layout.render(content, LOCALE);
        return new Email(recipient, text("subject"), rendered.text(), rendered.html(), CATEGORY);
    }

    private String text(String key) {
        return messageSource.getMessage(PREFIX + key, null, LOCALE);
    }
}
