package org.egov.assistant.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import tools.jackson.databind.JsonNode;

/**
 * How one service is set up, in plain words for Claude. It says what is set up, never whether it is right.
 * A part that could not be read is listed as not looked at.
 */
public final class ServiceSummary {

    public record Step(String step, String kind, List<Action> actions, boolean hasChecklist) {}

    public record Action(String action, String leadsTo, List<String> whoCan) {}

    /** {@code requiredWhen}/{@code askedWhen}: the form's conditions in words. {@code parts}: what a repeating group asks for each entry. */
    public record Question(String question, String type, boolean required, List<String> requiredWhen, List<String> askedWhen,
            List<String> parts) {}

    public record Fee(String part, String howWorkedOut) {}

    /** How fees are collected: at the counter, online or both, by which modes, and how long a bill stays payable. */
    public record Collection(String where, List<String> paymentModes, Integer billExpiryDays, String currency, Boolean partPaymentAllowed) {}

    /** {@code askedAt}: "new applications", "renewals" or "both". */
    public record Document(String name, boolean mandatory, String askedAt) {}

    /** The service's renewal settings; {@code numberKept} is true when a renewed licence keeps its number. */
    public record Renewal(boolean switchedOn, Integer opensDaysBeforeExpiry, Integer graceDaysAfterExpiry,
            String newTermStartsFrom, Boolean numberKept) {}

    /** How a licence is numbered and issued. {@code credentialFields} are labels only; {@code lastLive} is when it last went live. */
    public record Issuing(String validity, String areas, String applicationNumberPattern, Boolean licenceNumberSameAsApplication,
            String identityCheckAtSubmission, Boolean certificateDesignSetUp, List<String> credentialFields, Integer credentialExpiryDays,
            String lastLive, Integer timesWentLive) {}

    /** Null lists mean that part could not be read. */
    public record Explanation(String service, String name, String description, String whoCanApply, Boolean goesLive,
            Renewal renewal, List<String> eligibility, List<Document> documents, Map<String, Object> categories, List<Step> steps,
            List<Question> formQuestions, List<String> checklistQuestions, List<Fee> fees, Collection collection, Issuing issuing,
            Map<String, Integer> staffPerJob, List<String> basedOn, List<String> notLookedAt) {}

    private ServiceSummary() {
    }

    public static Explanation explain(ServiceParts s) {
        List<String> read = new ArrayList<>();
        List<String> notRead = new ArrayList<>();
        JsonNode type = s.certificateType();

        boolean hasType = present(type);
        note(hasType, "the service's details and eligibility text", read, notRead);
        List<Step> steps = steps(s.processDefinition());
        note(steps != null, "the steps and who acts at each", read, notRead);
        List<Question> form = questions(s.formSchema(), s.formUiSchema());
        note(form != null, "the form's questions", read, notRead);
        List<String> checklist = checklist(s.checklistSchema(), s.processDefinition());
        note(checklist != null, "the inspection checklist", read, notRead);
        List<Fee> fees = fees(s.code(), s.taxHeads(), s.calculationRules(), s.categoryTree());
        note(fees != null, "the fee parts and rules", read, notRead);
        Collection collection = collection(s.collection());
        note(collection != null, "how fees are collected", read, notRead);
        Map<String, Object> categories = categories(type, s.categoryTree());
        note(categories != null, "the categories", read, notRead);

        Renewal renewal = hasType ? renewal(type) : null;
        if (renewal != null && renewal.switchedOn()) {
            notRead.add("the renewal's own steps, checklist and fees, which are set up separately from these");
        }
        note(present(s.credential()), "the digital credential's fields", read, notRead);
        note(present(s.deployments()), "when the service went live", read, notRead);
        notRead.add("the built-in applicant, address and owner sections, which every form has on top of these questions");
        if (s.staffPerRole() == null) {
            notRead.add("how many staff hold each job (could not be read)");
        }
        else {
            read.add("how many staff hold each job");
        }
        notRead.add("which staff hold each role: only counts are read, never names");
        notRead.add("the printed certificate's layout and wording" + (present(s.certificateDesign()) ? "; only whether a design exists" : ""));
        if (s.certificateDesign() == null) {
            notRead.add("whether a certificate design exists (could not be read)");
        }
        notRead.add("translations into the account's other languages");
        notRead.add("how the service behaves with real applications");

        List<String> eligibility = null;
        List<Document> documents = null;
        if (hasType) {
            eligibility = new ArrayList<>();
            for (JsonNode e : type.path("eligibilityCriteria").values()) {
                eligibility.add(e.asString(""));
            }
            documents = new ArrayList<>();
            for (JsonNode d : type.path("requiredDocuments").values()) {
                documents.add(new Document(d.path("documentName").asString(words(d.path("documentType").asString(""))),
                    d.path("mandatory").asBoolean(false), askedAt(d.path("appliesTo").asString("BOTH"))));
            }
        }
        return new Explanation(s.code(), hasType ? type.path("name").asString(s.code()) : s.code(),
            hasType ? type.path("description").asString(null) : null,
            hasType ? whoCanApply(type.path("allowedIssueType").asString(null)) : null,
            hasType && type.has("isActive") ? type.path("isActive").asBoolean() : null,
            renewal, eligibility, documents, categories, steps, form, checklist, fees, collection, issuing(s), staffWithEmptyJobs(s),
            List.copyOf(read), List.copyOf(notRead));
    }

