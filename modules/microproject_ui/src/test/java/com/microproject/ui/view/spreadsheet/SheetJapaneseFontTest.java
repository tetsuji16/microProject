/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.util.List;
import java.util.Locale;

import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FontUtil;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.ui.view.spreadsheet.renderer.SheetCellFonts;
import com.microproject.ui.view.spreadsheet.renderer.SimpleRenderer;
import com.microproject.ui.view.spreadsheet.renderer.SpreadSheetCellRendererAdapter;
import com.microproject.util.Environment;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Actual Swing renderer/editor and measurement paths, using the installed Windows faces. */
@ResourceLock("LookAndFeel")
class SheetJapaneseFontTest {
    private static final String JAPANESE = "\u65e5\u672c\u8a9e\u306e\u30bf\u30b9\u30af";
    private static final String LATIN = "Design review";

    @Test
    void englishWindowsTaskAndResourceNamesUseGothicInRenderEditAndRowMeasurement() throws Exception {
        List<String> families = List.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        assumeTrue(Environment.isWindows() && families.contains("Segoe UI") && families.contains("Yu Gothic UI"),
                "requires the real Windows font families");
        SwingUtilities.invokeAndWait(() -> {
            FlatLafSupport.ensureInitialized();
            Locale previous = Locale.getDefault();
            Object originalDefault = UIManager.get("defaultFont");
            Object originalTable = UIManager.get("Table.font");
            try {
                Locale.setDefault(Locale.US);
                Font segoe = FontUtil.withFallback(new Font("Segoe UI", Font.PLAIN, 12));
                UIManager.put("defaultFont", segoe);
                UIManager.put("Table.font", segoe);
                for (boolean resources : new boolean[]{false, true})
                    verifySheet(resources, segoe, true);
            } finally {
                Locale.setDefault(previous);
                UIManager.put("defaultFont", originalDefault);
                UIManager.put("Table.font", originalTable);
            }
        });
    }

