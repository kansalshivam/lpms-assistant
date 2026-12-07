package org.egov.assistant.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.egov.assistant.lnp.LnpClient;
import org.egov.assistant.login.Admin;

import tools.jackson.databind.JsonNode;

/** The account's licences and permits, with the basics of each. */
public class ServiceList {

    private static final int PAGE_SIZE = 50;

    public record Document(String name, boolean mandatory) {}

    /** {@code whoCanApply} is INDIVIDUAL, INSTITUTION (organisations only) or BOTH. */
    public record Service(String code, String name, String description, boolean active, List<String> eligibility,
            String whoCanApply, List<Document> documentsNeeded, Integer validityDays, boolean applicantChoosesDates, boolean renewable,
            Integer renewalOpensDaysBeforeExpiry, Integer renewalGraceDays, boolean otpOnSubmit) {}

    public record Services(String account, List<Service> services) {}

    private final LnpClient lnp;

    public ServiceList(LnpClient lnp) {
        this.lnp = lnp;
    }

    public Services read(Admin admin) {
        List<Service> services = new ArrayList<>();
        int total;
        int page = 0;
        JsonNode body;
        do {
            body = lnp.get(admin, "/license/certificate-types", Map.of(), Map.of("citizen", true, "page", page++, "size", PAGE_SIZE));
            body.path("certificateTypes").forEach(type -> services.add(service(type)));
            total = body.path("totalCount").asInt(services.size());
        }
        while (!body.path("certificateTypes").isEmpty() && services.size() < total);
        return new Services(admin.account(), services);
    }

    private static Service service(JsonNode type) {
        List<String> eligibility = new ArrayList<>();
        type.path("eligibilityCriteria").forEach(e -> eligibility.add(e.asString("")));
        List<Document> documents = new ArrayList<>();
        type.path("requiredDocuments").forEach(d -> {
            if (!"RENEWAL".equals(d.path("appliesTo").asString(""))) {
                documents.add(new Document(d.path("documentName").asString(d.path("documentType").asString("")),
                    d.path("mandatory").asBoolean(false)));
            }
        });
        JsonNode renewal = type.path("renewalConfig");
        return new Service(type.path("code").asString(null), type.path("name").asString(null), type.path("description").asString(null),
            type.path("isActive").asBoolean(false), eligibility, type.path("allowedIssueType").asString("INDIVIDUAL"), documents,
            number(type, "validityPeriodDays"), "APPLICANT_DECLARED".equals(type.path("validityMode").asString("")),
            renewal.isObject() ? renewal.path("enabled").asBoolean(false) : type.path("isRenewable").asBoolean(false),
            number(renewal, "preExpiryWindowDays"), number(renewal, "graceWindowDays"),
            "OTP".equals(type.path("submissionVerificationMode").asString("")));
    }

    private static Integer number(JsonNode node, String field) {
        return node.path(field).isNumber() ? node.path(field).asInt() : null;
    }
}
