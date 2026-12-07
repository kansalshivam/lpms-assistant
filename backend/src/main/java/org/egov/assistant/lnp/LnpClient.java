package org.egov.assistant.lnp;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.egov.assistant.lnp.LnpException.Kind;
import org.egov.assistant.login.Admin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import tools.jackson.databind.JsonNode;

/**
 * The only class that calls LnP. It only reads, always with the admin's own token, so LnP decides what they may see.
 */
@Component
public class LnpClient {

    private static final Logger log = LoggerFactory.getLogger(LnpClient.class);

    private final RestClient http;

    public LnpClient(@Value("${assistant.lnp-url}") String lnpUrl) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        requests.setReadTimeout(Duration.ofSeconds(30));
        this.http = RestClient.builder().requestFactory(requests).baseUrl(lnpUrl).build();
    }

    /** GET {@code path}; {@code {name}} parts are filled from {@code pathValues}. */
    public JsonNode get(Admin admin, String path, Map<String, ?> pathValues, Map<String, ?> query) {
        return send(admin, path, http.get().uri(uri -> build(uri, path, pathValues, query)));
    }

    /**
     * The menu pages and buttons this admin has, so an answer never points to a page they can't open. It is a POST because
     * LnP takes the question as a body; it only reads.
     */
    public JsonNode readMenu(Admin admin) {
        String path = "/ui-access-control/v3/ui/resolve";
        return send(admin, path, http.post().uri(path).contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("app", "ADMIN", "channel", "WEB")));
    }

    private JsonNode send(Admin admin, String path, RestClient.RequestHeadersSpec<?> request) {
        try {
            return request
                .header("Authorization", "Bearer " + admin.token())
                .header("X-Tenant-ID", admin.account())
                .header("X-User-ID", admin.id())
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, response) -> {
                    throw failure(response.getStatusCode().value(), path);
                })
                .body(JsonNode.class);
        }
        catch (ResourceAccessException e) {
            log.warn("LnP not reachable for {}: {}", path, e.getMessage());
            throw new LnpException(Kind.UNAVAILABLE, "The console's data isn't reachable right now.");
        }
    }

    /** Values go in as URI variables, so they are always encoded. */
    private static URI build(UriBuilder uri, String path, Map<String, ?> pathValues, Map<String, ?> query) {
        Map<String, Object> values = new HashMap<>(pathValues);
        uri.path(path);
        query.forEach((name, value) -> {
            values.put("q_" + name, value);
            uri.queryParam(name, "{q_" + name + "}");
        });
        return uri.build(values);
    }

    private static LnpException failure(int status, String path) {
        log.info("LnP answered {} for {}", status, path);
        return switch (status) {
            case 401 -> new LnpException(Kind.NOT_CONNECTED, "The admin's login has ended. They need to log in again.");
            case 403 -> new LnpException(Kind.NOT_ALLOWED, "This login isn't allowed to see that.");
            case 400, 404 -> new LnpException(Kind.NOT_FOUND, "That wasn't found.");
            default -> new LnpException(Kind.UNAVAILABLE, "The console's data couldn't be read just now (error " + status + ").");
        };
    }
}
