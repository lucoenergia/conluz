package org.lucoenergia.conluz.infrastructure.shared.email;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import jakarta.mail.internet.InternetAddress;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.lucoenergia.conluz.domain.shared.contact.ContactEmailValidator;
import org.lucoenergia.conluz.domain.shared.email.EmailSender;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.LogCapture;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.lucoenergia.conluz.infrastructure.shared.email.EmailTestData.*;

class EmailConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(EmailConfiguration.class, AfterCommitEmailSender.class)
            .withBean(ContactEmailValidator.class, EmailTestData::emailValidator);

    @Test
    void sendingIsDisabledWhenNotSwitchedOn() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(EmailTransport.class)).isInstanceOf(DisabledEmailTransport.class);
        });
    }

    @Test
    void neitherAnExecutorNorAMailSenderBecomesABean() {
        contextRunner.withPropertyValues(completeSettings()).run(context -> {
            assertThat(context.getBean(EmailTransport.class)).isInstanceOf(SmtpEmailTransport.class);
            assertThat(context).doesNotHaveBean(Executor.class);
            assertThat(context).doesNotHaveBean(JavaMailSender.class);
        });
    }

    @Test
    void startsAndWarnsOnceWhenSwitchedOnWithoutAHost() {
        try (LogCapture logs = LogCapture.ofRoot()) {
            contextRunner
                    .withPropertyValues(
                            "conluz.mail.enabled=true",
                            "conluz.mail.username=" + USERNAME,
                            "conluz.mail.password=" + PASSWORD,
                            "conluz.mail.from-address=" + FROM_ADDRESS)
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context.getBean(EmailTransport.class))
                                .isInstanceOf(UnconfiguredEmailTransport.class);
                        assertThat(logs.warningsAndAbove())
                                .singleElement()
                                .satisfies(event -> {
                                    assertThat(event.getFormattedMessage()).isEqualTo(
                                            "Email sending is enabled but not configured (missing or invalid: host);"
                                                    + " every email will fail");
                                    assertThat(event.getThrowableProxy()).isNull();
                                });

                        // Every email then fails as any other failure does
                        logs.clear();
                        context.getBean(EmailSender.class).send(email("UNCONFIGURED"));
                        await().atMost(Duration.ofSeconds(10)).until(() -> !logs.warningsAndAbove().isEmpty());
                        assertThat(logs.warningsAndAbove())
                                .extracting(ILoggingEvent::getFormattedMessage)
                                .containsExactly("Email UNCONFIGURED not sent: EmailNotConfiguredException");
                    });
            assertNoSensitiveData(logs.all(), USERNAME, FROM_ADDRESS);
        }
    }

    @Test
    void namesEveryInvalidSettingButNoValue() {
        try (LogCapture logs = LogCapture.of(EmailConfiguration.class)) {
            contextRunner
                    .withPropertyValues(
                            "conluz.mail.enabled=true",
                            "conluz.mail.host= ",
                            "conluz.mail.port=not-a-port",
                            "conluz.mail.username=" + USERNAME)
                    .run(context -> assertThat(context).hasNotFailed());

            List<ILoggingEvent> warnings = logs.warningsAndAbove();
            assertThat(warnings)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .containsExactly("Email sending is enabled but not configured"
                            + " (missing or invalid: host, port, from-address, password); every email will fail");
            assertThat(warnings.get(0).getLevel()).isEqualTo(Level.WARN);
        }
    }

    @Test
    void acceptsCompleteSettingsWithoutWarning() {
        try (LogCapture logs = LogCapture.of(EmailConfiguration.class)) {
            contextRunner.withPropertyValues(completeSettings()).run(context -> assertThat(context).hasNotFailed());

            assertThat(logs.warningsAndAbove()).isEmpty();
        }
    }

    @Test
    void boundsEveryWaitAndHardensTheConnection() {
        JavaMailSenderImpl mailSender = EmailConfiguration.mailSender(new EmailProperties(true, "smtp.example.org",
                "587", USERNAME, PASSWORD, FROM_ADDRESS, FROM_NAME, true, null));

        Properties properties = mailSender.getJavaMailProperties();
        assertThat(properties.getProperty("mail.smtp.connectiontimeout")).isEqualTo("5000");
        assertThat(properties.getProperty("mail.smtp.timeout")).isEqualTo("5000");
        assertThat(properties.getProperty("mail.smtp.writetimeout")).isEqualTo("5000");
        assertThat(properties.getProperty("mail.debug")).isEqualTo("false");
        assertThat(properties.getProperty("mail.smtp.starttls.enable")).isEqualTo("true");
        assertThat(properties.getProperty("mail.smtp.starttls.required")).isEqualTo("true");
        assertThat(properties.getProperty("mail.smtp.ssl.checkserveridentity")).isEqualTo("true");
        assertThat(properties.getProperty("mail.smtp.auth")).isEqualTo("true");
        assertThat(mailSender.getSession().getDebug()).isFalse();
        assertThat(mailSender.getHost()).isEqualTo("smtp.example.org");
        assertThat(mailSender.getPort()).isEqualTo(587);
        assertThat(mailSender.getDefaultEncoding()).isEqualTo("UTF-8");
    }

    @Test
    void doesNotAuthenticateWithoutAUsername() {
        JavaMailSenderImpl mailSender = EmailConfiguration.mailSender(new EmailProperties(true, "smtp.example.org",
                "25", null, null, FROM_ADDRESS, null, false, null));

        Properties properties = mailSender.getJavaMailProperties();
        assertThat(properties.getProperty("mail.smtp.auth")).isEqualTo("false");
        assertThat(properties.getProperty("mail.smtp.starttls.required")).isEqualTo("false");
        assertThat(mailSender.getUsername()).isNull();
    }

    @Test
    void neverPrintsThePasswordOfItsSettings() {
        EmailProperties properties = new EmailProperties(true, "smtp.example.org", "587", USERNAME, PASSWORD,
                FROM_ADDRESS, FROM_NAME, true, null);

        assertThat(properties.toString()).doesNotContain(PASSWORD).doesNotContain(USERNAME);
    }

    @Test
    @DisplayName("EML-006 a valid reply-to address is used, without warning")
    void aValidReplyToIsUsedWithoutWarning() {
        try (LogCapture logs = LogCapture.ofRoot()) {
            contextRunner.withPropertyValues(completeSettings())
                    .withPropertyValues("conluz.mail.reply-to= " + REPLY_TO + " ")
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context.getBean(EmailTransport.class)).isInstanceOf(SmtpEmailTransport.class);
                    });

            assertThat(logs.warningsAndAbove()).isEmpty();
            assertThat(EmailConfiguration.replyTo(" " + REPLY_TO + " ", emailValidator()))
                    .extracting(InternetAddress::getAddress)
                    .isEqualTo(REPLY_TO);
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "\t"})
    @DisplayName("EML-006 an unset or blank reply-to address means no Reply-To, without warning")
    void anUnsetOrBlankReplyToMeansNone(String replyTo) {
        try (LogCapture logs = LogCapture.ofRoot()) {
            ApplicationContextRunner runner = contextRunner.withPropertyValues(completeSettings());
            if (replyTo != null) {
                runner = runner.withPropertyValues("conluz.mail.reply-to=" + replyTo);
            }
            runner.run(context -> assertThat(context).hasNotFailed());

            assertThat(logs.warningsAndAbove()).isEmpty();
            assertThat(EmailConfiguration.replyTo(replyTo, emailValidator())).isNull();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "respuestas.secretas",
            "respuestas.secretas@",
            "@respuestas.secretas.example.org",
            "respuestas secretas@example.org",
            "Respuestas <respuestas.secretas@example.org>",
            "respuestas.secretas@example.org, otra@example.org"
    })
    @DisplayName("EML-006 an invalid reply-to address does not stop startup: one warning names the setting, never its "
            + "value, and no Reply-To is sent")
    void anInvalidReplyToStartsWithOneWarningAndNoReplyTo(String replyTo) {
        try (LogCapture logs = LogCapture.ofRoot()) {
            contextRunner.withPropertyValues(completeSettings())
                    .withPropertyValues("conluz.mail.reply-to=" + replyTo)
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context.getBean(EmailTransport.class)).isInstanceOf(SmtpEmailTransport.class);
                    });

            assertThat(logs.warningsAndAbove())
                    .singleElement()
                    .satisfies(event -> {
                        assertThat(event.getLevel()).isEqualTo(Level.WARN);
                        assertThat(event.getFormattedMessage()).isEqualTo("CONLUZ_MAIL_REPLY_TO is not a valid email "
                                + "address; emails will be sent without Reply-To");
                        assertThat(event.getThrowableProxy()).isNull();
                    });
            assertNoSensitiveData(logs.all(), replyTo, "respuestas");
            logs.clear();
            assertThat(EmailConfiguration.replyTo(replyTo, emailValidator())).isNull();
        }
    }

    @Test
    void withSendingDisabled_theReplyToIsNotChecked() {
        try (LogCapture logs = LogCapture.ofRoot()) {
            contextRunner.withPropertyValues("conluz.mail.reply-to=not-an-address")
                    .run(context -> assertThat(context.getBean(EmailTransport.class))
                            .isInstanceOf(DisabledEmailTransport.class));

            assertThat(logs.warningsAndAbove()).isEmpty();
        }
    }

    private static String[] completeSettings() {
        return new String[]{
                "conluz.mail.enabled=true",
                "conluz.mail.host=smtp.example.org",
                "conluz.mail.port=587",
                "conluz.mail.username=" + USERNAME,
                "conluz.mail.password=" + PASSWORD,
                "conluz.mail.from-address=" + FROM_ADDRESS,
                "conluz.mail.from-name=" + FROM_NAME
        };
    }
}