    /**
     * The staff count per job, with 0 for a job in the process flow that nobody holds. Without the 0 the job is simply
     * missing, and "how many inspectors?" can't be answered. Null stays null: the counts couldn't be read.
     */
    static Map<String, Integer> staffWithEmptyJobs(ServiceParts s) {
        if (s.staffPerRole() == null) {
            return null;
        }
        Map<String, Integer> all = new TreeMap<>(s.staffPerRole());
        JsonNode process = s.processDefinition();
        if (present(process)) {
            String prefix = s.code() + "_RL_";
            for (JsonNode state : process.path("states").values()) {
                for (JsonNode action : state.path("actions").values()) {
                    for (JsonNode role : action.path("roles").values()) {
                        if (role.asString("").startsWith(prefix)) {
                            all.putIfAbsent(ProcessShape.roleWords(role.asString("")), 0);
                        }
                    }
                }
            }
        }
        return all;
    }

    private static Issuing issuing(ServiceParts s) {
        JsonNode type = s.certificateType();
        if (!present(type)) {
            return null;
        }
        String validity = switch (type.path("validityMode").asString("")) {
            case "FIXED" -> type.path("validityPeriodDays").isNumber() ? "fixed: " + type.path("validityPeriodDays").asInt() + " days" : "fixed";
            case "APPLICANT_DECLARED" -> "chosen by the applicant"
                + (type.path("maxValidityPeriodDays").isNumber() ? ", up to " + type.path("maxValidityPeriodDays").asInt() + " days" : "");
            default -> null;
        };
        JsonNode boundary = type.path("boundaryConfig");
        String areas = !boundary.isObject() ? null : boundary.path("enabled").asBoolean(false)
            ? "by " + words(boundary.path("lowestBoundaryType").asString("area")).toLowerCase(Locale.ROOT) : "not used";
        JsonNode ids = type.path("idFormatConfig");
        List<String> fields = null;
        Integer expiry = null;
        if (present(s.credential()) && s.credential().path("fields").isArray()) {
            fields = new ArrayList<>();
            for (JsonNode f : s.credential().path("fields").values()) {
                fields.add(f.path("label").asString(""));
            }
            expiry = s.credential().path("default_expiry_days").isNumber() ? s.credential().path("default_expiry_days").asInt() : null;
        }
        String lastLive = null;
        Integer times = null;
        if (present(s.deployments()) && s.deployments().isArray()) {
            times = s.deployments().size();
            for (JsonNode d : s.deployments().values()) {
                String at = d.path("deployedTime").asString("");
                if (!at.isEmpty() && (lastLive == null || at.compareTo(lastLive) > 0)) {
                    lastLive = at;
                }
            }
        }
        return new Issuing(validity, areas, ids.path("applicationIdTemplate").asString(null),
            ids.path("sameCertificateNoAsApplicationNo").isBoolean() ? ids.path("sameCertificateNoAsApplicationNo").asBoolean() : null,
            "OTP".equals(type.path("submissionVerificationMode").asString("")) ? "a one-time code"
                : type.has("submissionVerificationMode") ? "none" : null,
            s.certificateDesign() == null ? null : Boolean.valueOf(!s.certificateDesign().isEmpty()), fields, expiry, lastLive, times);
    }

    private static String whoCanApply(String code) {
        if (code == null) {
            return null;
        }
        return switch (code) {
            case "INDIVIDUAL" -> "individuals";
            case "INSTITUTION" -> "organisations";
            case "BOTH" -> "individuals and organisations";
            default -> words(code);
        };
    }

