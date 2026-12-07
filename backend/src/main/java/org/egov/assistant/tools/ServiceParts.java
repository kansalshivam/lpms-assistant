package org.egov.assistant.tools;

import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * Everything read about one service, each part as LnP sends it. LnP keeps these in separate services, so any part can be
 * missing ({@code null}); a missing part is reported as not looked at.
 *
 * @param staffPerRole      how many staff hold each job; never who
 * @param collection        how fees are collected: online or at the counter, payment modes, bill expiry
 * @param certificateDesign only whether one exists is used
 */
public record ServiceParts(
    String code,
    JsonNode certificateType,
    JsonNode categoryTree,
    JsonNode processDefinition,
    JsonNode taxHeads,
    JsonNode calculationRules,
    JsonNode formSchema,
    JsonNode formUiSchema,
    JsonNode checklistSchema,
    Map<String, Integer> staffPerRole,
    JsonNode collection,
    JsonNode credential,
    JsonNode certificateDesign,
    JsonNode deployments) {}
