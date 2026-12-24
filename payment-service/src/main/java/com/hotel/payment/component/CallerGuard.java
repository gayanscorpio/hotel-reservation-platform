package com.hotel.payment.component;

import com.hotel.common.web.ApiException;
import com.hotel.payment.config.PaymentProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Answers "who is calling?" from the already-verified JWT (signature checked by Spring Security).
 * We never trust a user id sent in a body or header from a browser - only the token's subject.
 */
@Component
public class CallerGuard {

    private final PaymentProperties props;

    public CallerGuard(PaymentProperties props) {
        this.props = props;
    }

    /** The subject (user id, or client id for service tokens) of the current request. */
    public String subject() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.getPrincipal() instanceof Jwt jwt && jwt.getSubject() != null) {
            return jwt.getSubject();
        }
        throw ApiException.badRequest("NO_SUBJECT", "Token has no subject");
    }

    /** Only trusted services (booking-service) may call /internal/**. A guest's token gets 404, as if the URL did not exist. */
    public void requireInternalCaller() {
        if (!props.security().internalCallers().contains(subject())) {
            throw ApiException.notFound("Resource");
        }
    }
}
