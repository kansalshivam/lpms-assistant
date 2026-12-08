package org.egov.assistant.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import tools.jackson.databind.JsonNode;

/** When a form question is asked or must be answered, in words, from the form's own if/then rules. */
final class FormConditions {

    private FormConditions() {
    }

    /** if/then rules at the top of the schema or in allOf: "when X is A" → this field required or shown. */
    static void conditions(JsonNode schema, String key, Map<String, String> labels, List<String> requiredWhen,
            List<String> askedWhen) {
        List<JsonNode> rules = new ArrayList<>();
        if (schema.has("if")) {
            rules.add(schema);
        }
        schema.path("allOf").values().forEach(r -> {
            if (r.has("if")) {
                rules.add(r);
            }
        });
        for (JsonNode rule : rules) {
            String when = when(rule.path("if"), labels);
            if (when == null) {
                continue;
            }
            JsonNode then = rule.path("then");
            for (JsonNode r : then.path("required").values()) {
                if (key.equals(r.asString(""))) {
                    requiredWhen.add(when);
                }
            }
            if (then.path("properties").has(key)) {
                askedWhen.add(when);
            }
        }
        JsonNode dependent = schema.path("dependentRequired");
        for (Map.Entry<String, JsonNode> e : dependent.properties()) {
            for (JsonNode r : e.getValue().values()) {
                if (key.equals(r.asString(""))) {
                    requiredWhen.add(labels.getOrDefault(e.getKey(), e.getKey()) + " is answered");
                }
            }
        }
    }

    /**
     * A question the layout shows only on certain answers (seen live on Food and Learner's Licence: the rule is on the control, as
     * {@code rule: {effect: SHOW, condition: {scope, schema}}}, often with nothing in the schema).
     */
    static void shownByLayout(JsonNode layout, String key, Map<String, String> labels, List<String> askedWhen) {
        if (layout == null) {
            return;
        }
        if ("Control".equals(layout.path("type").asString("")) && ("#/properties/" + key).equals(layout.path("scope").asString(""))
                && "SHOW".equals(layout.path("rule").path("effect").asString(""))) {
            JsonNode condition = layout.path("rule").path("condition");
            String scope = condition.path("scope").asString("");
            String other = scope.substring(scope.lastIndexOf('/') + 1);
            String test = test(condition.path("schema"));
            if (test != null) {
                String when = labels.getOrDefault(other, other) + " " + test;
                if (!askedWhen.contains(when)) {
                    askedWhen.add(when);
                }
            }
        }
        layout.path("elements").values().forEach(child -> shownByLayout(child, key, labels, askedWhen));
    }

    private static String when(JsonNode condition, Map<String, String> labels) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : condition.path("properties").properties()) {
            String test = test(e.getValue());
            if (test != null) {
                parts.add(labels.getOrDefault(e.getKey(), e.getKey()) + " " + test);
            }
        }
        return parts.isEmpty() ? null : String.join(" and ", parts);
    }

    /** {@code const}, {@code enum}, and the same under {@code not} (for example applicationType not FRESH), in words. */
    private static String test(JsonNode c) {
        if (c.has("not")) {
            String inner = test(c.path("not"));
            return inner == null ? null : inner.replaceFirst("^is ", "is not ");
        }
        List<String> values = new ArrayList<>();
        if (c.has("const")) {
            values.add(shown(c.path("const")));
        }
        c.path("enum").values().forEach(v -> values.add(shown(v)));
        return values.isEmpty() ? null : "is " + String.join(" or ", values);
    }

    private static String shown(JsonNode v) {
        if (v.isBoolean()) {
            return v.asBoolean() ? "Yes" : "No";
        }
        String s = v.asString("");
        return s.isEmpty() ? s : s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
