package com.hotel.common.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/**
 * Turns the claims of our JWT into Spring authorities: scope -> SCOPE_x, roles
 * -> ROLE_x.
 */

public final class JwtAuthConverter {

	private JwtAuthConverter() {
	}

	/**
	 * This reads the roles claim and adds the ROLE_ prefix, so SERVICE becomes ROLE_SERVICE.
	 * @return
	 */
	public static JwtAuthenticationConverter create() {
		JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(jwt -> {
			List<GrantedAuthority> out = new ArrayList<>(scopes.convert(jwt));
			List<String> roles = jwt.getClaimAsStringList("roles");
			if (roles != null) {
				roles.forEach(r -> out.add(new SimpleGrantedAuthority("ROLE_" + r)));
			}
			return out;
		});
		return converter;
	}

	/** Hotel ids a hotel manager may manage (claim 'hotel_ids'). */
	public static List<Long> hotelIds(Jwt jwt) {
		List<Object> raw = jwt.getClaim("hotel_ids");
		if (raw == null)
			return List.of();
		return raw.stream().map(o -> ((Number) o).longValue()).toList();
	}

	public static boolean hasRole(Jwt jwt, String role) {
		List<String> roles = jwt.getClaimAsStringList("roles");
		return roles != null && roles.contains(role);
	}

}
