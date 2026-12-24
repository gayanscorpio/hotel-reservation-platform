package com.hotel.payment.controller;

import com.hotel.common.web.ApiException;
import com.hotel.payment.config.PaymentProperties;
import com.hotel.payment.dto.ProviderWebhook;
import com.hotel.payment.model.Payment;
import com.hotel.payment.model.PaymentStatus;
import com.hotel.payment.provider.PaymentProvider;
import com.hotel.payment.repository.PaymentRepository;
import com.hotel.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

/**
 * The provider calls us here when a payment finally settles ("the timeout one
 * actually succeeded"). Nobody logs in for this call, so we prove it is the
 * provider with a signature: X-Signature = hex( HMAC-SHA256( secret,
 * "paymentId|outcome|providerRef|failureCode|timestamp" ) ) Messages older than
 * 5 minutes are refused (replay protection). Disabled while
 * payment.provider.webhook-secret is empty. Settling is idempotent, so the
 * provider may send the same webhook many times.
 */
@RestController
@RequestMapping("/webhooks")
public class WebhookController {

	private static final Logger log = LoggerFactory.getLogger(WebhookController.class);

	private final PaymentProperties props;
	private final PaymentRepository payments;
	private final PaymentService service;

	public WebhookController(PaymentProperties props, PaymentRepository payments, PaymentService service) {
		this.props = props;
		this.payments = payments;
		this.service = service;
	}

	@PostMapping("/provider")
	public void provider(@RequestHeader(value = "X-Signature", required = false) String signature,
			@RequestBody ProviderWebhook hook) {
		String secret = props.provider().webhookSecret();
		if (secret == null || secret.isBlank()) {
			throw ApiException.notFound("Resource"); // feature switched off
		}
		String signed = hook.paymentId() + "|" + hook.outcome() + "|" + nz(hook.providerRef()) + "|"
				+ nz(hook.failureCode()) + "|" + hook.timestamp();
		if (signature == null || !constantTimeEquals(sign(secret, signed), signature)) {
			throw ApiException.notFound("Resource"); // do not tell attackers what failed
		}
		if (Math.abs(Instant.now().getEpochSecond() - hook.timestamp()) > 300) {
			throw ApiException.badRequest("STALE_WEBHOOK", "Timestamp too old");
		}
		Payment p = payments.findById(hook.paymentId()).orElse(null);
		if (p == null || p.status().isFinal()) {
			return; // unknown or already settled: nothing to do
		}
		PaymentProvider.Result r = "SUCCEEDED".equals(hook.outcome()) ? PaymentProvider.Result.ok(hook.providerRef())
				: PaymentProvider.Result.declined(hook.failureCode());
		if (p.status() == PaymentStatus.CREATED) {
			return; // the guest has not even pressed Pay; ignore
		}
		service.applyOutcome(p, r);
		log.info("webhook settled payment {} as {}", p.id(), hook.outcome());
	}

	private static String nz(String s) {
		return s == null ? "" : s;
	}

	static String sign(String secret, String data) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static boolean constantTimeEquals(String a, String b) {
		return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
	}
}
