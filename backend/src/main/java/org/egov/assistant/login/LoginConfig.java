package org.egov.assistant.login;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtIssuerAuthenticationManagerResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

/**
 * Who may use the assistant: anyone logged in to the admin console. The panel sends the console's own login token with
 * every call. It must be signed by an account (realm) of your Keycloak and hold an admin role. There is no second login,
 * and a new account works as soon as it exists.
 */
@Configuration
public class LoginConfig {

    private static final int MOST_ACCOUNTS_REMEMBERED = 2000;

    @Bean
    SecurityFilterChain login(HttpSecurity http, @Value("${assistant.keycloak-url}") String keycloakUrl) throws Exception {
        String realms = keycloakUrl.replaceAll("/+$", "") + "/realms/";
        Map<String, AuthenticationManager> accounts = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, AuthenticationManager> eldest) {
                return size() > MOST_ACCOUNTS_REMEMBERED;
            }
        });
        var anyAccount = new JwtIssuerAuthenticationManagerResolver((String issuer) ->
            isAccount(issuer, realms) ? accounts.computeIfAbsent(issuer, LoginConfig::tokenCheck) : null);
        return http
            .authorizeHttpRequests(auth -> auth
                // A streamed answer ends on an async dispatch; its request was checked when it started.
                .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                .requestMatchers("/lpms-assistant.js", "/actuator/health/**").permitAll()
                .anyRequest().hasAnyAuthority(Admin.ADMIN_ROLES.toArray(String[]::new)))
            .oauth2ResourceServer(tokens -> tokens.authenticationManagerResolver(anyAccount))
            .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Tokens only, no cookies, so there is no cross-site request forgery to guard against.
            .csrf(csrf -> csrf.disable())
            .build();
    }

    /** Only realms of our own Keycloak, whatever a token claims. Its administration realm ("master") is never an account. */
    private static boolean isAccount(String issuer, String realms) {
        String realm = issuer.startsWith(realms) ? issuer.substring(realms.length()) : "";
        return realm.matches("[A-Za-z0-9_-]{1,100}") && !realm.equalsIgnoreCase("master");
    }

    /** Checks signature, issuer and dates. The realm's keys are fetched on its first request. */
    private static AuthenticationManager tokenCheck(String issuer) {
        JwtAuthenticationProvider check = new JwtAuthenticationProvider(new SupplierJwtDecoder(() -> {
            NimbusJwtDecoder decoder = (NimbusJwtDecoder) JwtDecoders.fromIssuerLocation(issuer);
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<Instant>("exp", Objects::nonNull)));
            return decoder;
        }));
        JwtAuthenticationConverter withRoles = new JwtAuthenticationConverter();
        withRoles.setJwtGrantedAuthoritiesConverter(token ->
            Admin.roles(token).stream().map(role -> new SimpleGrantedAuthority(role)).collect(Collectors.toList()));
        check.setJwtAuthenticationConverter(withRoles);
        return check::authenticate;
    }
}
