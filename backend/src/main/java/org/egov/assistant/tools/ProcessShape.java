package org.egov.assistant.tools;

import java.util.Locale;

import tools.jackson.databind.JsonNode;

/**
 * Reads a process flow as LnP sends it: an action's name is in {@code code}, and its {@code nextState} is the id of a
 * step, not its code.
 */
public final class ProcessShape {

    private ProcessShape() {
    }

    public static String actionCode(JsonNode action) {
        return action.path("code").asString(action.path("action").asString(""));
    }

    /** The state an action leads to, or null when it isn't one of this process's states. */
    public static JsonNode nextState(JsonNode process, JsonNode action) {
        String next = action.path("nextState").asString("");
        if (process == null || next.isEmpty()) {
            return null;
        }
        for (JsonNode s : process.path("states").values()) {
            if (next.equals(s.path("id").asString("")) || next.equals(s.path("code").asString(""))) {
                return s;
            }
        }
        return null;
    }

    /** The code of the state an action leads to; what LnP gave when that state can't be found. */
    public static String nextCode(JsonNode process, JsonNode action) {
        JsonNode state = nextState(process, action);
        return state != null ? state.path("code").asString("") : action.path("nextState").asString("");
    }

    /** A step as LnP's other screens show it: PENDING_DOCUMENT_VERIFICATION is "Pending Document Verification". */
    public static String stepOnScreen(String stateCode) {
        if (stateCode == null || stateCode.isBlank()) {
            return stateCode;
        }
        StringBuilder out = new StringBuilder();
        for (String word : stateCode.toLowerCase(Locale.ROOT).split("_+")) {
            if (!word.isEmpty()) {
                out.append(out.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return out.toString();
    }

    /** A role as a job: TRADE_LICENCE_RL_field_inspector is "Field inspector", CITIZEN is "Applicant". */
    public static String roleWords(String role) {
        if ("CITIZEN".equalsIgnoreCase(role)) {
            return "Applicant";
        }
        int at = role.indexOf("_RL_");
        String job = (at >= 0 ? role.substring(at + 4) : role).replace('_', ' ').strip().toLowerCase(Locale.ROOT);
        return job.isEmpty() ? job : Character.toUpperCase(job.charAt(0)) + job.substring(1);
    }
}
