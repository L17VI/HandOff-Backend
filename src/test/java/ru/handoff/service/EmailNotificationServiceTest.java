package ru.handoff.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import ru.handoff.config.MailProperties;
import ru.handoff.entity.NotificationType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailNotificationServiceTest {

    @Mock
    private ObjectProvider<JavaMailSender> mailSenderProvider;

    @Mock
    private JavaMailSender mailSender;

    @Test
    void shouldSendEmailWhenEnabledAndMailSenderAvailable() {
        MailProperties props = new MailProperties();
        props.setEnabled(true);
        props.setFrom("noreply@handoff.local");
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);

        EmailNotificationService service = new EmailNotificationService(mailSenderProvider, props);
        service.sendNotificationEmail(
                7L,
                "student@handoff.local",
                "Напоминание #10",
                "Пора вернуть оборудование.",
                NotificationType.RETURN_REMINDER,
                10L
        );

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        SimpleMailMessage msg = captor.getValue();
        assertThat(msg.getFrom()).isEqualTo("noreply@handoff.local");
        assertThat(msg.getTo()).containsExactly("student@handoff.local");
        assertThat(msg.getSubject()).isEqualTo("Напоминание #10");
        assertThat(msg.getText()).isEqualTo("Пора вернуть оборудование.");
    }

    @Test
    void shouldSkipWhenDisabled() {
        MailProperties props = new MailProperties();
        props.setEnabled(false);

        EmailNotificationService service = new EmailNotificationService(mailSenderProvider, props);
        service.sendNotificationEmail(
                7L,
                "student@handoff.local",
                "Subject",
                "Body",
                NotificationType.OVERDUE_ALERT,
                10L
        );

        verify(mailSenderProvider, never()).getIfAvailable();
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void shouldSkipWhenMailSenderMissing() {
        MailProperties props = new MailProperties();
        props.setEnabled(true);
        when(mailSenderProvider.getIfAvailable()).thenReturn(null);

        EmailNotificationService service = new EmailNotificationService(mailSenderProvider, props);
        assertThatCode(() -> service.sendNotificationEmail(
                7L,
                "student@handoff.local",
                "Subject",
                "Body",
                NotificationType.OVERDUE_ALERT,
                10L
        )).doesNotThrowAnyException();

        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void shouldSkipWhenRecipientEmailBlankOrInvalid() {
        MailProperties props = new MailProperties();
        props.setEnabled(true);
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);

        EmailNotificationService service = new EmailNotificationService(mailSenderProvider, props);
        service.sendNotificationEmail(7L, null, "Subject", "Body", NotificationType.OVERDUE_ALERT, 1L);
        service.sendNotificationEmail(7L, "   ", "Subject", "Body", NotificationType.OVERDUE_ALERT, 1L);
        service.sendNotificationEmail(7L, "not-an-email", "Subject", "Body", NotificationType.OVERDUE_ALERT, 1L);
        service.sendNotificationEmail(7L, "a@b.com\r\nBcc:evil@x.com", "Subject", "Body", NotificationType.OVERDUE_ALERT, 1L);

        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void shouldSanitizeCrLfInSubjectAndFromToPreventHeaderInjection() {
        MailProperties props = new MailProperties();
        props.setEnabled(true);
        props.setFrom("sender@handoff.local\r\nBcc: attacker@evil.test");
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);

        EmailNotificationService service = new EmailNotificationService(mailSenderProvider, props);
        service.sendNotificationEmail(
                7L,
                "student@handoff.local",
                "Заявка #5\r\nBcc: attacker@evil.test",
                "Текст уведомления",
                NotificationType.NEW_REQUEST,
                5L
        );

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        SimpleMailMessage msg = captor.getValue();
        assertThat(msg.getFrom()).doesNotContain("\r").doesNotContain("\n");
        assertThat(msg.getSubject()).doesNotContain("\r").doesNotContain("\n");
    }

    @Test
    void shouldSwallowMailExceptionWithoutPropagating() {
        MailProperties props = new MailProperties();
        props.setEnabled(true);
        props.setFrom("noreply@handoff.local");
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        doThrow(new MailSendException("SMTP unavailable")).when(mailSender).send(any(SimpleMailMessage.class));

        EmailNotificationService service = new EmailNotificationService(mailSenderProvider, props);
        assertThatCode(() -> service.sendNotificationEmail(
                7L,
                "student@handoff.local",
                "Просрочка",
                "Текст",
                NotificationType.OVERDUE_ALERT,
                42L
        )).doesNotThrowAnyException();

        verify(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void shouldSendPasswordResetEmailWithSanitizedHeaders() {
        MailProperties props = new MailProperties();
        props.setEnabled(true);
        props.setFrom("sender@handoff.local\r\nBcc: attacker@evil.test");
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);

        EmailNotificationService service = new EmailNotificationService(mailSenderProvider, props);
        service.sendPasswordResetEmail(
                7L,
                "student@handoff.local",
                "http://localhost:5173/reset-password?token=opaque-test-token",
                30L
        );

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        SimpleMailMessage msg = captor.getValue();
        assertThat(msg.getFrom()).doesNotContain("\r").doesNotContain("\n");
        assertThat(msg.getSubject()).doesNotContain("\r").doesNotContain("\n");
        assertThat(msg.getTo()).containsExactly("student@handoff.local");
        assertThat(msg.getText())
                .contains("http://localhost:5173/reset-password?token=opaque-test-token")
                .contains("30 мин.");
    }

    @Test
    void shouldSkipPasswordResetEmailWhenDisabledMissingSenderInvalidRecipientOrLink() {
        MailProperties disabled = new MailProperties();
        disabled.setEnabled(false);
        EmailNotificationService disabledService = new EmailNotificationService(mailSenderProvider, disabled);
        disabledService.sendPasswordResetEmail(1L, "a@b.local", "https://example.test/reset?token=x", 30L);
        verify(mailSenderProvider, never()).getIfAvailable();

        MailProperties enabled = new MailProperties();
        enabled.setEnabled(true);
        when(mailSenderProvider.getIfAvailable()).thenReturn(null);
        EmailNotificationService noSenderService = new EmailNotificationService(mailSenderProvider, enabled);
        assertThatCode(() -> noSenderService.sendPasswordResetEmail(
                1L, "a@b.local", "https://example.test/reset?token=x", 30L))
                .doesNotThrowAnyException();

        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        noSenderService.sendPasswordResetEmail(1L, "not-an-email", "https://example.test/reset?token=x", 30L);
        noSenderService.sendPasswordResetEmail(1L, "a@b.local\r\nBcc:evil@x", "https://example.test/reset?token=x", 30L);
        noSenderService.sendPasswordResetEmail(1L, "a@b.local", "https://example.test/reset\r\ninjected", 30L);
        noSenderService.sendPasswordResetEmail(1L, "a@b.local", "   ", 30L);
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void shouldSwallowMailExceptionOnPasswordResetEmail() {
        MailProperties props = new MailProperties();
        props.setEnabled(true);
        props.setFrom("noreply@handoff.local");
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        doThrow(new MailSendException("SMTP down")).when(mailSender).send(any(SimpleMailMessage.class));

        EmailNotificationService service = new EmailNotificationService(mailSenderProvider, props);
        assertThatCode(() -> service.sendPasswordResetEmail(
                7L,
                "student@handoff.local",
                "http://localhost:5173/reset-password?token=opaque-test-token",
                30L
        )).doesNotThrowAnyException();

        verify(mailSender).send(any(SimpleMailMessage.class));
    }
}
