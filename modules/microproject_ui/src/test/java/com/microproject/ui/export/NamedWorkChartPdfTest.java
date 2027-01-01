/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.*;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.dialog.CustomReportProjection;
import com.microproject.ui.print.ReportPageable;
import com.microproject.undo.DataFactoryUndoController;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import javax.print.PrintService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

class NamedWorkChartPdfTest {
    @TempDir Path directory;

    private static String item(String key, String value) {
        var encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString(key.getBytes(StandardCharsets.UTF_8)) + "="
            + encoder.encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private String pdf(CustomReportProjection.WorkspaceProjection view, String name) throws Exception {
        var printable = new ReportPrintable(view.model(), false, view.figure());
        var pageable = new ReportPageable(printable, false, new PrintService[0], null);
        Path output = directory.resolve(name + ".pdf");
        new PageablePdfWriter().write(pageable, output.toFile(), ignored -> {});
        try (var reader = new PdfReader(Files.readAllBytes(output))) {
            assertEquals(1, reader.getNumberOfPages());
            return new PdfTextExtractor(reader).getTextFromPage(1).replaceAll("(?U)\\s+", "");
        }
    }

    @Test void sameChartAndAxisReachPdfButOnlyTheEnabledLegendIsPrinted() throws Exception {
        var undo = new DataFactoryUndoController();
        var owner = Project.createProject(ResourcePool.createRourcePool("workchart", undo), undo);
        try {
            owner.initialize(false, false);
            String preset = String.join("\n", item("template","chart"), item("columns","Field.name,Field.work"),
                item("filterId","all"), item("groupId","none"));
            owner.putCustomReportPreset("Crew", preset);
            var id = new CustomReportProjection.NamedChart("Crew");
            var on = CustomReportProjection.workspaceProjection(owner,id,"Example");
            owner.replaceCustomReportPreset("Crew",owner.customReportPresetVersion("Crew"),CustomReportProjection.withChartLegend(preset,false));
            var off = CustomReportProjection.workspaceProjection(owner,id,"Example");
            String plain = pdf(off,"off");
            String legends = pdf(on,"on");
            var labels = switch(Locale.getDefault().getLanguage()) {
                case "de" -> List.of("Projekt","Ist-Aufwand","RestlicherAufwand");
                case "ja" -> List.of("プロジェクト","実績作業時間","残存作業時間");
                default -> List.of(com.microproject.i18n.Messages.getString("Field.project"),
                    com.microproject.i18n.Messages.getString("Field.actualWork").replace(" ",""),
                    com.microproject.i18n.Messages.getString("Field.remainingWork").replace(" ",""));
            };
            for (String text : List.of(plain,legends)) {
                assertTrue(text.contains("Crew"),text);
                assertTrue(text.contains(labels.get(0)),text);
            }
            for(String series : labels.subList(1,3)) {
                assertTrue(legends.contains(series), legends);
                assertFalse(plain.contains(series), plain);
            }
        } finally { owner.dispose(); }
    }
}
