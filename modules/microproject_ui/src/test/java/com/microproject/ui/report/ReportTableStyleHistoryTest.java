/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.report;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.ui.dialog.CustomReportProjection;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.ScheduleEdit;

class ReportTableStyleHistoryTest {
    private static String table() { return object("table"); }
    private static String object(String kind) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("template", kind);
        values.put("columns", "Field.name");
        values.put("filterId", "all");
        values.put("groupId", "none");
        return values.entrySet().stream().map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(java.util.stream.Collectors.joining("\n"));
    }
    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
    private static Project project() {
        var undo = new DataFactoryUndoController();
        Project owner = Project.createProject(ResourcePool.createRourcePool("Report history", undo), undo);
        owner.initialize(false, false);
        owner.putCustomReportPreset("Alpha", table());
        return owner;
    }
    private static void changeName(Project owner, NormalTask task, String before, String after) {
        task.setName(after);
        ScheduleEdit.postChange(owner.getUndoController().getEditSupport(), () -> "Name",
                () -> task.setName(before), () -> task.setName(after));
    }
    private static String style(Project owner, AtomicInteger refreshes) {
        var previous = owner.customReportPresetVersion("Alpha");
        String updated = CustomReportProjection.withBandedRows(previous.encoded(), true);
        assertTrue(owner.replaceCustomReportPreset("Alpha", previous, updated));
        owner.getUndoController().getEditSupport().postEdit(
                new ReportTableStyleEdit(owner, "Alpha", previous, updated, false, refreshes::incrementAndGet));
        return updated;
    }

    @ParameterizedTest
    @ValueSource(strings={"delete", "chart", "recreate", "convert-back"})
    void obsoleteStyleDoesNotBlockEarlierHistoryOrWriteRecreatedReport(String operation) {
        Project owner = project();
        try {
            NormalTask task = owner.createScriptedTask();
            task.setName("Original");
            var undo = owner.getUndoController();
            undo.clear();
            changeName(owner, task, "Original", "Earlier");
            var refreshes = new AtomicInteger();
            String styled = style(owner, refreshes);
            switch (operation) {
                case "delete" -> owner.removeCustomReportPreset("Alpha");
                case "chart" -> owner.putCustomReportPreset("Alpha", encode("template") + "=" + encode("chart"));
                case "recreate" -> {
                    owner.removeCustomReportPreset("Alpha");
                    owner.putCustomReportPreset("Alpha", styled); // same bytes, different object identity
                }
                case "convert-back" -> {
                    owner.putCustomReportPreset("Alpha", encode("template") + "=" + encode("chart"));
                    owner.putCustomReportPreset("Alpha", styled);
                }
                default -> fail(operation);
            }
            var expected = owner.snapshotCustomReportPresets();
            assertTrue(undo.canUndo(), "obsolete style must not block the preceding task edit");
            undo.undo();
            assertEquals("Original", task.getName());
            assertEquals(expected, owner.snapshotCustomReportPresets());
            assertEquals(0, refreshes.get());
            assertTrue(undo.canRedo());
            undo.redo();
            assertEquals("Earlier", task.getName());
            assertEquals(expected, owner.snapshotCustomReportPresets());
            assertEquals(0, refreshes.get());
            // A later real edit on the other side of the obsolete item preserves ordinary history.
            changeName(owner, task, "Earlier", "Later");
            undo.undo(); assertEquals("Earlier", task.getName());
            undo.undo(); assertEquals("Original", task.getName());
            undo.redo(); assertEquals("Earlier", task.getName());
            undo.redo(); assertEquals("Later", task.getName());
            assertEquals(expected, owner.snapshotCustomReportPresets());
        } finally { owner.dispose(); }
    }

    @Test
    void staleIntermediateEditIsTraversedByBothUndoAndRedo() {
        Project owner = project();
        try {
            NormalTask task = owner.createScriptedTask(); task.setName("Original");
            var undo = owner.getUndoController(); undo.clear();
            changeName(owner, task, "Original", "Earlier");
            var refreshes = new AtomicInteger();
            String styled = style(owner, refreshes);
            changeName(owner, task, "Earlier", "Later");
            owner.removeCustomReportPreset("Alpha");
            owner.putCustomReportPreset("Alpha", styled);
            undo.undo(); assertEquals("Earlier", task.getName());
            undo.undo(); assertEquals("Original", task.getName());
            undo.redo(); assertEquals("Earlier", task.getName());
            undo.redo(); assertEquals("Later", task.getName());
            assertEquals(styled, owner.snapshotCustomReportPresets().get("Alpha"));
            assertEquals(0, refreshes.get());
        } finally { owner.dispose(); }
    }

    @Test
    void historyQueryDoesNotAcquireTheModelCoordinator() throws Exception {
        Project owner = project();
        try {
            style(owner, new AtomicInteger());
            var query = new java.util.concurrent.FutureTask<Boolean>(() -> owner.getUndoController().canUndo());
            var worker = new Thread(query, "report-history-query");
            com.microproject.transaction.ProjectMutationState.coordinated(() -> {
                worker.start();
                try {
                    assertTrue(query.get(2, java.util.concurrent.TimeUnit.SECONDS));
                } catch (Exception blocked) { throw new AssertionError("history query waited for the model coordinator", blocked); }
            });
            worker.join(2000);
            assertFalse(worker.isAlive());
        } finally { owner.dispose(); }
    }

    @Test
    void liveReportStyleUndoRetainsOtherAuthoredSettings() {
        Project owner = project();
        try {
            var refreshes = new AtomicInteger();
            String styled = style(owner, refreshes);
            var current = owner.customReportPresetVersion("Alpha");
            String edited = styled + "\n" + encode("nameContains") + "=" + encode("New filter");
            assertTrue(owner.replaceCustomReportPreset("Alpha", current, edited));
            owner.getUndoController().undo();
            assertEquals(CustomReportProjection.withBandedRows(edited, false), owner.snapshotCustomReportPresets().get("Alpha"));
            owner.getUndoController().redo();
            assertEquals(edited, owner.snapshotCustomReportPresets().get("Alpha"));
            assertEquals(2, refreshes.get());
        } finally { owner.dispose(); }
    }
    @Test
    void chartHistoryOwnsOnlyTheLegendOfItsOriginalWritableObject() {
        var owner = project();
        try {
            owner.putCustomReportPreset("Crew", object("chart"));
            owner.putCustomReportPreset("Sibling", object("chart"));
            var baseline = owner.customReportPresetVersion("Crew");
            String off = CustomReportProjection.withChartLegend(baseline.encoded(), false);
            var history = owner.getUndoController(); history.clear();
            assertTrue(owner.replaceCustomReportPreset("Crew", baseline, off));
            var refresh = new AtomicInteger();
            history.getEditSupport().postEdit(new ReportTableStyleEdit(owner, "Crew", baseline, off, true, true, refresh::incrementAndGet));
            String refined = off + "\n" + encode("nameContains") + "=" + encode("Keep");
            assertTrue(owner.replaceCustomReportPreset("Crew", owner.customReportPresetVersion("Crew"), refined));
            owner.setReadOnly(true);
            assertFalse(history.canUndo());
            assertEquals(refined, owner.snapshotCustomReportPresets().get("Crew"));
            owner.setReadOnly(false);
            history.undo();
            assertEquals(CustomReportProjection.withChartLegend(refined, true), owner.snapshotCustomReportPresets().get("Crew"));
            history.redo();
            assertEquals(refined,owner.snapshotCustomReportPresets().get("Crew"));
            assertEquals(object("chart"),owner.snapshotCustomReportPresets().get("Sibling"));
            assertEquals(2,refresh.get());
            owner.removeCustomReportPreset("Crew");
            owner.putCustomReportPreset("Crew",refined);
            assertFalse(history.canUndo(),"same-name recreation must not inherit an old chart style command");
        } finally { owner.dispose(); }
    }
}
