package io.github.inbox.notification.mail;

import io.github.inbox.contract.OrderCreatedEvent;
import io.github.inbox.contract.OrderLine;
import io.micrometer.core.instrument.Timer;
import net.logstash.logback.marker.Markers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import static io.github.inbox.contract.ObservabilityVocabulary.CUSTOMER_ID;
import static io.github.inbox.contract.ObservabilityVocabulary.EVENT_ACTION;
import static io.github.inbox.contract.ObservabilityVocabulary.NOTIFICATION_MAIL_SENT;
import static io.github.inbox.contract.ObservabilityVocabulary.ORDER_ID;

/**
 * Sends the confirmation of a placed order and records that it was sent.
 * <p>
 * The record is written after the mail server accepted the message: a mail that failed is not recorded, and a mail
 * that was sent stays sent even if the record then fails.
 * <p>
 * A repeated event is normally stopped by the inbox. One replayed after the inbox has forgotten its id (past
 * {@code oncebox.inbox.clean-up.ttl}) finds its record here and is not mailed again.
 */
@Component
public class OrderConfirmationMailer {

    private static final Logger log = LoggerFactory.getLogger(OrderConfirmationMailer.class);

    private final JavaMailSender mailSender;
    private final NotificationRepository notifications;
    private final MailProperties properties;
    private final NotificationMetrics metrics;
    private final Clock clock;

    public OrderConfirmationMailer(JavaMailSender mailSender,
                                   NotificationRepository notifications,
                                   MailProperties properties,
                                   NotificationMetrics metrics,
                                   Clock clock) {
        this.mailSender = mailSender;
        this.notifications = notifications;
        this.properties = properties;
        this.metrics = metrics;
        this.clock = clock;
    }

    public void sendConfirmation(UUID eventId, OrderCreatedEvent order) {
        if (notifications.existsByEventId(eventId)) {
            log.info("Confirmation of order {} was already sent for event {}, not sending it again",
                 order.orderId(), eventId);
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.from());
        message.setTo(order.customerEmail());
        message.setSubject(subject(order));
        message.setText(body(order));
        Timer.Sample timing = metrics.startSend();
        try {
            mailSender.send(message);
        } catch (MailException e) {
            metrics.sendFailed(timing);
            metrics.failed();
            throw e;
        }
        metrics.sendSucceeded(timing);
        metrics.sent();

        log.info(Markers.appendEntries(Map.of(
                EVENT_ACTION, NOTIFICATION_MAIL_SENT,
                ORDER_ID, String.valueOf(order.orderId()),
                CUSTOMER_ID, String.valueOf(order.customerId())
            )), "Confirmation email sent for order {} to customer {}",
            order.orderId(), order.customerId());

        notifications.save(new NotificationEntity(eventId, order.orderId(), order.customerEmail(), message.getSubject(),
            clock.instant()));
    }

    static String subject(OrderCreatedEvent order) {
        return "Your order %d is confirmed".formatted(order.orderId());
    }

    private static String body(OrderCreatedEvent order) {
        StringBuilder text = new StringBuilder("Thank you for your order %d.%n%n".formatted(order.orderId()));
        for (OrderLine line : order.lines()) {
            text.append("%d x %s at %s %s%n".formatted(
                line.quantity(), line.productId(), line.unitPrice().toPlainString(), order.currency()));
        }
        text.append("%nTotal: %s %s%n".formatted(order.totalAmount().toPlainString(), order.currency()));
        return text.toString();
    }
}
