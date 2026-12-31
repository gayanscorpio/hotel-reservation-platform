package com.hotel.notification.service;

import com.hotel.notification.config.NotificationProperties;
import com.hotel.notification.model.Notification;
import com.hotel.notification.repository.NotificationRepository;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Sends the PENDING emails. Runs every notification.dispatch-ms (2 s).
 *
 * For each due row: claim (PENDING -> SENDING, only one pod wins) -> SMTP send
 * -> SENT. SMTP error: back to PENDING with a growing delay (30 s, 60 s, ...),
 * FAILED after max-attempts. Crash while SENDING: the row is NOT resent
 * automatically (we cannot know if the mail left); after stuck-after-seconds it
 * becomes UNKNOWN for a person to check in the mailbox.
 */
@Service
public class EmailDispatcher {

	private static final Logger log = LoggerFactory.getLogger(EmailDispatcher.class);

	private final NotificationRepository repo;
	private final JavaMailSender mail;
	private final NotificationProperties props;

	public EmailDispatcher(NotificationRepository repo, JavaMailSender mail, NotificationProperties props) {
		this.repo = repo;
		this.mail = mail;
		this.props = props;
	}

	@Scheduled(fixedDelayString = "${notification.dispatch-ms:2000}")
	public void dispatch() {
		int stuck = repo.markStuckUnknown(Instant.now().minusSeconds(props.stuckAfterSeconds()));
		if (stuck > 0) {
			log.warn("{} email(s) were stuck in SENDING and are now UNKNOWN: check them by hand", stuck);
		}
		for (Notification n : repo.findDue(props.batchSize())) {
			if (!repo.claim(n.id())) {
				continue; // another pod took it
			}
			sendOne(n);
		}
	}

	private void sendOne(Notification n) {
		int attemptNo = n.attempts() + 1; // claim() already counted this try in the database
		try {
			MimeMessage message = mail.createMimeMessage();
			MimeMessageHelper h = new MimeMessageHelper(message, false, "UTF-8");
			h.setFrom(props.from());
			h.setTo(n.recipient());
			h.setSubject(n.subject());
			h.setText(n.body(), true); // true = the text is HTML
			mail.send(message);
			repo.markSent(n.id());
			log.info("{} for {} sent", n.type(), n.bookingRef());
		} catch (Exception failure) { // MailException, MessagingException ...
			Instant next = Instant.now().plusSeconds(props.retryBackoffSeconds() * attemptNo);
			repo.markFailedAttempt(n.id(), failure.getMessage(), next, props.maxAttempts());
			log.warn("{} for {} failed (try {}): {}", n.type(), n.bookingRef(), attemptNo,
					failure.getClass().getSimpleName());
		}
	}
}
