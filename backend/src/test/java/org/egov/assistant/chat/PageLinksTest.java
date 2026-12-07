package org.egov.assistant.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class PageLinksTest {

    private static String menu(String page) {
        return "{\"menu\":[{\"section\":\"Setup\",\"items\":[{\"name\":\"Users & Access\",\"page\":\"" + page + "\"}]}]}";
    }

    @Test
    void aPageNamedInTheAnswerGetsALink() {
        assertThat(PageLinks.in("Go to Setup → Users & Access.", List.of(menu("/setup/users"))))
            .containsExactly(new PageLinks.Link("Users & Access", "/setup/users"));
    }

    @Test
    void aLinkNeverLeavesTheConsole() {
        assertThat(PageLinks.in("Go to Users & Access.", List.of(menu("https://example.org")))).isEmpty();
    }
}