    private static Renewal renewal(JsonNode type) {
        JsonNode c = type.path("renewalConfig");
        if (!c.isObject()) {
            return null;
        }
        return new Renewal(c.path("enabled").asBoolean(false),
            c.path("preExpiryWindowDays").isNumber() ? c.path("preExpiryWindowDays").asInt() : null,
            c.path("graceWindowDays").isNumber() ? c.path("graceWindowDays").asInt() : null,
            c.path("termStartsFrom").isString() ? words(c.path("termStartsFrom").asString()) : null,
            c.path("idContinuityMode").isString() ? "SAME".equals(c.path("idContinuityMode").asString()) : null);
    }

    private static String askedAt(String appliesTo) {
        return switch (appliesTo) {
            case "ISSUANCE" -> "new applications";
            case "RENEWAL" -> "renewals";
            default -> "both";
        };
    }

    private static List<Step> steps(JsonNode process) {
        if (!present(process) || !process.path("states").isArray()) {
            return null;
        }
        Map<String, String> names = new LinkedHashMap<>();
        for (JsonNode s : process.path("states").values()) {
            names.put(s.path("code").asString(""), s.path("name").asString(words(s.path("code").asString(""))));
        }
        List<Step> steps = new ArrayList<>();
        for (JsonNode s : process.path("states").values()) {
            List<Action> actions = new ArrayList<>();
            for (JsonNode a : s.path("actions").values()) {
                List<String> who = new ArrayList<>();
                a.path("roles").values().forEach(r -> who.add(ProcessShape.roleWords(r.asString(""))));
                String next = ProcessShape.nextCode(process, a);
                actions.add(new Action(a.path("label").asString(words(ProcessShape.actionCode(a))),
                    names.getOrDefault(next, ProcessShape.nextState(process, a) == null ? "a step that isn't set up" : next), who));
            }
            String kind = switch (s.path("type").asString("")) {
                case "INITIAL" -> "start";
                case "TERMINAL_SUCCESS" -> "end: issued";
                case "TERMINAL_FAILURE" -> "end: not issued";
                default -> "step";
            };
            steps.add(new Step(names.get(s.path("code").asString("")), kind, actions,
                asksForChecklist(s)));
        }
        return steps;
    }

    private static List<Question> questions(JsonNode schema, JsonNode ui) {
        if (!present(schema)) {
            return null;
        }
        Map<String, String> labels = new LinkedHashMap<>();
        if (present(ui)) {
            collectLabels(ui, labels);
        }
        Set<String> required = new LinkedHashSet<>();
        schema.path("required").values().forEach(r -> required.add(r.asString("")));
        List<Question> out = new ArrayList<>();
        for (Map.Entry<String, JsonNode> p : schema.path("properties").properties()) {
            String key = p.getKey();
            String label = labels.getOrDefault(key, p.getValue().path("title").asString(words(key)));
            List<String> requiredWhen = new ArrayList<>();
            List<String> askedWhen = new ArrayList<>();
            FormConditions.conditions(schema, key, labels, requiredWhen, askedWhen);
            FormConditions.shownByLayout(ui, key, labels, askedWhen);
            List<String> parts = new ArrayList<>();
            p.getValue().path("items").path("properties").properties().forEach(e -> parts.add(words(e.getKey())));
            out.add(new Question(label, kind(p.getValue()), required.contains(key), requiredWhen, askedWhen, parts));
        }
        return out;
    }

    /** What kind of answer, in words. An object here is the category picker (cascading_dropdown with {@code selected}). */
    private static String kind(JsonNode field) {
        String type = field.path("type").asString("");
        if (field.has("enum")) {
            return "choice";
        }
        return switch (type) {
            case "array" -> field.path("items").has("enum") ? "several choices" : "a repeating group";
            case "object" -> "category";
            case "boolean" -> "yes or no";
            case "number", "integer" -> "number";
            case "string" -> "date".equals(field.path("format").asString("")) ? "date" : "text";
            default -> "text";
        };
    }

    /**
     * Where a checklist is asked, by the names people see. The tag is STATE.ACTION in codes, and a service can name a step differently
     * from its code: on a Learner's Licence, PENDING_INSPECTION is "Theory Test".
     */
    private static String whereAsked(String tag, JsonNode process) {
        int dot = tag.indexOf('.');
        String stateCode = dot < 0 ? tag : tag.substring(0, dot);
        String actionCode = dot < 0 ? null : tag.substring(dot + 1);
        if (present(process)) {
            for (JsonNode state : process.path("states").values()) {
                if (stateCode.equals(state.path("code").asString(""))) {
                    String name = state.path("name").asString(words(stateCode));
                    for (JsonNode action : state.path("actions").values()) {
                        if (actionCode != null && actionCode.equals(ProcessShape.actionCode(action))) {
                            return name + ", on " + action.path("label").asString(words(actionCode));
                        }
                    }
                    return name;
                }
            }
        }
        return words(stateCode) + (actionCode == null ? "" : ", on " + words(actionCode).toLowerCase(Locale.ROOT));
    }