    @Test
    void unaffectedTaskAndResourceRenderersKeepTheConfiguredFont() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            FlatLafSupport.ensureInitialized();
            Locale previous = Locale.getDefault();
            Object originalDefault = UIManager.get("defaultFont");
            Object originalTable = UIManager.get("Table.font");
            try {
                Font base = new Font(Font.DIALOG, Font.PLAIN, 12);
                UIManager.put("defaultFont", base);
                UIManager.put("Table.font", base);
                var locales = new java.util.ArrayList<>(List.of(Locale.JAPAN, Locale.CHINA, Locale.KOREA));
                if (!Environment.isWindows()) locales.add(Locale.US);
                for (Locale locale : locales) {
                    Locale.setDefault(locale);
                    for (boolean resources : new boolean[]{false, true})
                        verifySheet(resources, base, false);
                }
            } finally {
                Locale.setDefault(previous);
                UIManager.put("defaultFont", originalDefault);
                UIManager.put("Table.font", originalTable);
            }
        });
    }

    private static void verifySheet(boolean resources, Font segoe, boolean expectFallback) {
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("Japanese sheet font", undo);
        Project project = Project.createProject(pool, undo);
        project.initialize(false, false);
        if (resources) {
            pool.createScriptedResource().setName(JAPANESE);
            pool.createScriptedResource().setName(LATIN);
        } else {
            var task = project.createScriptedTask();
            task.setName(JAPANESE);
            task.setFontSize(24);
            task.setFontBold(true);
            task.setFontUnderline(true);
            var latin = project.createScriptedTask();
            latin.setName(LATIN);
        }
        project.recalculate();
        String category = resources ? SpreadSheetCategories.resourceSpreadsheetCategory
                : SpreadSheetCategories.taskSpreadsheetCategory;
        var reference = resources ? NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel())
                : NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
        var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "Japanese-font-" + resources, null);
        SpreadSheet sheet = new SpreadSheet();
        SheetWrapRows wrap = new SheetWrapRows(sheet);
        try {
            sheet.setFont(segoe);
            sheet.setRowHeight(19);
            sheet.setSpreadSheetCategory(category);
            SpreadSheetUtils.setFieldsAndContext(sheet, cache, category,
                    resources ? "Spreadsheet.Resource.entryWorkResources" : "Spreadsheet.Task.entry", true);
            cache.update();
            sheet.setRowHeight(19);
            int name = nameColumn(sheet);
            int japaneseRow = row(sheet, name, JAPANESE);
            int latinRow = row(sheet, name, LATIN);
            NameCellComponent japanese = nameCell(sheet, japaneseRow, name);
            Font resolved = japanese.getTextComponent().getFont();
            if (!expectFallback) {
                assertFalse(SheetCellFonts.isEnabled());
                String baseFamily = segoe.getFamily(Locale.ROOT);
                assertEquals(baseFamily, resolved.getFamily(Locale.ROOT));
                assertEquals(baseFamily, nameCell(sheet, latinRow, name).getTextComponent().getFont().getFamily(Locale.ROOT));
                assertEquals(0, sheet.measureJapaneseFallbackCell(japaneseRow, name));
                sheet.setRowSelectionInterval(japaneseRow, japaneseRow);
                sheet.setColumnSelectionInterval(name, name);
                assertTrue(sheet.isCellSelected(japaneseRow, name));
                assertEquals(resolved, nameCell(sheet, japaneseRow, name).getTextComponent().getFont());
                var generic = new SpreadSheetCellRendererAdapter(new SimpleRenderer());
                var label = assertInstanceOf(javax.swing.JLabel.class,
                    generic.getTableCellRendererComponent(sheet, JAPANESE, true, false, japaneseRow, name));
                assertEquals(baseFamily, label.getFont().getFamily(Locale.ROOT));
                assertEquals(0, SheetCellFonts.substitutedHeight(label));
                return;
            }
            assertEquals("Yu Gothic UI", resolved.getFamily(Locale.ROOT));
            assertEquals(-1, resolved.canDisplayUpTo(JAPANESE));
            if (!resources) {
                assertEquals(24, resolved.getSize());
                assertTrue(resolved.isBold());
                assertEquals(TextAttribute.UNDERLINE_ON, resolved.getAttributes().get(TextAttribute.UNDERLINE));
            }
            int paintedHeight = japanese.getPreferredSize().height;
            int paintedWidth = japanese.getPreferredSize().width;
            assertEquals(paintedHeight, SheetCellFonts.substitutedHeight(japanese));
            assertEquals(paintedHeight + sheet.getRowMargin(), sheet.measureJapaneseFallbackCell(japaneseRow, name));
            assertTrue(((SpreadSheetColumnModel) sheet.getColumnModel()).bestFitColumn(sheet, name));
            assertTrue(sheet.getColumnModel().getColumn(name).getWidth() >= paintedWidth);

            // A renderer is reused; a Japanese name must not turn the next Latin row Gothic.
            assertEquals("Segoe UI", nameCell(sheet, latinRow, name).getTextComponent().getFont().getFamily(Locale.ROOT));
            assertEquals(0, sheet.measureJapaneseFallbackCell(latinRow, name));

            // Selection must change neither the resolved font nor measured geometry.
            sheet.setRowSelectionInterval(japaneseRow, japaneseRow);
            sheet.setColumnSelectionInterval(name, name);
            assertTrue(sheet.isCellSelected(japaneseRow, name));
            NameCellComponent selected = nameCell(sheet, japaneseRow, name);
            assertEquals(resolved, selected.getTextComponent().getFont());
            assertEquals(paintedHeight, selected.getPreferredSize().height);
            assertEquals(paintedWidth, selected.getPreferredSize().width);
            assertEquals(paintedHeight + sheet.getRowMargin(), sheet.measureJapaneseFallbackCell(japaneseRow, name));

            // Same physical sheet editor setup and the same resolved text attributes.
            sheet.setRowSelectionInterval(japaneseRow, japaneseRow);
            sheet.setColumnSelectionInterval(name, name);
            assertTrue(sheet.editCellAt(japaneseRow, name, new MouseEvent(sheet, MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(), 0, 0, 0, 2, false)));
            var editor = assertInstanceOf(NameCellComponent.class, sheet.getEditorComponent());
            assertEquals(resolved, editor.getTextComponent().getFont());
            sheet.getCellEditor().cancelCellEditing();

            JViewport viewport = new JViewport();
            viewport.setSize(800, 300);
            viewport.setView(sheet);
            viewport.setViewSize(new Dimension(800, 300));
            wrap.attach();
            wrap.measure();
            assertTrue(sheet.getRowHeight(japaneseRow) >= paintedHeight + sheet.getRowMargin(),
                    "the same rendered text must fit the measured visible row");
            assertEquals(19, sheet.getRowHeight(latinRow), "Latin-only rows retain their normal height");

            // Other sheet text (e.g. custom strings/resource names) uses the shared wrapper.
            var generic = new SpreadSheetCellRendererAdapter(new SimpleRenderer());
            var label = assertInstanceOf(javax.swing.JLabel.class,
                    generic.getTableCellRendererComponent(sheet, JAPANESE, false, false, japaneseRow, name));
            assertEquals("Yu Gothic UI", label.getFont().getFamily(Locale.ROOT));
            label = assertInstanceOf(javax.swing.JLabel.class,
                    generic.getTableCellRendererComponent(sheet, LATIN, false, false, latinRow, name));
            assertEquals("Segoe UI", label.getFont().getFamily(Locale.ROOT));
            // Exercise the actual sheet name and generic label renderers after
            // switching the UI locale, not merely the FontUtil predicate.
            for (Locale locale : List.of(Locale.JAPAN, Locale.CHINA, Locale.KOREA)) {
                Locale.setDefault(locale);
                try {
                    assertFalse(SheetCellFonts.isEnabled());
                    for (boolean selectedState : new boolean[]{false, true}) {
                        sheet.clearSelection();
                        if (selectedState) {
                            sheet.setRowSelectionInterval(japaneseRow, japaneseRow);
                            sheet.setColumnSelectionInterval(name, name);
                        }
                        assertEquals(selectedState, sheet.isCellSelected(japaneseRow, name));
                        NameCellComponent unaffected = nameCell(sheet, japaneseRow, name);
                        assertEquals("Segoe UI", unaffected.getTextComponent().getFont().getFamily(Locale.ROOT));
                        assertEquals(0, SheetCellFonts.substitutedHeight(unaffected));
                        assertEquals(0, sheet.measureJapaneseFallbackCell(japaneseRow, name));
                        var unaffectedLabel = assertInstanceOf(javax.swing.JLabel.class,
                            generic.getTableCellRendererComponent(sheet, JAPANESE, selectedState, false, japaneseRow, name));
                        assertEquals("Segoe UI", unaffectedLabel.getFont().getFamily(Locale.ROOT));
                        assertEquals(0, SheetCellFonts.substitutedHeight(unaffectedLabel));
                    }
                } finally {
                    Locale.setDefault(Locale.US);
                }
            }
        } finally {
            wrap.dispose();
            sheet.cleanUp();
            project.dispose();
        }
    }

    private static NameCellComponent nameCell(SpreadSheet sheet, int row, int col) {
        return assertInstanceOf(NameCellComponent.class, sheet.prepareRenderer(sheet.getCellRenderer(row, col), row, col));
    }

    private static int nameColumn(SpreadSheet sheet) {
        for (int i = 0; i < sheet.getColumnCount(); i++)
            if ("Field.name".equals(((SpreadSheetModel) sheet.getModel()).getFieldInViewColumn(i).getId())) return i;
        throw new AssertionError("name column not visible");
    }

    private static int row(SpreadSheet sheet, int column, String expected) {
        for (int i = 0; i < sheet.getRowCount(); i++)
            if (expected.equals(sheet.getValueAt(i, column))) return i;
        throw new AssertionError("name row not visible: " + expected);
    }
}
