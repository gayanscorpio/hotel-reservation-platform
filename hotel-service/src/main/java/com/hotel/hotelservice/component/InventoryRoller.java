package com.hotel.hotelservice.component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps one year of nightly inventory rows ahead of today for every room type
 * (existing rows are left untouched).
 */
@Component
public class InventoryRoller {
	private static final Logger log = LoggerFactory.getLogger(InventoryRoller.class);

	private final JdbcClient jdbc;

	public InventoryRoller(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Scheduled(initialDelay = 10_000, fixedDelayString = "PT6H")
	public void extendInventory() {
		try {
			int added = jdbc
					.sql("""
							insert ignore into room_inventory (room_type_id, night, total_units, held_units, booked_units, price_cents)
							select rt.id, d.night, rt.total_units, 0, 0,
							       rt.base_price_cents + case when dayofweek(d.night) in (6, 7) then 3000 else 0 end   -- weekend rate
							  from room_type rt
							  join (with recursive dates as (
							          select curdate() as night
							          union all
							          select date_add(night, interval 1 day) from dates where night < date_add(curdate(), interval 365 day))
							        select night from dates) d
							""")
					.update();
			if (added > 0) {
				log.info("inventory extended: {} new room-nights", added);
			}
		} catch (RuntimeException e) {
			log.warn("inventory roll failed, will retry: {}", e.getMessage());
		}
	}

}
