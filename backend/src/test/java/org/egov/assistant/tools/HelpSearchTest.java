package org.egov.assistant.tools;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HelpSearchTest {

    @Test
    void anEditedFaqIsUsedAtOnce(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("rules.md"), "");
        Files.writeString(folder.resolve("rules-team.md"), "");
        Path faq = folder.resolve("faq.md");
        Files.writeString(faq, "## How do I add a ward?\nOpen Manage Boundaries.\n");
        HelpSearch help = new HelpSearch(new Knowledge(folder));
        assertThat(help.search("add ward").entries().getFirst().answer()).isEqualTo("Open Manage Boundaries.");

        Files.writeString(faq, "## How do I add a ward?\nOpen Areas.\n");
        assertThat(help.search("add ward").entries().getFirst().answer()).isEqualTo("Open Areas.");
    }
}
