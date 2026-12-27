/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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

/** Physical sheet selection and locale font/geometry evidence; capture identical fixtures before and after. */
class JapaneseSheetFontGuiAcceptanceTest {
    @Test
    void physicalTaskAndResourceNameFontsAndGeometryMatchUiLocale() throws Exception {
        assumeTrue(!GraphicsEnvironment.isHeadless(), "requires a real desktop");
        String locale = Locale.getDefault().getLanguage();
        boolean windowsEnglish = Environment.isWindows() && "en".equals(locale);
        Locale processDisplay = ConfigurationFile.getProcessDisplayLocale();
        boolean englishWindowsReference = windowsEnglish && "en".equals(processDisplay.getLanguage());
        if ("true".equals(System.getenv("GUI_FONT_REFERENCE_3593")))
            assertTrue(englishWindowsReference, "the opted-in PR must run the English Windows reference, not a locale control");
        if (englishWindowsReference) {
            List<String> families = List.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
            assertTrue(families.contains("Segoe UI") && families.contains("Yu Gothic UI"),
                "the Windows English reference font families must be installed");
        }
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
            verifySelectedAndUnselected(app, tasks, taskName, "Design review", "task-sheet", windowsEnglish, englishWindowsReference, locale);
            onEdt(() -> {
                app.manager().getCurrentFrame().activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES);
                return null;
            });
            GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> app.manager().getCurrentFrame().getActiveTopView().showsResources()),
                    "resource view did not open");
            SpreadSheet resources = onEdt(() -> app.manager().getCurrentFrame().getActiveSpreadSheet());
            verifySelectedAndUnselected(app, resources, resourceName, "Engineer", "resource-sheet", windowsEnglish, englishWindowsReference, locale);
        }
    }

    private record Cell(int row, int column) {}
    private record Snapshot(Font font, Dimension preferred, int rowHeight, int columnWidth,
            SheetNameGlyphFit.Result glyphFit) {
        boolean fits(boolean windowsEnglish) {
            // The explicit English-on-Windows fallback owns a measured row height.
            // For an ordinary locale the padded preferred size can be one pixel
            // taller than the existing row even though every visible glyph fits.
            return glyphFit.fits() && (!windowsEnglish || preferred.height <= rowHeight);
        }
    }

    private static void verifySelectedAndUnselected(GuiProjectWindow app, SpreadSheet sheet, String japanese,
            String latin, String view, boolean windowsEnglish, boolean englishWindowsReference, String locale) throws Exception {
        Cell japaneseCell = onEdt(() -> nameCell(sheet, japanese));
        Cell latinCell = onEdt(() -> nameCell(sheet, latin));
        onEdt(() -> {
            sheet.clearSelection();
            sheet.scrollRectToVisible(sheet.getCellRect(japaneseCell.row(), japaneseCell.column(), true));
            return null;
        });
        assertFalse(onEdt(() -> sheet.isCellSelected(japaneseCell.row(), japaneseCell.column())));
        GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
            Snapshot state = snapshot(sheet, japaneseCell, japanese);
            return state.fits(windowsEnglish);
        }), "the visible row did not accommodate the reference text and its actual glyphs");
        capture(app, view + "-" + locale + "-unselected");
        Snapshot before = onEdt(() -> snapshot(sheet, japaneseCell, japanese));
        Snapshot latinState = onEdt(() -> snapshot(sheet, latinCell, latin));
        assertTrue(latinState.glyphFit().fits(), "Latin control glyphs must fit: " + latinState.glyphFit());
        Font latinFont = latinState.font();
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
        assertEquals(before.font(), selected.font());
        assertEquals(before.preferred(), selected.preferred());
        assertEquals(before.rowHeight(), selected.rowHeight());
        assertEquals(before.columnWidth(), selected.columnWidth());
        assertTrue(selected.fits(windowsEnglish),
            "the actual rendered Japanese text must fit in its visible row: " + selected);
        assertTrue(selected.preferred().width <= selected.columnWidth(),
            "the reference Japanese name must fit in its visible column");
        // In the affected Windows English/Segoe UI combination, a Japanese
        // cell must select Gothic explicitly, while the Latin cell stays Segoe.
        // Other locale/base-font combinations must keep the ordinary family.
        String latinFamily = latinFont.getFamily(Locale.ROOT);
        if (englishWindowsReference)
            assertEquals("Segoe UI", latinFamily, "an English Windows reference must exercise the affected Segoe UI font");
        String expected = windowsEnglish && "Segoe UI".equals(latinFamily) ? "Yu Gothic UI" : latinFamily;
        System.out.printf("JapaneseFontEvidence view=%s UI=%s processDisplay=%s EnglishWindowsReference=%s Latin=%s Japanese=%s%n",
            view, locale, ConfigurationFile.getProcessDisplayLocale(), englishWindowsReference, latinFamily,
            selected.font().getFamily(Locale.ROOT));
        assertEquals(expected, selected.font().getFamily(Locale.ROOT));
        if (windowsEnglish && "Segoe UI".equals(latinFamily))
            assertEquals(-1, selected.font().canDisplayUpTo(japanese));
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
        Font font = name.getTextComponent().getFont();
        Dimension preferred = name.getPreferredSize();
        Dimension paintSize = sheet.getCellRect(cell.row(), cell.column(), false).getSize();
        name.setSize(paintSize);
        name.doLayout();
        var label = assertInstanceOf(javax.swing.JLabel.class, name.getTextComponent());
        return new Snapshot(font, preferred, sheet.getRowHeight(cell.row()),
            sheet.getColumnModel().getColumn(cell.column()).getWidth(), SheetNameGlyphFit.measure(label, paintSize));
    }

    private static void capture(GuiProjectWindow app, String view) throws Exception {
        app.robot().waitForIdle();
        var bounds = onEdt(() -> new Rectangle(app.window().getLocationOnScreen(), app.window().getSize()));
        var artifacts = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
        Files.createDirectories(artifacts);
        ImageIO.write(app.robot().createScreenCapture(bounds), "png",
                artifacts.resolve("japanese-font-" + view + ".png").toFile());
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
