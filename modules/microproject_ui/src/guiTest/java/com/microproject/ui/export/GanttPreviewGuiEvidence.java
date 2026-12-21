/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.nio.file.Files;
import java.nio.file.Path;

import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.microproject.ui.print.GraphPageable;

import static org.junit.jupiter.api.Assertions.assertTrue;

public final class GanttPreviewGuiEvidence {
    private GanttPreviewGuiEvidence() { }

    public static void assertTaskInPdf(GraphPageable document, Path folder, String task, String excluded) throws Exception {
        Path output = folder.resolve("report-gantt.pdf");
        new PageablePdfWriter().write(document, output.toFile(), ignored -> { });
        try (PdfReader reader = new PdfReader(Files.readAllBytes(output))) {
            var extractor = new PdfTextExtractor(reader);
            var text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) text.append(extractor.getTextFromPage(page));
            assertTrue(text.toString().contains(task), "PDF must contain the current document's task");
            org.junit.jupiter.api.Assertions.assertFalse(text.toString().contains(excluded), "filtered task must not be printed");
        }
    }
}
