package org.egov.assistant.tools;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The text files in {@code knowledge/}. Read again for every question, so an edit works at once, without a restart. */
@Component
public class Knowledge {

    private final Path folder;

    public Knowledge(@Value("${assistant.knowledge-folder}") Path folder) {
        this.folder = folder.toAbsolutePath();
        read("rules.md");
        read("rules-team.md");
        read("faq.md");
    }

    public String read(String file) {
        try {
            return Files.readString(folder.resolve(file)).replace("\r\n", "\n");
        }
        catch (IOException e) {
            throw new UncheckedIOException("Can't read " + file + " in the knowledge folder " + folder, e);
        }
    }
}
