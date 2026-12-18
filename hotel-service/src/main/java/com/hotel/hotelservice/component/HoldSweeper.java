package com.hotel.hotelservice.component;

import com.hotel.common.time.Times;
import com.hotel.hotelservice.service.HoldService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Safety net: the booking service normally releases its own expired holds. If
 * it crashed after creating a hold (orphan) or could not reach us, this job
 * frees the stock a couple of minutes after the hold's expiry.
 */
@Component
public class HoldSweeper {

	private static final Logger log = LoggerFactory.getLogger(HoldSweeper.class);

	private final HoldService holds;
	private final long graceSeconds;

	public HoldSweeper(HoldService holds, @Value("${hold.sweep-grace-seconds:120}") long graceSeconds) {
		this.holds = holds;
		this.graceSeconds = graceSeconds;
	}

	@Scheduled(fixedDelayString = "${hold.sweep-ms:30000}")
	public void sweep() {
		try {
			for (String ref : holds.overdueHolds(Times.nowUtc().minusSeconds(graceSeconds))) {
				holds.expire(ref); // conditional UPDATE: safe even if two instances run this at the same moment
			}
		} catch (RuntimeException e) {
			log.warn("hold sweep failed, will retry: {}", e.getMessage());
		}
	}
}
