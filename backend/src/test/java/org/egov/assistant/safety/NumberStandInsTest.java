package org.egov.assistant.safety;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

class NumberStandInsTest {

    @Test
    void anApplicationNumberIsHiddenFromClaudeAndShownToTheAdmin() {
        NumberStandIns numbers = new NumberStandIns(Map.of(), (standIn, number) -> { });

        String hidden = numbers.hide("Where is FOOD-20261030-3?");

        assertThat(hidden).isEqualTo("Where is ref-1?");
        assertThat(numbers.show(hidden)).isEqualTo("Where is FOOD-20261030-3?");
    }
}
