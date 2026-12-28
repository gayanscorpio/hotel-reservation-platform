package com.hotel.booking.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * One log line per outgoing call: method, URL, status, time. Never headers or
 * body, so no token can leak.
 */
@Component
public class OutboundCallLogger implements ClientHttpRequestInterceptor {

	private static final Logger log = LoggerFactory.getLogger("outbound");

	@Override
	public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
			throws IOException {
		long start = System.nanoTime();
		try {
			ClientHttpResponse response = execution.execute(request, body);
			log.info("{} {} -> {} ({} ms)", request.getMethod(), request.getURI(), response.getStatusCode().value(),
					(System.nanoTime() - start) / 1_000_000);
			return response;
		} catch (IOException | RuntimeException e) {
			log.error("{} {} failed after {} ms: {}: {}", request.getMethod(), request.getURI(),
					(System.nanoTime() - start) / 1_000_000, e.getClass().getSimpleName(), e.getMessage());
			throw e;
		}
	}
}
