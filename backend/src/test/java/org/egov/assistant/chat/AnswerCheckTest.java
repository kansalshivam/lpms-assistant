package org.egov.assistant.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AnswerCheckTest {

    private final AnswerCheck check = new AnswerCheck(words -> { }, text -> text);

    @Test
    void aNumberThatWasLookedUpStays() {
        check.knowTool("{\"fee\":500}");

        assertThat(check.check("The fee is 500.")).isEqualTo("The fee is 500.");
    }

    @Test
    void aMadeUpNumberIsNotShown() {
        check.knowTool("{\"fee\":500}");

        assertThat(check.check("The fee is 750.")).doesNotContain("750");
    }

    @Test
    void codesAreShownAsWords() {
        assertThat(check.check("Open FOOD_LICENCE.")).isEqualTo("Open Food Licence.");
    }
}
