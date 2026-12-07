package org.egov.assistant.tools;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import org.egov.assistant.lnp.LnpClient;
import org.egov.assistant.lnp.LnpException;
import org.egov.assistant.lnp.LnpException.Kind;
import org.egov.assistant.login.Admin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads how one service is set up, with the admin's own login, from the same LnP calls the admin console uses.
 * A part that can't be read is left out.
 */
public class ServiceReader {

    private static final Logger log = LoggerFactory.getLogger(ServiceReader.class);
    private static final int STAFF_PAGE = 100;
    private static final int MAX_STAFF_READ = 2000;

    private final LnpClient lnp;

    public ServiceReader(LnpClient lnp) {
        this.lnp = lnp;
    }

    public ServiceParts read(Admin admin, String code) {
        Map<String, String> at = Map.of("code", code);
        JsonNode type = part("service", () -> lnp.get(admin, "/license/certificate-types/{code}", at, Map.of()));
        if (type == null) {
            // Not found or not theirs: nothing else is worth reading.
            throw new LnpException(Kind.NOT_FOUND, "There's no service " + code + " that you can see.");
        }
        JsonNode service = objectIn(type);
        // All parts are read at the same time, so a slow one doesn't add to the others.
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var categories = pool.submit(() -> part("categories",
                () -> categoryPaths(lnp.get(admin, "/license/certificate-types/{code}/categories", at, Map.of()))));
            var flow = pool.submit(() -> part("process flow", () -> processDefinition(
                lnp.get(admin, "/workflow/v3/process/definition/{code}", at, Map.of()))));
            // How fees are collected. The fee parts themselves are in the calculator's rules.
            var collection = pool.submit(() -> part("collection", () -> lnp.get(admin, "/billing/v3/business-services/{code}", at, Map.of())));
            var rules = pool.submit(() -> part("fee rules", () -> arrayIn(lnp.get(admin, "/calculator/calculation/v3/{code}/rules", at,
                Map.of("status", "ALL", "limit", 100, "offset", 0)), "rules")));
            var form = pool.submit(() -> part("form", () -> lnp.get(admin, "/schema/{code}/FORM/config", at, Map.of("channel", "web"))));
            var checklists = pool.submit(() -> part("checklists", () -> checklistsIn(
                lnp.get(admin, "/schema/{code}/schema", at, Map.of("size", 100)))));
            var credential = pool.submit(() -> extra("credential", () -> lnp.get(admin, "/credential/{code}", at, Map.of())));
            var design = pool.submit(() -> design(admin, at));
            var deployments = pool.submit(() -> extra("deployment history",
                () -> lnp.get(admin, "/license/certificate-types/{code}/deployment-history", at, Map.of())));
            var staff = pool.submit(() -> staffPerJob(admin, code));
            JsonNode billing = done(collection);
            JsonNode heads = billing == null ? null : arrayIn(billing, "taxHeads");
            JsonNode formConfig = done(form);
            return new ServiceParts(code, service, done(categories), done(flow), heads, done(rules), schemaOf(formConfig), uiOf(formConfig),
                done(checklists), done(staff), billing, done(credential), done(design), done(deployments));
        }
    }

    /** A part's answer. A failure a part won't absorb (login ended, LnP down) stops the whole read. */
    private static <T> T done(Future<T> part) {
        try {
            return part.get();
        }
        catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException failure) {
                throw failure;
            }
            throw new IllegalStateException(e.getCause());
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LnpException(Kind.UNAVAILABLE, "The read was stopped.");
        }
    }

    /**
     * The certificate template, as the console reads it for the whole service: the template's own entity needn't match the service's
     * type (live: not on Fire NOC). "None set up" is an empty answer; "couldn't read" is null.
     */
    private JsonNode design(Admin admin, Map<String, String> at) {
        try {
            return lnp.get(admin, "/pdf-v3/{code}/template", at, Map.of());
        }
        catch (LnpException e) {
            if (e.kind() == Kind.NOT_CONNECTED) {
                throw e;
            }
            return e.kind() == Kind.NOT_FOUND ? JsonMapper.builder().build().createObjectNode() : null;
        }
    }

    /** A detail on top of the main setup: if its service is down, that part is listed as not read and the rest still answers. */
    private static JsonNode extra(String what, Supplier<JsonNode> read) {
        try {
            return read.get();
        }
        catch (LnpException e) {
            if (e.kind() == Kind.NOT_CONNECTED) {
                throw e;
            }
            log.info("Setup could not read the {}: {}", what, e.getMessage());
            return null;
        }
    }

    /**
     * How many staff hold each of this service's jobs. Asks only for roles, not the person's details, and keeps only counts: no name or
     * id leaves this method. Null when it can't be read in full, because a partial count would mislead.
     */
    Map<String, Integer> staffPerJob(Admin admin, String code) {
        String prefix = code + "_RL_";
        Map<String, Integer> counts = new TreeMap<>();
        try {
            for (int offset = 0; offset < MAX_STAFF_READ; offset += STAFF_PAGE) {
                JsonNode page = lnp.get(admin, "/employee/v3/employees", Map.of(), Map.of("limit", STAFF_PAGE, "offset", offset, "include", "roles"));
                for (JsonNode person : page.path("employees").values()) {
                    for (JsonNode role : person.path("roles").values()) {
                        String name = role.asString("");
                        if (name.startsWith(prefix)) {
                            counts.merge(ProcessShape.roleWords(name), 1, Integer::sum);
                        }
                    }
                }
                int seen = offset + page.path("employees").size();
                // Live answers say hasMore. Without it, the total decides; with neither, a full page might not be all of them.
                boolean more = page.has("hasMore") ? page.path("hasMore").asBoolean() : page.has("totalCount")
                    ? seen < page.path("totalCount").asInt() : page.path("employees").size() == STAFF_PAGE;
                if (!more) {
                    return counts;
                }
                if (page.path("employees").isEmpty()) {
                    return null;
                }
            }
            return null;
        }
        catch (LnpException e) {
            if (e.kind() == Kind.NOT_CONNECTED) {
                throw e;
            }
            log.info("Setup could not read how many staff hold each job: {}", e.kind());
            return null;
        }
    }

    private static JsonNode part(String what, Supplier<JsonNode> read) {
        try {
            return read.get();
        }
        catch (LnpException e) {
            if (e.kind() == Kind.NOT_CONNECTED || e.kind() == Kind.UNAVAILABLE) {
                throw e;
            }
            log.info("Could not read the {}: {}", what, e.getMessage());
            return null;
        }
    }

    /**
     * Every schema of a service but its form: its checklists. They have no fixed name (for example FIELD_INSPECTION,
     * FIRE_INSPECTION, RENEWAL_INSPECTION); the registry's module list is how the product itself finds them. Each row has
     * entityCode, tag (the step or step.action it belongs to) and schema.
     */
    static JsonNode checklistsIn(JsonNode body) {
        ArrayNode out = JsonMapper.builder().build().createArrayNode();
        body.path("schemas").values().forEach(row -> {
            if (!"FORM".equalsIgnoreCase(row.path("entityCode").asString(""))) {
                out.add(row);
            }
        });
        return out;
    }

    /** The certificate type, whether served alone or in a {@code certificateTypes} list. */
    private static JsonNode objectIn(JsonNode body) {
        JsonNode list = body.path("certificateTypes");
        return list.isArray() && !list.isEmpty() ? list.get(0) : body;
    }

    private static JsonNode processDefinition(JsonNode body) {
        if (body.path("states").isArray()) {
            return body;
        }
        if (body.path("processDefinition").path("states").isArray()) {
            return body.path("processDefinition");
        }
        JsonNode list = body.path("processDefinitions");
        return list.isArray() && !list.isEmpty() ? list.get(0) : null;
    }

    private static JsonNode arrayIn(JsonNode body, String field) {
        if (body.isArray()) {
            return body;
        }
        if (body.path(field).isArray()) {
            return body.path(field);
        }
        JsonNode nested = body.path("businessService").path(field);
        return nested.isArray() ? nested : null;
    }

    /** Category nodes as {@code path}/{@code name}; built from code and parent code when LnP gives those instead. */
    static JsonNode categoryPaths(JsonNode body) {
        JsonNode list = arrayIn(body, "categories");
        if (list == null) {
            return null;
        }
        ArrayNode out = JsonMapper.builder().build().createArrayNode();
        Map<String, JsonNode> byCode = new HashMap<>();
        list.values().forEach(n -> byCode.put(n.path("code").asString(""), n));
        for (JsonNode n : list.values()) {
            String path = n.path("path").asString(null);
            if (path == null) {
                if (!n.has("code")) {
                    return null;
                }
                path = pathOf(n, byCode, 0);
            }
            ObjectNode node = out.addObject();
            node.put("path", path);
            // Live: the name is in metadata.name.
            node.put("name", n.path("metadata").path("name").asString(n.path("name").asString("")));
        }
        return out;
    }

    private static String pathOf(JsonNode n, Map<String, JsonNode> byCode, int depth) {
        String code = n.path("code").asString("");
        String parent = n.path("parentCode").asString(n.path("parent").asString(""));
        if (parent.isEmpty() || depth > 20 || !byCode.containsKey(parent)) {
            return parent.isEmpty() ? code : parent + "." + code;
        }
        return pathOf(byCode.get(parent), byCode, depth + 1) + "." + code;
    }

    /** The registry's config answer (as {@code ServiceForm} reads it): the first config of the list. */
    private static JsonNode configOf(JsonNode body) {
        if (body == null) {
            return null;
        }
        JsonNode config = body.isArray() ? body.path(0) : body;
        return config.isObject() ? config : null;
    }

    private static JsonNode schemaOf(JsonNode body) {
        JsonNode config = configOf(body);
        JsonNode schema = config == null ? null : config.path("schema");
        return schema != null && schema.isObject() ? schema : null;
    }

    private static JsonNode uiOf(JsonNode body) {
        JsonNode config = configOf(body);
        if (config == null) {
            return null;
        }
        // As ServiceForm reads it live: uiConfigs[0].config, with the layout under uiConfig when wrapped.
        JsonNode ui = config.path("uiConfigs").path(0).path("config");
        ui = ui.has("uiConfig") ? ui.path("uiConfig") : ui;
        return ui.isObject() ? ui : null;
    }
}
