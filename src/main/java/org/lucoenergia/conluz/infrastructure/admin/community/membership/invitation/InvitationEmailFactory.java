package org.lucoenergia.conluz.infrastructure.admin.community.membership.invitation;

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
 * The invitation email, written from the shared layout: in Spanish, naming the community. Its text is the same
 * whether or not the person already had an account, so it reveals nothing about one. An access-closed member already
 * belongs to the community, so they are invited back to the platform instead (MEM-009).
 */
@Component
public class InvitationEmailFactory {

    public static final EmailCategory CATEGORY = new EmailCategory("INVITATION");

    static final Locale LOCALE = Locale.forLanguageTag("es");
    private static final String PREFIX = "email.invitation.";
    private static final String BACK_PREFIX = "email.invitation.back.";

    private final MessageSource messageSource;
    private final EmailLayout layout;

    public InvitationEmailFactory(MessageSource messageSource, EmailLayout layout) {
        this.messageSource = messageSource;
        this.layout = layout;
    }

    public Email build(String recipient, String communityName, String link) {
        return email(PREFIX, recipient, communityName, link);
    }

    /**
     * The email inviting an access-closed member back: they remain a member and their data was kept, so it asks them
     * only to set a new password with the link.
     */
    public Email buildBack(String recipient, String communityName, String link) {
        return email(BACK_PREFIX, recipient, communityName, link);
    }

    /**
     * Both invitations say the same things, each in its own words: the keys under {@code prefix}.
     */
    private Email email(String prefix, String recipient, String communityName, String link) {
        String subject = text(prefix + "subject", communityName);
        EmailContent content = new EmailContent(subject,
                List.of(text(prefix + "greeting"), text(prefix + "intro", communityName)),
                new EmailContent.Cta(text(prefix + "link-lead"), text(prefix + "cta"), link),
                List.of(text(prefix + "expiry"), text(prefix + "ignore")),
                null,
                text(prefix + "reason", communityName));
        RenderedEmail rendered = layout.render(content, LOCALE);
        return new Email(recipient, subject, rendered.text(), rendered.html(), CATEGORY);
    }

    private String text(String key, Object... arguments) {
        return messageSource.getMessage(key, arguments, LOCALE);
    }
}