    private static List<String> checklist(JsonNode schema, JsonNode process) {
        if (!present(schema)) {
            return null;
        }
        List<String> out = new ArrayList<>();
        if (schema.isArray()) {
            for (JsonNode row : schema.values()) {
                String at = row.path("tag").isString() ? " (at " + whereAsked(row.path("tag").asString(), process) + ")" : "";
                String name = words(row.path("entityCode").asString("")) + at + ": ";
                for (Map.Entry<String, JsonNode> p : row.path("schema").path("properties").properties()) {
                    out.add(name + p.getValue().path("title").asString(words(p.getKey())));
                }
            }
            return out;
        }
        for (Map.Entry<String, JsonNode> p : schema.path("properties").properties()) {
            out.add(p.getValue().path("title").asString(words(p.getKey())));
        }
        return out;
    }

    /**
     * Whether a workflow state asks for a checklist. The product marks it on the state or on an action, as {@code true} or
     * as {@code {"enable":true,"code":...}}.
     */
    public static boolean asksForChecklist(JsonNode state) {
        if (state == null) {
            return false;
        }
        if (marked(state.path("additionalDetails").path("checklist"))) {
            return true;
        }
        for (JsonNode action : state.path("actions").values()) {
            if (marksChecklist(action)) {
                return true;
            }
        }
        return false;
    }

    /** LnP keeps it on the action's additionalDetails or additionalAttributes. */
    public static boolean marksChecklist(JsonNode action) {
        return action != null && (marked(action.path("additionalDetails").path("checklist"))
            || marked(action.path("additionalAttributes").path("checklist")));
    }

    /** {@code true}, or an object whose {@code enable} is exactly true; the app treats anything else as no checklist. */
    private static boolean marked(JsonNode checklist) {
        return checklist.isObject() ? checklist.path("enable").asBoolean(false) : checklist.asBoolean(false);
    }

    private static List<Fee> fees(String code, JsonNode heads, JsonNode rules, JsonNode categories) {
        if (!present(heads) && !present(rules)) {
            return null;
        }
        Map<String, String> categoryNames = new LinkedHashMap<>();
        if (present(categories)) {
            categories.values().forEach(c -> categoryNames.put(c.path("path").asString(""), c.path("name").asString("")));
        }
        Map<String, String> names = new LinkedHashMap<>();
        if (present(heads)) {
            heads.values().forEach(h -> names.put(h.path("code").asString(""), h.path("name").asString(words(h.path("code").asString("")))));
        }
        List<Fee> out = new ArrayList<>();
        if (present(rules)) {
            for (JsonNode r : rules.values()) {
                String component = r.path("component").asString("");
                String how = howWorkedOut(code, r, categoryNames);
                if (!r.path("isActive").asBoolean(true)) {
                    how += " (not active)";
                }
                out.add(new Fee(names.getOrDefault(component, part(code, component)), how));
            }
        }
        return out;
    }

    /** A fee rule in words: flat, percentage of another part, formula, or slabs, with any condition. */
    private static String howWorkedOut(String code, JsonNode r, Map<String, String> categoryNames) {
        String type = r.path("calculationType").asString("");
        JsonNode value = r.path("value");
        String how = switch (type) {
            case "FLAT" -> value.isNumber() ? "fixed amount " + plain(value) : "fixed amount";
            case "PERCENTAGE" -> {
                String of = part(code, r.path("appliesOn").path("componentRef").asString(""));
                yield (value.isNumber() ? plain(value) + "%" : "a percentage") + (of.isEmpty() ? "" : " of " + of);
            }
            case "FORMULA" -> {
                List<String> from = new ArrayList<>();
                r.path("dependsOn").values().forEach(d -> from.add(part(code, d.asString(""))));
                String rate = percentIn(r.path("formulaLogic"));
                yield from.isEmpty() ? "by a formula" : rate != null ? rate + " of " + String.join(", ", from)
                    : "by a formula from " + String.join(", ", from);
            }
            case "" -> value.isNumber() ? plain(value) : "not stated";
            default -> words(type).toLowerCase(Locale.ROOT) + (value.isNumber() ? " " + plain(value) : "");
        };
        List<String> when = new ArrayList<>();
        for (Map.Entry<String, JsonNode> c : r.path("conditions").properties()) {
            JsonNode equals = c.getValue().path("equals");
            when.add(words(c.getKey()).toLowerCase(Locale.ROOT) + (equals.isMissingNode() || equals.isNull() ? "" : " is " + value(equals, categoryNames)));
        }
        return when.isEmpty() ? how : how + ", when " + String.join(" and ", when);
    }

