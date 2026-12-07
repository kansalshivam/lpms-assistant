package org.egov.assistant.safety;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RudeWordsGuardTest {

    @Test
    void abuseIsStoppedEvenWhenDisguised() {
        assertThat(RudeWordsGuard.check("you are a f*ck")).isPresent();
    }

    @Test
    void annoyedIsFine() {
        assertThat(RudeWordsGuard.check("this is ridiculous, nothing works")).isEmpty();
    }
}
