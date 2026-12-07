package org.egov.assistant.tools;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.egov.assistant.lnp.LnpClient;
import org.egov.assistant.lnp.LnpException;
import org.egov.assistant.login.Admin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/** The four things Claude may look up to answer a question. All of them only read. */
@Component
public class AdminTools {

    public static final String FIND_IN_CONSOLE = "find_in_console";

    /** A tool as Claude is told about it. */
    public record Tool(String name, String description, Map<String, String> inputs, List<String> required) {}

    /** What a tool found, as text. {@code error}: it couldn't answer, and the text says why. */
    public record Result(String text, boolean error) {}

    private static final List<Tool> TOOLS = List.of(
        new Tool(FIND_IN_CONSOLE, "Reads the admin console as the product shows it to this admin, live: the side menu (sections "
            + "and pages, with each page's address), the service cards on the dashboard and the buttons on each card, and the "
            + "exact words used on the console's screens that match the keywords given (button, tab and field names). Use it "
            + "for any 'where is', 'how do I get to' or 'what is it called' question, and before naming any menu, page, tab or "
            + "button. Use it together with search_product_help for a how-to. A screen word "
            + "found here proves the word exists in the console, not which page it's on.",
            Map.of("keywords", "One to three English keywords for what the admin is looking for, e.g. 'field', 'add role', "
                + "'fee component'. Leave empty for the whole menu."), List.of()),
        new Tool("list_services", "Lists the licence and permit services on this account, with what each needs: eligibility, who "
            + "can apply (individuals, organisations only, or both), required documents, validity, renewal, and whether "
            + "submitting asks for an OTP.", Map.of(), List.of()),
        new Tool("explain_service_setup", "Explains how one service is set up: who can apply, eligibility text, documents, "
            + "categories, the steps and who acts at each, the form's questions, the inspection checklist and the fee parts, "
            + "how fees are collected, how long a licence lasts, areas, how it's numbered, the digital credential's fields, "
            + "when it went live, and how many staff hold each job (counts, never names). Information only. A fee part listed "
            + "more than once has a different rule per answer: don't add them up. Don't judge whether the setup is right or ready.",
            Map.of("service", "The service code, e.g. FOOD_LICENSE (from the page, or from list_services)"), List.of("service")),
        new Tool("search_product_help", "Searches the product's written help for how the product works in general and where "
            + "things are on its screens, for questions the live tools can't answer. It knows nothing about this account's "
            + "services, so use the live tools first for those. Write the search in English, as a few keywords, whatever "
            + "language the person uses, and never put personal details in it.",
            Map.of("query", "A few English keywords"), List.of("query")));

    private final ConsoleReader console;
    private final ServiceList services;
    private final ServiceReader setup;
    private final HelpSearch help;
    private final JsonMapper json = JsonMapper.builder().build();

    public AdminTools(LnpClient lnp, Knowledge knowledge, @Value("${assistant.console-locale}") String locale) {
        this.console = new ConsoleReader(lnp, locale);
        this.services = new ServiceList(lnp);
        this.setup = new ServiceReader(lnp);
        this.help = new HelpSearch(knowledge);
    }

    public List<Tool> all() {
        return TOOLS;
    }

    public Result run(Admin admin, String tool, Map<String, Object> input) {
        try {
            return switch (tool) {
                case FIND_IN_CONSOLE -> found(console.read(admin, text(input, "keywords")));
                case "list_services" -> found(services.read(admin));
                case "explain_service_setup" -> explain(admin, text(input, "service").toUpperCase(Locale.ROOT));
                case "search_product_help" -> found(help.search(text(input, "query")));
                default -> new Result("There is no tool " + tool + ".", true);
            };
        }
        catch (LnpException e) {
            return new Result(e.getMessage(), true);
        }
    }

    private Result explain(Admin admin, String service) {
        if (service.isEmpty()) {
            return new Result("Say which service (its code).", true);
        }
        if (!admin.mayRead(service)) {
            return new Result("This admin doesn't design the service " + service + ", so it can't be explained from their login.", true);
        }
        return found(ServiceSummary.explain(setup.read(admin, service)));
    }

    private Result found(Object answer) {
        return new Result(json.writeValueAsString(answer), false);
    }

    private static String text(Map<String, Object> input, String name) {
        String value = input.get(name) instanceof String s ? s.strip() : "";
        return value.length() > 100 ? value.substring(0, 100) : value;
    }
}
