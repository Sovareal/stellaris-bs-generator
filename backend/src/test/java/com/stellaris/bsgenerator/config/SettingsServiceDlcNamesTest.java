package com.stellaris.bsgenerator.config;

import com.stellaris.bsgenerator.parser.config.ParserProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SettingsServiceDlcNamesTest {

    @TempDir
    Path tmp;

    @Test
    void savedSettingsWithOldDlcNamesAreMigratedOnLoad() throws IOException {
        Files.writeString(tmp.resolve("settings.json"), """
                {"gamePath":"C:/somewhere","disabledDlcs":["Machine Age","The Shroud","First Contact","Megacorp","Some Future Pack"]}
                """);
        var service = new SettingsService(new ParserProperties("C:/somewhere", tmp.toString()));
        assertEquals(Set.of("The Machine Age", "Shadows of the Shroud", "First Contact Story Pack", "Megacorp", "Some Future Pack"),
                service.load().disabledDlcs());
    }

    @Test
    void settingsWithoutDlcFieldStillLoad() throws IOException {
        Files.writeString(tmp.resolve("settings.json"), "{\"gamePath\":\"C:/somewhere\"}");
        var service = new SettingsService(new ParserProperties("C:/somewhere", tmp.toString()));
        assertEquals("C:/somewhere", service.load().gamePath());
    }
}
