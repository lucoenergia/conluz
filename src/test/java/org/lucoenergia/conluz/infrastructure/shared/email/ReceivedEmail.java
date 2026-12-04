package org.lucoenergia.conluz.infrastructure.shared.email;

import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.internet.MimeMessage;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads an email as the embedded SMTP server received it: a {@code multipart/alternative} message whose first part
 * is the plain-text body and whose second part is the HTML body (EML-001).
 */
public final class ReceivedEmail {

    private ReceivedEmail() {
    }

    /**
     * The plain-text body, with the line breaks SMTP carries as CRLF read back as LF.
     */
    public static String textOf(MimeMessage message) throws Exception {
        return partOf(message, 0, "text/plain");
    }

    /**
     * The HTML body, with the line breaks SMTP carries as CRLF read back as LF.
     */
    public static String htmlOf(MimeMessage message) throws Exception {
        return partOf(message, 1, "text/html");
    }

    private static String partOf(MimeMessage message, int index, String type) throws Exception {
        assertThat(message.getContentType()).startsWithIgnoringCase("multipart/alternative");
        Multipart alternatives = (Multipart) message.getContent();
        assertThat(alternatives.getCount()).as("parts of the message").isEqualTo(2);
        BodyPart part = alternatives.getBodyPart(index);
        assertThat(part.getContentType()).startsWithIgnoringCase(type).containsIgnoringCase("charset=UTF-8");
        return ((String) part.getContent()).replace("\r\n", "\n");
    }
}