    /** LnP sends amounts as 400.0 and 25.0: shown as people write them, 400 and 25, keeping any real decimals. */
    private static String plain(JsonNode number) {
        return number.decimalValue().stripTrailingZeros().toPlainString();
    }

    /** A rule's condition value as people see it: a category by its name, yes or no, and a code in words. */
    private static String value(JsonNode v, Map<String, String> categoryNames) {
        if (v.isBoolean()) {
            return v.asBoolean() ? "yes" : "no";
        }
        String text = v.asString("");
        String category = categoryNames.get(text);
        if (category != null && !category.isBlank()) {
            return category;
        }
        return text.equals(text.toUpperCase(Locale.ROOT)) ? words(text).toLowerCase(Locale.ROOT) : text;
    }

    /** A plain percentage formula, {"*":[anything, 0.18]} (GST), as "18%"; null for anything else. */
    private static String percentIn(JsonNode logic) {
        JsonNode factors = logic.path("*");
        if (!factors.isArray() || factors.size() != 2 || !factors.path(1).isNumber()) {
            return null;
        }
        double rate = factors.path(1).asDouble();
        if (rate <= 0 || rate > 1) {
            return null;
        }
        return java.math.BigDecimal.valueOf(rate).movePointRight(2).stripTrailingZeros().toPlainString() + "%";
    }

    /** A fee part by its own name: TRADE_LICENCE_AREA_FEE is "Area fee". */
    private static String part(String code, String component) {
        String prefix = code + "_";
        return words(component.startsWith(prefix) ? component.substring(prefix.length()) : component);
    }

    private static Collection collection(JsonNode c) {
        if (!present(c) || !c.path("collectionMode").isString()) {
            return null;
        }
        String where = switch (c.path("collectionMode").asString()) {
            case "BOTH" -> "at the counter and online";
            case "ONLINE" -> "online";
            case "OFFLINE" -> "at the counter";
            default -> words(c.path("collectionMode").asString());
        };
        List<String> modes = new ArrayList<>();
        c.path("allowedPaymentModes").values().forEach(m -> modes.add("DD".equals(m.asString("")) ? "Demand draft" : words(m.asString(""))));
        return new Collection(where, modes, c.path("billExpiryDays").isNumber() ? c.path("billExpiryDays").asInt() : null,
            c.path("currency").asString(null), c.path("partialPaymentAllowed").isBoolean() ? c.path("partialPaymentAllowed").asBoolean() : null);
    }

    private static Map<String, Object> categories(JsonNode type, JsonNode tree) {
        if (!present(type) || !type.has("categoryConfig")) {
            return null;
        }
        JsonNode config = type.path("categoryConfig");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("switchedOn", config.path("enabled").asBoolean(false));
        out.put("levels", config.path("noOfLevels").asInt(0));
        List<String> levelNames = new ArrayList<>();
        config.path("levelNames").values().forEach(n -> levelNames.add(n.asString("")));
        out.put("levelNames", levelNames);
        if (present(tree)) {
            List<String> names = new ArrayList<>();
            tree.values().forEach(n -> names.add(n.path("name").asString(n.path("path").asString(""))));
            out.put("categories", names);
        }
        return out;
    }

    private static void collectLabels(JsonNode ui, Map<String, String> labels) {
        if ("Control".equals(ui.path("type").asString("")) && ui.path("label").isString()) {
            String scope = ui.path("scope").asString("");
            labels.put(scope.substring(scope.lastIndexOf('/') + 1), ui.path("label").asString());
        }
        ui.path("elements").values().forEach(child -> collectLabels(child, labels));
    }

    private static void note(boolean ok, String what, List<String> read, List<String> notRead) {
        (ok ? read : notRead).add(ok ? what : what + " (could not be read)");
    }

    private static boolean present(JsonNode node) {
        return node != null && !node.isNull() && !node.isMissingNode();
    }

    private static String words(String code) {
        if (code == null || code.isBlank()) {
            return "";
        }
        String spaced = code.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ').strip().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
