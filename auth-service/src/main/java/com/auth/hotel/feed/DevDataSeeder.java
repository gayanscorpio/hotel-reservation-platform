package com.auth.hotel.feed;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.auth.hotel.repository.UserRepository;

/**
 * Demo accounts for local use (switch off with auth.seed-demo-users=false).
 * Passwords are hashed at start-up.
 */
@Component
@ConditionalOnProperty(name = "auth.seed-demo-users", havingValue = "true")
public class DevDataSeeder implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);

	private final UserRepository users;
	private final PasswordEncoder encoder;
	private final String password;

	public DevDataSeeder(UserRepository users, PasswordEncoder encoder,
			@Value("${auth.demo-password:Passw0rd!demo}") String password) {
		this.users = users;
		this.encoder = encoder;
		this.password = password;
	}

	@Override
	public void run(ApplicationArguments args) {
		seed("sarah@example.com", "Sarah Guest", List.of("GUEST"), List.of());
		seed("manager@example.com", "Hotel Manager", List.of("HOTEL_MANAGER"), List.of(1L, 2L)); // manages hotels 1 and
																									// 2
		seed("support@example.com", "Support Agent", List.of("SUPPORT"), List.of());
		seed("admin@example.com", "Platform Admin", List.of("ADMIN"), List.of());
	}

	private void seed(String email, String name, List<String> roles, List<Long> hotels) {
		if (users.findByEmail(email).isPresent()) {
			return;
		}
		String id = UUID.randomUUID().toString();
		users.insert(id, email, encoder.encode(password), name);
		roles.forEach(r -> users.addRole(id, r));
		hotels.forEach(h -> users.addHotel(id, h));
		log.info("demo user created: {} ({})", email, roles);
	}

}
