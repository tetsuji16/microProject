/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Font;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.List;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.preference.ConfigurationFile;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/**
 * Temporary before-fix diagnostic. Same fixture and physical selection route as
 * JapaneseSheetFontGuiAcceptanceTest at 50e59bf, with a deliberate assertion of
 * the baseline mismatch instead of candidate compliance.
 */
class JapaneseSheetFontBaselineDiagnosticTest {
    @Test
    void captureBothSheetsBeforeJapaneseFontFix() throws Exception {
        assertFalse(GraphicsEnvironment.isHeadless(), "baseline must use real Windows desktop");
        String locale = Locale.getDefault().getLanguage();
        boolean windowsEnglish = Environment.isWindows() && "en".equals(locale);
        Locale processDisplay = ConfigurationFile.getProcessDisplayLocale();
        boolean englishWindowsReference = windowsEnglish && "en".equals(processDisplay.getLanguage());
        assertTrue(englishWindowsReference, "baseline must use English Windows application and process display locale");
        var transform = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
            .getDefaultConfiguration().getDefaultTransform();
        assertEquals(1.0, transform.getScaleX(), 0.001, "baseline must be actual Windows 100%");
        assertEquals(1.0, transform.getScaleY(), 0.001, "baseline must be actual Windows 100%");
        List<String> families = List.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        assertTrue(families.contains("Segoe UI") && families.contains("Yu Gothic UI"),
            "the Windows English reference font families must be installed");
        String taskName = "\u65e5\u672c\u8a9e\u306e\u30bf\u30b9\u30af";
        String resourceName = "\u65e5\u672c\u8a9e\u306e\u30ea\u30bd\u30fc\u30b9";
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("Japanese font evidence", undo);
        var project = Project.createProject(pool, undo);
        project.initialize(false, false);
        project.createScriptedTask().setName(taskName);
        project.createScriptedTask().setName("Design review");
        pool.createScriptedResource().setName(resourceName);
        pool.createScriptedResource().setName("Engineer");
        project.recalculate();
        try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
            app.activate();
            SpreadSheet tasks = onEdt(() -> app.manager().getCurrentFrame().getActiveSpreadSheet());
            Evidence taskEvidence = verifySelectedAndUnselected(app, tasks, taskName, "Design review", "task-sheet", locale);
            onEdt(() -> {
                app.manager().getCurrentFrame().activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES);
                return null;
            });
            GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> app.manager().getCurrentFrame().getActiveTopView().showsResources()),
                    "resource view did not open");
            SpreadSheet resources = onEdt(() -> app.manager().getCurrentFrame().getActiveSpreadSheet());
            Evidence resourceEvidence = verifySelectedAndUnselected(app, resources, resourceName, "Engineer", "resource-sheet", locale);
            // Both exact physical views and all four screenshots/metrics exist before
            // checking the expected diagnostic mismatch. A green diagnostic confirms
            // the historical font bug, not a passing product regression.
            assertAll(() -> assertBaselineMismatch(taskEvidence), () -> assertBaselineMismatch(resourceEvidence));
        }
    }

    private record Cell(int row, int column) {}
    private record Snapshot(Font font, Dimension preferred, int rowHeight, int columnWidth) {}

    private record Evidence(String view, String text, Font latinFont, Snapshot before, Snapshot selected) {}

    private static Evidence verifySelectedAndUnselected(GuiProjectWindow app, SpreadSheet sheet, String japanese,
            String latin, String view, String locale) throws Exception {
        Cell japaneseCell = onEdt(() -> nameCell(sheet, japanese));
        Cell latinCell = onEdt(() -> nameCell(sheet, latin));
        onEdt(() -> {
            sheet.clearSelection();
            sheet.scrollRectToVisible(sheet.getCellRect(japaneseCell.row(), japaneseCell.column(), true));
            return null;
        });
        assertFalse(onEdt(() -> sheet.isCellSelected(japaneseCell.row(), japaneseCell.column())));
        try {
            GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
                Snapshot state = snapshot(sheet, japaneseCell, japanese);
                return state.preferred().height <= state.rowHeight();
            }), "the visible row did not accommodate the reference text");
        } catch (AssertionError baselineGeometry) {
            System.out.println("BASELINE GEOMETRY: " + view + " did not fit before capture: " + baselineGeometry.getMessage());
        }
        capture(app, view + "-" + locale + "-unselected");
        Snapshot before = onEdt(() -> snapshot(sheet, japaneseCell, japanese));
        Font latinFont = onEdt(() -> snapshot(sheet, latinCell, latin).font());
        Point click = onEdt(() -> {
            Rectangle cell = sheet.getCellRect(japaneseCell.row(), japaneseCell.column(), true);
            assertTrue(sheet.getVisibleRect().contains(cell.x + cell.width / 2, cell.y + cell.height / 2),
                "the exact Japanese name cell must be visible before the physical click");
            Point screen = sheet.getLocationOnScreen();
            screen.translate(cell.x + cell.width / 2, cell.y + cell.height / 2);
            return screen;
        });
        app.robot().mouseMove(click.x, click.y);
        app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
        app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        app.robot().waitForIdle();
        // A task-table click intentionally selects the whole row. JTable.getSelectedColumn()
        // reports the smallest selected column (the Indicators column), not the clicked field.
        // Require the exact active cell and row membership in both views.
        try {
            GuiAcceptanceSupport.await(() -> onEdtUnchecked(() ->
                sheet.getSelectedRowCount() == 1 && sheet.getSelectedRow() == japaneseCell.row()
                    && sheet.getSelection().isActiveCell(japaneseCell.row(), japaneseCell.column())
                    && sheet.isCellSelected(japaneseCell.row(), japaneseCell.column())
                    && !sheet.isCellSelected(latinCell.row(), latinCell.column())
                    && !sheet.isHeaderColumnSelectionActive() && !sheet.isRowHeaderSelectionActive()
                    && (!"task-sheet".equals(view) || sheet.isRowFullySelected(japaneseCell.row()))),
                "the physical click did not activate the exact Japanese name cell and its expected selection");
        } catch (AssertionError failure) {
            capture(app, view + "-" + locale + "-selection-failure");
            throw new AssertionError(onEdt(() ->
                "expected=" + japaneseCell + ", selectedRows=" + java.util.Arrays.toString(sheet.getSelectedRows())
                    + ", selectedColumns=" + java.util.Arrays.toString(sheet.getSelectedColumns())
                    + ", activeRow=" + sheet.getSelection().getActiveRow()
                    + ", activeColumn=" + sheet.getSelection().getActiveColumn()
                    + ", headerColumn=" + sheet.isHeaderColumnSelectionActive()
                    + ", rowHeader=" + sheet.isRowHeaderSelectionActive()
                    + ", focus=" + java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
                    + ", click=" + click), failure);
        }
        capture(app, view + "-" + locale + "-selected");
        Snapshot selected = onEdt(() -> snapshot(sheet, japaneseCell, japanese));
        Evidence evidence = new Evidence(view, japanese, latinFont, before, selected);
        Path artifacts = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
        String measurement = String.format(
            "view=%s%nui=%s%nprocessDisplay=%s%njava=%s%nos=%s%nLatin=%s%nJapanese-unselected=%s%nJapanese-selected=%s%n",
            view, locale, ConfigurationFile.getProcessDisplayLocale(), System.getProperty("java.version"),
            System.getProperty("os.version"), latinFont.getFamily(Locale.ROOT), describe(before, japanese), describe(selected, japanese));
        Files.writeString(artifacts.resolve("japanese-font-" + view + "-before-measurements.txt"), measurement);
        System.out.print("BaselineJapaneseFontEvidence " + measurement);
        return evidence;
    }

    private static String describe(Snapshot value, String text) {
        return "family=" + value.font().getFamily(Locale.ROOT) + ",fontName=" + value.font().getFontName(Locale.ROOT)
            + ",size=" + value.font().getSize2D() + ",style=" + value.font().getStyle()
            + ",displayUpTo=" + value.font().canDisplayUpTo(text)
            + ",preferred=" + value.preferred().width + "x" + value.preferred().height
            + ",rowHeight=" + value.rowHeight() + ",columnWidth=" + value.columnWidth();
    }

    private static void assertBaselineMismatch(Evidence evidence) {
        assertAll(
            () -> assertEquals("Segoe UI", evidence.latinFont().getFamily(Locale.ROOT), evidence.view() + " Latin reference"),
            () -> assertEquals("Segoe UI", evidence.before().font().getFamily(Locale.ROOT), evidence.view() + " baseline Japanese font"),
            () -> assertEquals("Segoe UI", evidence.selected().font().getFamily(Locale.ROOT), evidence.view() + " baseline selected Japanese font"));
    }

    private static Cell nameCell(SpreadSheet sheet, String text) {
        var model = (SpreadSheetModel) sheet.getModel();
        for (int col = 0; col < sheet.getColumnCount(); col++) {
            var field = model.getFieldInViewColumn(col);
            if (field == null || !"Field.name".equals(field.getId())) continue;
            for (int row = 0; row < sheet.getRowCount(); row++)
                if (text.equals(sheet.getValueAt(row, col))) return new Cell(row, col);
        }
        throw new AssertionError("name not visible: " + text);
    }

    private static Snapshot snapshot(SpreadSheet sheet, Cell cell, String text) {
        var name = assertInstanceOf(NameCellComponent.class,
            sheet.prepareRenderer(sheet.getCellRenderer(cell.row(), cell.column()), cell.row(), cell.column()));
        assertEquals(text, name.getText());
        return new Snapshot(name.getTextComponent().getFont(), name.getPreferredSize(),
            sheet.getRowHeight(cell.row()), sheet.getColumnModel().getColumn(cell.column()).getWidth());
    }

    private static void capture(GuiProjectWindow app, String view) throws Exception {
        app.robot().waitForIdle();
        var bounds = onEdt(() -> new Rectangle(app.window().getLocationOnScreen(), app.window().getSize()));
        var artifacts = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
        Files.createDirectories(artifacts);
        ImageIO.write(app.robot().createScreenCapture(bounds), "png",
                artifacts.resolve("japanese-font-before-" + view + ".png").toFile());
    }

    private static <T> T onEdt(java.util.concurrent.Callable<T> task) throws Exception {
        var future = new java.util.concurrent.FutureTask<>(task);
        SwingUtilities.invokeAndWait(future);
        return future.get();
    }

    private static boolean onEdtUnchecked(java.util.function.BooleanSupplier task) {
        try { return onEdt(task::getAsBoolean); }
        catch (Exception e) { throw new AssertionError(e); }
    }
}
