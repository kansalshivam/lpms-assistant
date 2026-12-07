package org.egov.assistant.safety;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class PersonalDataGuardTest {

    @Test
    void phoneEmailAndNamesAreTakenOutOfAQuestion() {
        String sent = PersonalDataGuard.maskTyped("My name is Asha Verma, call 9800000412 or asha@example.org", List.of()).text();

        assertThat(sent).doesNotContain("Asha", "Verma", "9800000412", "asha@example.org");
    }

    @Test
    void theAdminsOwnNameIsTakenOut() {
        assertThat(PersonalDataGuard.maskTyped("why can't kapoor see this page", List.of("Meena Kapoor")).text())
            .doesNotContainIgnoringCase("kapoor");
    }

    @Test
    void anOrdinaryQuestionIsNotChanged() {
        assertThat(PersonalDataGuard.maskTyped("How do I add a field to the Food Licence form?", List.of()).changed()).isFalse();
    }

    @Test
    void onlyKnownFieldsOfAToolResultAreKept() {
        assertThat(PersonalDataGuard.cleanToolResult("{\"name\":\"Food Licence\",\"somethingNew\":\"Asha Verma\"}"))
            .contains("Food Licence").doesNotContain("Asha");
    }
}
