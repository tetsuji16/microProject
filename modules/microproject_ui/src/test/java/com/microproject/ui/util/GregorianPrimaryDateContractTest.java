/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.options.EditOption;
import com.microproject.options.CalendarOption;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.editor.DateEditor;
import com.microproject.ui.view.spreadsheet.renderer.DateRenderer;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

@Isolated("global locale and date preferences")
class GregorianPrimaryDateContractTest {
    @Test
    void thaiBuddhistDisplayKeepsGregorianTaskEditorAndMpoInstant() throws Exception {
        // Seed a real previous pool and nondefault previous options before the actual import.
        // A fixture that leaves the new imported pool or option behind must fail this test.
        withSeededGlobals(() -> GregorianPrimaryDateTestSupport.withLocale(Locale.forLanguageTag("th-TH"), () -> {
            long original = Instant.parse("2025-07-25T08:00:00Z").toEpochMilli();
            long expected = Instant.parse("2025-07-28T08:00:00Z").toEpochMilli();
            var undo = new DataFactoryUndoController();
            Project project = null;
            Project reopened = null;
            ReferenceNodeModelCache reference = null;
            NodeModelCache cache = null;
            SpreadSheet sheet = null;
            try {
                project = Project.createProject(ResourcePool.createRourcePool("Gregorian input", undo), undo);
                project.initialize(false, false);
                project.setStartDate(original);
                var task = project.createScriptedTask();
                task.setName("Gregorian date receipt");
                task.getCurrentSchedule().setStart(original);
                task.setDuration(8L * 3_600_000L);
                project.recalculate();
                assertEquals(original, task.getStart(), "fixture start is Gregorian UTC");
                undo.clear();
                reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
                cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "gregorian-input", null);
                sheet = new SpreadSheet();
                sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
                SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
                    "Spreadsheet.Task.entry", true);
                cache.update();
                sheet.bindCellWrap(project, null);
                var model = (SpreadSheetModel) sheet.getModel();
                int row = -1;
                int column = -1;
                for (int i = 0; i < sheet.getRowCount(); i++) {
                    var node = model.getNode(i);
                    if (node != null && node.getNode() != null && node.getNode().getImpl() == task) row = i;
                }
                for (int i = 0; i < sheet.getColumnCount(); i++) {
                    if ("Field.start".equals(model.getFieldInViewColumn(i).getId())) column = i;
                }
                assertTrue(row >= 0 && column >= 0, "actual task row and Start column");
                var value = assertInstanceOf(java.util.Date.class, sheet.getValueAt(row, column));
                assertEquals(original, value.getTime());
                // Deliberately Buddhist preference: the old raw oracle produces a different year.
                assertEquals("buddhist", EditOption.getInstance().getDateFormat().getCalendar().getCalendarType());
                assertEquals("25/7/68", EditOption.getInstance().getDateFormat().format(value));
                var before = project.captureDirtyState();
                boolean history = undo.canUndo();
                CalendarDisplayPreference.select(CalendarDisplayPreference.THAI_BUDDHIST);
                var renderer = assertInstanceOf(DateRenderer.class, sheet.prepareRenderer(
                    sheet.getCellRenderer(row, column), row, column));
                assertTrue(renderer.hasSecondaryLine());
                assertTrue(renderer.getText().contains("<nobr>25/7/25</nobr>"), renderer.getText());
                assertTrue(renderer.getToolTipText().contains("2568"));
                assertEquals(before, project.captureDirtyState());
                assertEquals(history, undo.canUndo());
                sheet.changeSelection(row, column, false, false);
                assertTrue(sheet.editCellAt(row, column));
                var editor = assertInstanceOf(DateEditor.ExtDateField.class, sheet.getEditorComponent());
                assertEquals("25/7/25", editor.getTextField().getText());
                // This literal is a Gregorian Monday, not Buddhist year 2525 or a parsed companion date.
                editor.getTextField().setText("28/7/25");
                assertTrue(sheet.getCellEditor().stopCellEditing());
                project.recalculate();
                assertEquals(expected, task.getStart(), "the committed instant is July 28, 2025 08:00 UTC");
                assertEquals(expected, ((java.util.Date) sheet.getValueAt(row, column)).getTime());
                var bytes = new ByteArrayOutputStream();
                var importer = new MpoFileImporter();
                assertTrue(importer.saveProject(project, bytes));
                reopened = importer.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
                var restored = reopened.getTaskList().stream()
                    .filter(t -> "Gregorian date receipt".equals(t.getName())).findFirst().orElseThrow();
                assertEquals(expected, restored.getStart(), "native MPO retains the exact edited instant");
            } finally {
                try {
                    if (sheet != null) sheet.cleanUp();
                } finally {
                    try {
                        if (cache != null) cache.close();
                    } finally {
                        try {
                            if (reference != null) reference.close();
                        } finally {
                            try {
                                disposeOwnedProject(reopened);
                            } finally {
                                disposeOwnedProject(project);
                            }
                        }
                    }
                }
            }
        }));
    }

    private static void disposeOwnedProject(Project project) {
        if (project == null) return;
        try {
            project.getResourcePool().removeProject(project);
        } finally {
            project.dispose();
        }
    }

    @Test
    void fixtureRestoresSeededAndUninitializedGlobalsEvenOnFailure() throws Exception {
        withSeededGlobals(() -> {
            var pool = GregorianPrimaryDateTestSupport.privateStaticField(ResourcePool.class, "globalPool");
            var calendar = GregorianPrimaryDateTestSupport.privateStaticField(CalendarOption.class, "instance");
            var edit = GregorianPrimaryDateTestSupport.privateStaticField(EditOption.class, "instance");
            var sentinelPool = pool.get(null);
            var sentinelCalendar = calendar.get(null);
            var sentinelEdit = edit.get(null);
            var injected = new IllegalStateException("fixture-failure");
            var failure = assertThrows(ExecutionException.class, () ->
                GregorianPrimaryDateTestSupport.withLocale(Locale.JAPAN, () -> {
                    ResourcePool.createRourcePool("temporary failed fixture", new DataFactoryUndoController());
                    CalendarOption.setInstance(CalendarOption.getNewInstance());
                    throw injected;
                }));
            assertSame(injected, failure.getCause());
            assertSame(sentinelPool, pool.get(null));
            assertSame(sentinelCalendar, calendar.get(null));
            assertSame(sentinelEdit, edit.get(null));

            try {
                pool.set(null, null);
                CalendarOption.setInstance(null);
                edit.set(null, null);
                GregorianPrimaryDateTestSupport.withLocale(Locale.US, () -> {
                    ResourcePool.createRourcePool("temporary null-owner fixture", new DataFactoryUndoController());
                    assertNotNull(CalendarOption.getInstance());
                });
                assertNull(pool.get(null));
                assertNull(calendar.get(null));
                assertNull(edit.get(null));
                failure = assertThrows(ExecutionException.class, () ->
                    GregorianPrimaryDateTestSupport.withLocale(Locale.US, () -> {
                        ResourcePool.createRourcePool("failed null-owner fixture", new DataFactoryUndoController());
                        throw injected;
                    }));
                assertSame(injected, failure.getCause());
                assertNull(pool.get(null));
                assertNull(calendar.get(null));
                assertNull(edit.get(null));
            } finally {
                pool.set(null, sentinelPool);
                CalendarOption.setInstance((CalendarOption) sentinelCalendar);
                edit.set(null, sentinelEdit);
            }
        });
    }

    private static void withSeededGlobals(org.junit.jupiter.api.function.Executable action) throws Exception {
        var future = new FutureTask<Void>(() -> {
            var pool = GregorianPrimaryDateTestSupport.privateStaticField(ResourcePool.class, "globalPool");
            var calendar = GregorianPrimaryDateTestSupport.privateStaticField(CalendarOption.class, "instance");
            var edit = GregorianPrimaryDateTestSupport.privateStaticField(EditOption.class, "instance");
            Object oldPool = pool.get(null);
            CalendarOption oldCalendar = (CalendarOption) calendar.get(null);
            Object oldEdit = edit.get(null);
            try {
                var sentinelPool = ResourcePool.createRourcePool("previous owner sentinel", new DataFactoryUndoController());
                var sentinelCalendar = CalendarOption.getNewInstance();
                sentinelCalendar.setShowTimeInDates(true);
                CalendarOption.setInstance(sentinelCalendar);
                var sentinelEdit = new EditOption();
                edit.set(null, sentinelEdit);
                action.execute();
                assertSame(sentinelPool, pool.get(null), "prior resource-pool identity restored");
                assertSame(sentinelCalendar, calendar.get(null), "prior CalendarOption identity restored");
                assertTrue(sentinelCalendar.isShowTimeInDates(), "prior options were not mutated");
                assertSame(sentinelEdit, edit.get(null), "prior EditOption identity restored");
            } catch (Exception e) {
                throw e;
            } catch (Error e) {
                throw e;
            } catch (Throwable t) {
                throw new AssertionError(t);
            } finally {
                try {
                    pool.set(null, oldPool);
                } finally {
                    try {
                        CalendarOption.setInstance(oldCalendar);
                    } finally {
                        edit.set(null, oldEdit);
                    }
                }
            }
            return null;
        });
        SwingUtilities.invokeAndWait(future);
        future.get();
    }
}
