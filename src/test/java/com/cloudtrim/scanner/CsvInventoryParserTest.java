package com.cloudtrim.scanner;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvInventoryParserTest {
    private final CsvInventoryParser parser = new CsvInventoryParser();

    @Test
    void providedCloudInventorySamplesContainTwelveResourcesEach() throws IOException {
        CsvInventoryParser.ParsedCsvInventory aws = parser.parse(
                Files.readAllBytes(Path.of("samples/aws-startup-export.csv")));
        CsvInventoryParser.ParsedCsvInventory azure = parser.parse(
                Files.readAllBytes(Path.of("samples/azure-nonprod-export.csv")));

        assertEquals("AWS", aws.provider());
        assertEquals(12, aws.resources().size());
        assertEquals("AZURE", azure.provider());
        assertEquals(12, azure.resources().size());
    }
}
