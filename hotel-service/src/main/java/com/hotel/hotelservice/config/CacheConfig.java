package com.hotel.hotelservice.config;

import java.time.Duration;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * Redis cache with a lifetime per cache.Redis NEVER holds the truth about
 * stock:the cached search result may be a few*seconds old,and the real check
 * happens when a hold is created(atomic UPDATE in MySQL).
 */

@Configuration
@EnableCaching
public class CacheConfig {

	@Bean
	RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory) {
		RedisCacheConfiguration base = RedisCacheConfiguration.defaultCacheConfig().disableCachingNullValues()
				.prefixCacheNameWith("hotel:");
		return RedisCacheManager.builder(connectionFactory).cacheDefaults(base.entryTtl(Duration.ofMinutes(10)))
				.withCacheConfiguration("hotel", base.entryTtl(Duration.ofMinutes(30))) // static hotel information
				.withCacheConfiguration("cities", base.entryTtl(Duration.ofHours(1)))
				.withCacheConfiguration("search", base.entryTtl(Duration.ofSeconds(20))) // availability: short on
																							// purpose (FR-S6)
				.transactionAware().build();
	}
}
