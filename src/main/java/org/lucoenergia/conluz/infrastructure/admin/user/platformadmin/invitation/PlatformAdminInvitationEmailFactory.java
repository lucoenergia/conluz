package org.lucoenergia.conluz.infrastructure.admin.user.platformadmin.invitation;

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
 * The platform-admin invitation email, written from the shared layout: in Spanish. It carries the link and tells the
 * person, right after it, that they will need the confirmation code from whoever invited them; it never carries the
 * code (ADR-0004 §4). Its text is the same whether or not the person already had an account.
 */
@Component
public class PlatformAdminInvitationEmailFactory {

    public static final EmailCategory CATEGORY = new EmailCategory("PLATFORM_ADMIN_INVITATION");

    static final Locale LOCALE = Locale.forLanguageTag("es");
    private static final String PREFIX = "email.platform-admin-invitation.";

    private final MessageSource messageSource;
    private final EmailLayout layout;

    public PlatformAdminInvitationEmailFactory(MessageSource messageSource, EmailLayout layout) {
        this.messageSource = messageSource;
        this.layout = layout;
    }

    public Email build(String recipient, String link) {
        String subject = text("subject");
        EmailContent content = new EmailContent(subject,
                List.of(text("greeting"), text("intro")),
                new EmailContent.Cta(text("link-lead"), text("cta"), link),
                List.of(text("expiry"), text("ignore")),
                text("code"),
                text("reason"));
        RenderedEmail rendered = layout.render(content, LOCALE);
        return new Email(recipient, subject, rendered.text(), rendered.html(), CATEGORY);
    }

    private String text(String key) {
        return messageSource.getMessage(PREFIX + key, null, LOCALE);
    }
}
