package org.lucoenergia.conluz.infrastructure.shared.email;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.admins.notification.CommunityAdminChange;
import org.lucoenergia.conluz.domain.shared.email.Email;
import org.lucoenergia.conluz.infrastructure.admin.community.admins.notification.CommunityAdminChangeEmailFactory;
import org.lucoenergia.conluz.infrastructure.admin.community.membership.invitation.InvitationEmailFactory;
import org.lucoenergia.conluz.infrastructure.admin.user.password.reset.PasswordResetEmailFactory;
import org.lucoenergia.conluz.infrastructure.admin.user.platformadmin.invitation.PlatformAdminInvitationEmailFactory;
import org.lucoenergia.conluz.infrastructure.shared.email.layout.EmailLayout;
import org.lucoenergia.conluz.infrastructure.shared.time.TimeConfiguration;
import org.lucoenergia.conluz.infrastructure.shared.web.PublicWebUrl;
import org.springframework.context.MessageSource;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Writes every email, rendered from synthetic data, to {@code build/email-previews/}, so that each can be opened in a
 * browser and read as text without sending it (#672, #673).
 */
class EmailPreviewTest {

    private static final Path PREVIEWS = Path.of("build", "email-previews");
    private static final String PUBLIC_URL = "https://app.example.org";
    private static final String RECIPIENT = "someone@example.org";
    private static final String COMMUNITY = "Comunidad Energética Calle Solar";

    @Test
    void writesThePreviewsOfEveryEmail() throws Exception {
        MessageSource messages = messages();
        EmailLayout layout = new EmailLayout(messages, PublicWebUrl.of(PUBLIC_URL));
        InvitationEmailFactory invitation = new InvitationEmailFactory(messages, layout);
        CommunityAdminChangeEmailFactory adminChange = new CommunityAdminChangeEmailFactory(messages,
                timeConfiguration(), layout);
        CommunityAdminChangeEmailFactory.Message demotion = new CommunityAdminChangeEmailFactory.Message(
                CommunityAdminChange.DEMOTED, COMMUNITY, "Ana Afectada", "Bea Actora", false,
                Instant.parse("2026-01-15T10:05:00Z"));

        Map<String, Email> emails = new LinkedHashMap<>();
        emails.put("PASSWORD_RESET", new PasswordResetEmailFactory(messages, layout)
                .build(RECIPIENT, PUBLIC_URL + "/reset-password#Ab_9-xY"));
        emails.put("INVITATION", invitation.build(RECIPIENT, COMMUNITY, PUBLIC_URL + "/accept-invitation#Ab_9-xY"));
        emails.put("INVITATION_BACK", invitation.buildBack(RECIPIENT, COMMUNITY,
                PUBLIC_URL + "/accept-invitation#Ab_9-xY"));
        emails.put("PLATFORM_ADMIN_INVITATION", new PlatformAdminInvitationEmailFactory(messages, layout)
                .build(RECIPIENT, PUBLIC_URL + "/accept-platform-admin-invitation#Ab_9-xY"));
        emails.put("COMMUNITY_ADMIN_CHANGE_OTHERS", adminChange.build(RECIPIENT, demotion, false));
        emails.put("COMMUNITY_ADMIN_CHANGE_AFFECTED", adminChange.build(RECIPIENT, demotion, true));

        Files.createDirectories(PREVIEWS);
        for (Map.Entry<String, Email> email : emails.entrySet()) {
            Path html = PREVIEWS.resolve(email.getKey() + ".html");
            Path text = PREVIEWS.resolve(email.getKey() + ".txt");
            Files.writeString(html, email.getValue().htmlBody(), StandardCharsets.UTF_8);
            Files.writeString(text, email.getValue().body(), StandardCharsets.UTF_8);

            assertThat(Files.readString(html, StandardCharsets.UTF_8)).isEqualTo(email.getValue().htmlBody());
            assertThat(Files.readString(text, StandardCharsets.UTF_8)).isEqualTo(email.getValue().body());
        }
    }

    private static TimeConfiguration timeConfiguration() {
        TimeConfiguration timeConfiguration = mock(TimeConfiguration.class);
        when(timeConfiguration.getZoneId()).thenReturn(ZoneId.of("Europe/Madrid"));
        return timeConfiguration;
    }

    private static MessageSource messages() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        return messages;
    }
}
