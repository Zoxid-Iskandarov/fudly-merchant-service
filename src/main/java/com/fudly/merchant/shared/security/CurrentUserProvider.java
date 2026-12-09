package com.fudly.merchant.shared.security;

import lombok.experimental.UtilityClass;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Objects;
import java.util.UUID;

@UtilityClass
public class CurrentUserProvider {
    private static final String ADMIN_ROLE = "ADMIN";

    public static CurrentUser getCurrentUser(Jwt jwt) {
        return new CurrentUser(getUserId(jwt), isAdmin(jwt));
    }

    public static UUID getUserId(Jwt jwt) {
        return UUID.fromString(Objects.requireNonNull(jwt.getSubject()));
    }

    private static boolean isAdmin(Jwt jwt) {
        return JwtRoles.extract(jwt).contains(ADMIN_ROLE);
    }
}
