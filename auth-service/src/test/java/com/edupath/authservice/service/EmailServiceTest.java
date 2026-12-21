package com.edupath.authservice.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock
    private JavaMailSender mailSender;

    private EmailService emailService;
    private Logger emailLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        emailService = new EmailService(mailSender);
        ReflectionTestUtils.setField(emailService, "fromEmail", "sender@example.com");
        ReflectionTestUtils.setField(emailService, "frontendUrl", "https://edupath.example.com");

        emailLogger = (Logger) LoggerFactory.getLogger(EmailService.class);
        appender = new ListAppender<>();
        appender.start();
        emailLogger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        emailLogger.detachAppender(appender);
    }

    private String collectedLogs() {
        return appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.joining("\n"));
    }

    @Test
    void sendPasswordResetEmail_success_doesNotLogTokenUrlOrEmail() {
        String token = "super-secret-reset-token-12345";
        String recipient = "victim@example.com";
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));

        boolean sent = emailService.sendPasswordResetEmail(recipient, token);

        assertTrue(sent);
        verify(mailSender, times(1)).send(any(MimeMessage.class));
        String logs = collectedLogs();
        assertFalse(logs.contains(token));
        assertFalse(logs.contains("reset-password?token="));
        assertFalse(logs.contains(recipient));
    }

    @Test
    void sendPasswordResetEmail_failure_logsOnlyGenericStatusAndExceptionClass() {
        String token = "super-secret-reset-token-67890";
        String recipient = "victim@example.com";
        String sensitiveExMsg = "SMTP auth failed for victim@example.com with token=" + token;
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException(sensitiveExMsg)).when(mailSender).send(any(MimeMessage.class));

        boolean sent = emailService.sendPasswordResetEmail(recipient, token);

        assertFalse(sent);
        String logs = collectedLogs();
        assertFalse(logs.contains(token));
        assertFalse(logs.contains("reset-password?token="));
        assertFalse(logs.contains(recipient));
        assertFalse(logs.contains(sensitiveExMsg));
        assertTrue(logs.contains("MailSendException"));
    }
}
