package org.lucoenergia.conluz.infrastructure.admin.community.admins.notification;

import org.lucoenergia.conluz.domain.admin.community.admins.notification.CommunityAdminChange;
import org.lucoenergia.conluz.domain.shared.email.Email;
import org.lucoenergia.conluz.domain.shared.email.EmailCategory;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.EmailContent;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.EmailLayout;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.RenderedEmail;
import org.lucoenergia.conluz.infrastructure.shared.time.TimeConfiguration;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The email telling a community's admins about a change to its admins (#466), written from the shared layout: in
 * Spanish. It names the affected person and the actor by the full names of their member records, and never carries a
 * DNI, a contact email or a phone (MEM-036).
 */
@Component
public class CommunityAdminChangeEmailFactory {

    public static final EmailCategory CATEGORY = new EmailCategory("COMMUNITY_ADMIN_CHANGE");
    static final Locale LOCALE = Locale.forLanguageTag("es");
    private static final String PREFIX = "email.community-admin-change.";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    /** The changes with their own sentence when the affected person made them. */
    private static final Set<CommunityAdminChange> SELF_SENTENCES = Set.of(CommunityAdminChange.DEMOTED,
            CommunityAdminChange.REMOVED);
    /** The changes with their own sentence when the affected admin is invited back (MEM-035). */
    private static final Set<CommunityAdminChange> BACK_SENTENCES = Set.of(CommunityAdminChange.INVITED,
            CommunityAdminChange.INVITATION_RESENT, CommunityAdminChange.ACCEPTED);

    private final MessageSource messageSource;
    private final EmailLayout layout;
    private final TimeConfiguration timeConfiguration;

    public CommunityAdminChangeEmailFactory(MessageSource messageSource, TimeConfiguration timeConfiguration,
                                            EmailLayout layout) {
        this.messageSource = messageSource;
        this.layout = layout;
        this.timeConfiguration = timeConfiguration;
    }

    /**
     * What one change says, whoever it is sent to.
     *
     * @param actorName   the actor's full name, or null when the change was the platform operator's
     * @param byAffected  true when the affected person made the change themselves
     * @param invitedBack true when the affected admin is invited back after closing their own access to the platform
     *                    (ACC-025), rather than invited to administer the community for the first time
     */
    public record Message(CommunityAdminChange change, String communityName, String affectedName, String actorName,
                          boolean byAffected, boolean invitedBack, Instant at) {

        public Message(CommunityAdminChange change, String communityName, String affectedName, String actorName,
                       boolean byAffected, Instant at) {
            this(change, communityName, affectedName, actorName, byAffected, false, at);
        }
    }

    /**
     * @param toAffected true for the email to the affected person, written to them; false for the community's other
     *                   admins
     */
    public Email build(String recipient, Message message, boolean toAffected) {
        String actor = message.actorName() != null
                ? message.actorName()
                : text("operator");
        String sentenceKey = (toAffected ? "affected." : "others.") + message.change().name()
                + (!toAffected && message.byAffected() && SELF_SENTENCES.contains(message.change()) ? ".self" : "")
                + (message.invitedBack() && BACK_SENTENCES.contains(message.change()) ? ".back" : "");
        String sentence = text(sentenceKey, message.communityName(), message.affectedName(), actor);

        ZoneId zone = timeConfiguration.getZoneId();
        ZonedDateTime at = message.at().atZone(zone);
        String subject = text("subject", message.communityName());
        String variant = toAffected ? "affected" : "others";
        EmailContent content = new EmailContent(subject,
                List.of(text("greeting"),
                        sentence,
                        text("date", DATE.format(at), TIME.format(at), zone.getDisplayName(TextStyle.FULL, LOCALE)),
                        text("unexpected." + variant, message.communityName())),
                null,
                List.of(),
                null,
                text("reason." + variant, message.communityName()));
        RenderedEmail rendered = layout.render(content, LOCALE);
        return new Email(recipient, subject, rendered.text(), rendered.html(), CATEGORY);
    }

    private String text(String key, Object... arguments) {
        return messageSource.getMessage(PREFIX + key, arguments, LOCALE);
    }
}
