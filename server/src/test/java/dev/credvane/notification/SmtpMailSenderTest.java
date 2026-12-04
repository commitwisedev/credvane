package dev.credvane.notification;

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import dev.credvane.source.OutboundUrlGuard;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sends real SMTP to an in-process server. */
class SmtpMailSenderTest {

    GreenMail smtp;

    @BeforeEach
    void start() {
        smtp = new GreenMail(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP));
        smtp.start();
    }

    @AfterEach
    void stop() {
        smtp.stop();
    }

    NotificationSettings settings(String username) {
        return new NotificationSettings(UUID.randomUUID(), true, "127.0.0.1", smtp.getSmtp().getPort(),
                SmtpSecurity.NONE, username, null, "credvane@example.com", "Credvane", Instant.now());
    }

    @Test
    void sendsPlainTextWithTheConfiguredSender() throws Exception {
        new SmtpMailSender(new OutboundUrlGuard(true)).send(settings(null), null, new MailSender.Mail(
                "credvane@example.com", "Credvane", "alice@example.com", "[Credvane · Acme] Täst", "Hello\n"));

        MimeMessage[] received = smtp.getReceivedMessages();
        assertEquals(1, received.length);
        assertEquals("[Credvane · Acme] Täst", received[0].getSubject());
        assertTrue(received[0].getFrom()[0].toString().contains("credvane@example.com"));
        assertEquals("auto-generated", received[0].getHeader("Auto-Submitted")[0]);
        assertTrue(((String) received[0].getContent()).contains("Hello"));
    }

    @Test
    void authenticatesWhenAUsernameIsSet() {
        smtp.setUser("mailer", "s3cret");
        new SmtpMailSender(new OutboundUrlGuard(true)).send(settings("mailer"), "s3cret", new MailSender.Mail(
                "credvane@example.com", null, "alice@example.com", "Subject", "Body"));

        assertEquals(1, smtp.getReceivedMessages().length);
    }

    @Test
    void anUnreachableServerIsAMailException() {
        NotificationSettings down = settings(null);
        smtp.stop();
        assertThrows(MailSender.MailException.class, () -> new SmtpMailSender(new OutboundUrlGuard(true)).send(down,
                null, new MailSender.Mail("credvane@example.com", null, "alice@example.com", "Subject", "Body")));
    }

    @Test
    void privateHostsAreRefusedUnlessAllowed() {
        MailSender.MailException e = assertThrows(MailSender.MailException.class,
                () -> new SmtpMailSender(new OutboundUrlGuard(false)).send(settings(null), null,
                        new MailSender.Mail("credvane@example.com", null, "alice@example.com", "Subject", "Body")));
        assertTrue(e.getMessage().contains("private or local"), e.getMessage());
        assertEquals(0, smtp.getReceivedMessages().length);
    }
}
