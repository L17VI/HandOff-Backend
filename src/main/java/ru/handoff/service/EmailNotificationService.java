package ru.handoff.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import ru.handoff.config.MailProperties;
import ru.handoff.entity.NotificationType;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Best-effort email notification sender with SMTP header sanitization and strict failure isolation
 * so mail outages never roll back database transactions or leak sensitive content into logs.
 */
@Slf4j
@Service
public class EmailNotificationService {

    private static final String DEFAULT_FROM = "noreply@handoff.local";
    private static final Pattern BASIC_EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+$");

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final MailProperties mailProperties;

    public EmailNotificationService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            MailProperties mailProperties
    ) {
        this.mailSenderProvider = Objects.requireNonNull(mailSenderProvider, "mailSenderProvider must not be null");
        this.mailProperties = Objects.requireNonNull(mailProperties, "mailProperties must not be null");
    }

    /**
     * Sends a plain-text notification email when mail delivery is enabled and a {@link JavaMailSender}
     * bean is available. Failures are logged safely without propagating exceptions.
     */
    public void sendNotificationEmail(
            Long recipientUserId,
            String recipientEmail,
            String subject,
            String body,
            NotificationType type,
            Long requestId
    ) {
        if (!mailProperties.isEnabled()) {
            return;
        }
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            return;
        }
        if (recipientEmail == null || recipientEmail.isBlank()
                || recipientEmail.indexOf('\r') >= 0 || recipientEmail.indexOf('\n') >= 0) {
            return;
        }
        String trimmedRecipient = recipientEmail.trim();
        if (!BASIC_EMAIL_PATTERN.matcher(trimmedRecipient).matches()) {
            log.warn("Skipped notification email due to invalid recipient address format: recipientUserId={}, requestId={}, type={}",
                    recipientUserId, requestId, type != null ? type.name() : "UNKNOWN");
            return;
        }

        String sanitizedFrom = sanitizeHeaderValue(mailProperties.getFrom());
        if (sanitizedFrom.isEmpty()) {
            sanitizedFrom = DEFAULT_FROM;
        }
        String sanitizedSubject = sanitizeHeaderValue(subject);

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(sanitizedFrom);
        message.setTo(trimmedRecipient);
        message.setSubject(sanitizedSubject);
        message.setText(body != null ? body : "");

        try {
            mailSender.send(message);
        } catch (RuntimeException ex) {
            log.warn("Failed to send notification email: recipientUserId={}, requestId={}, type={}, error={}",
                    recipientUserId, requestId, type != null ? type.name() : "UNKNOWN", ex.getClass().getSimpleName());
        }
    }

    /**
     * Sends a password reset email containing a single-use link when mail delivery is enabled
     * and a {@link JavaMailSender} bean is available. Never logs {@code resetLink} or token values.
     */
    public void sendPasswordResetEmail(
            Long recipientUserId,
            String recipientEmail,
            String resetLink,
            long ttlMinutes
    ) {
        if (!mailProperties.isEnabled()) {
            return;
        }
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            return;
        }
        if (recipientEmail == null || recipientEmail.isBlank()
                || recipientEmail.indexOf('\r') >= 0 || recipientEmail.indexOf('\n') >= 0) {
            return;
        }
        String trimmedRecipient = recipientEmail.trim();
        if (!BASIC_EMAIL_PATTERN.matcher(trimmedRecipient).matches()) {
            log.warn("Skipped password reset email due to invalid recipient address format: recipientUserId={}",
                    recipientUserId);
            return;
        }
        if (resetLink == null || resetLink.isBlank()
                || resetLink.indexOf('\r') >= 0 || resetLink.indexOf('\n') >= 0) {
            log.warn("Skipped password reset email due to invalid reset link: recipientUserId={}",
                    recipientUserId);
            return;
        }

        String sanitizedFrom = sanitizeHeaderValue(mailProperties.getFrom());
        if (sanitizedFrom.isEmpty()) {
            sanitizedFrom = DEFAULT_FROM;
        }
        String sanitizedSubject = sanitizeHeaderValue("Восстановление пароля — Handoff");
        String body = "Здравствуйте!\n\n"
                + "Был запрошен сброс пароля для вашей учётной записи Handoff.\n"
                + "Чтобы установить новый пароль, перейдите по ссылке (действительна "
                + ttlMinutes + " мин.):\n"
                + resetLink + "\n\n"
                + "Если вы не запрашивали сброс пароля, просто проигнорируйте это письмо.\n";

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(sanitizedFrom);
        message.setTo(trimmedRecipient);
        message.setSubject(sanitizedSubject);
        message.setText(body);

        try {
            mailSender.send(message);
        } catch (RuntimeException ex) {
            log.warn("Failed to send password reset email: recipientUserId={}, error={}",
                    recipientUserId, ex.getClass().getSimpleName());
        }
    }

    private static String sanitizeHeaderValue(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\r", "").replace("\n", "").trim();
    }
}
