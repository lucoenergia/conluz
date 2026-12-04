package org.lucoenergia.conluz.infrastructure.shared.email;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.lucoenergia.conluz.domain.shared.email.Email;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.nio.charset.StandardCharsets;

/**
 * Delivers an email through an SMTP server, as {@code multipart/alternative}: the plain-text body first and the HTML
 * body second, both in UTF-8, so that a client shows the last one it can display. When a reply-to address is
 * configured, it is sent as {@code Reply-To}.
 */
class SmtpEmailTransport implements EmailTransport {

    private static final String UTF_8 = StandardCharsets.UTF_8.name();

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String fromName;
    /**
     * Null to send no {@code Reply-To}.
     */
    private final InternetAddress replyTo;

    SmtpEmailTransport(JavaMailSender mailSender, String fromAddress, String fromName, InternetAddress replyTo) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.fromName = fromName;
        this.replyTo = replyTo;
    }

    @Override
    public void send(Email email) throws Exception {
        MimeMessage message = mailSender.createMimeMessage();
        // Not multipart here: the helper's multipart modes nest the alternatives in further parts
        MimeMessageHelper helper = new MimeMessageHelper(message, false, UTF_8);
        if (fromName == null || fromName.isBlank()) {
            helper.setFrom(fromAddress);
        } else {
            helper.setFrom(fromAddress, fromName);
        }
        if (replyTo != null) {
            helper.setReplyTo(replyTo);
        }
        helper.setTo(email.recipient());
        helper.setSubject(email.subject());
        message.setContent(alternatives(email));
        mailSender.send(message);
    }

    private static MimeMultipart alternatives(Email email) throws Exception {
        MimeBodyPart text = new MimeBodyPart();
        text.setText(email.body(), UTF_8, "plain");
        MimeBodyPart html = new MimeBodyPart();
        html.setText(email.htmlBody(), UTF_8, "html");
        MimeMultipart alternatives = new MimeMultipart("alternative");
        alternatives.addBodyPart(text);
        alternatives.addBodyPart(html);
        return alternatives;
    }
}
