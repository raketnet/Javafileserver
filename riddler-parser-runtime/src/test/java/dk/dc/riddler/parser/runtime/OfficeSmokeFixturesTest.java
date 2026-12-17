package dk.dc.riddler.parser.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Emits deterministic-content Office fixtures for the post-package smoke test. */
class OfficeSmokeFixturesTest {
    @Test void writesOfficeSmokeFixtures()throws IOException{
        Path directory=Path.of("target","office-smoke-fixtures");
        Files.createDirectories(directory);
        Files.write(directory.resolve("sample.docx"),DocxExtractorTest.docx("Riddler Word smoke test"));
        Files.write(directory.resolve("sample.xlsx"),XlsxExtractorTest.workbook("Riddler Excel smoke test"));
        Files.write(directory.resolve("sample.pptx"),PptxExtractorTest.presentation("Riddler PowerPoint smoke test"));
    }
}
