package org.egov.assistant.login;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The admin who is asking, read from their login token (already checked by {@link LoginConfig}).
 *
 * @param account     the account (tenant) they work in: the Keycloak realm that signed the token
 * @param id          their Keycloak user id, sent to LnP as {@code X-User-ID}
 * @param email       where the team replies to "Reach out to us"; null when the login has none
 * @param names       their own names, only used to take them out of what they type
 * @param services    the services they design; empty means every service of the account
 * @param token       their token, sent to LnP so it decides what they may see. Never stored, never sent to Claude.
 */
public record Admin(String account, String id, String email, Set<String> names, Set<String> services, String token) {

    /** A login needs one of these roles to use the assistant. */
    static final Set<String> ADMIN_ROLES = Set.of("ADMIN", "SUPERUSER", "LPMS_SYSTEM_ADMIN");
    private static final String DESIGNER = "_RL_SERVICE_DESIGNER";

    public static Admin from(Jwt token) {
        String issuer = token.getIssuer().toString();
        Set<String> names = new HashSet<>();
        for (String claim : List.of("name", "given_name", "family_name")) {
            String value = token.getClaimAsString(claim);
            if (value != null && !value.isBlank() && value.chars().noneMatch(Character::isDigit)) {
                names.add(value);
            }
        }
        String email = token.getClaimAsString("email");
        return new Admin(issuer.substring(issuer.lastIndexOf('/') + 1), token.getSubject(),
            email != null && email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") ? email : null,
            names, designedServices(roles(token)), token.getTokenValue());
    }

    public boolean mayRead(String serviceCode) {
        return services.isEmpty() || services.contains(serviceCode.toUpperCase(Locale.ROOT));
    }

    static Set<String> roles(Jwt token) {
        Set<String> roles = new TreeSet<>();
        if (token.getClaims().get("realm_access") instanceof Map<?, ?> access && access.get("roles") instanceof Collection<?> list) {
            list.forEach(role -> roles.add(String.valueOf(role).toUpperCase(Locale.ROOT)));
        }
        return roles;
    }

    /** A service designer ({@code FOOD_LICENCE_RL_service_designer}) sees the services they design; other admins see all. */
    private static Set<String> designedServices(Set<String> roles) {
        Set<String> services = new TreeSet<>();
        if (!roles.contains("SUPERUSER") && !roles.contains("LPMS_SYSTEM_ADMIN")) {
            roles.stream().filter(role -> role.endsWith(DESIGNER) && role.length() > DESIGNER.length())
                .forEach(role -> services.add(role.substring(0, role.length() - DESIGNER.length())));
        }
        return services;
    }

    /** Keeps the token out of logs. */
    @Override
    public String toString() {
        return "Admin[" + account + "/" + id + "]";
    }
}
