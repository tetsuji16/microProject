/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.print.PageFormat;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.prefs.Preferences;

import javax.print.PrintService;
import javax.print.attribute.standard.MediaPrintableArea;
import javax.print.attribute.standard.MediaSize;
import javax.print.attribute.standard.MediaSizeName;

import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.print.FitToSettings;
import com.microproject.print.PrintSettings;
import com.microproject.print.ScaleToSettings;
import com.microproject.print.ScalingSettings;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import com.microproject.workspace.SavableToWorkspace;

class PageSetupSettingsTransactionTest {

	@Test
	void localizedPageSetupKeepsPaperAndScalingControlsAtPreferredWidth() throws Exception {
		Locale original = Locale.getDefault();
		try {
			SwingUtilities.invokeAndWait(() -> withLocalSettings(settings(1, 3, letterLandscape()), () -> {
				GraphPageable document = document();
				for (Locale locale : new Locale[] { Locale.JAPANESE, Locale.ENGLISH }) {
					Locale.setDefault(locale);
					Messages.reset();
					PageSetup setup = PageSetup.getInstance(document);
					JPanel panel = (JPanel) setup.createContentPanel(false);
					layoutAtAssignedBounds(panel);
					assertNotNull(setup.paperSize.getSelectedItem(), "paper size selection must be available for " + locale);
					for (JComponent control : List.of(setup.paperWidthLabel, setup.paperWidth,
							setup.paperHeightLabel, setup.paperHeight, setup.paperSize, setup.marginLeftLabel, setup.marginLeft,
							setup.marginRightLabel, setup.marginRight, setup.marginTopLabel, setup.marginTop,
							setup.marginBottomLabel, setup.marginBottom, setup.scaleToWidth, setup.scaleToHeight,
							setup.fitToWidth, setup.fitToHeight, setup.scaleToWidthLabel, setup.scaleToHeightLabel,
							setup.fitToWidthLabel, setup.fitToHeightLabel)) {
						assertTrue(control.getWidth() >= control.getPreferredSize().width,
								() -> "Page Setup locale=" + locale + " clips " + control.getClass().getSimpleName()
									+ " bounds=" + control.getBounds() + " preferred=" + control.getPreferredSize());
					}
				}
			}));
		} finally {
			Locale.setDefault(original);
			Messages.reset();
		}
	}

	/** Issue #3228: the preview toolbar and the check boxes keep one part and agree with each other. */
	@Test
	void theToolbarAndTheCheckBoxesAlwaysKeepOnePartAndAgree() throws Exception {
		SwingUtilities.invokeAndWait(() -> withLocalSettings(settings(1, 3, letterLandscape()), () -> {
			GraphPageable document = document();
			var params = document.getRenderer().getParams();
			params.setSupportLeftAndRightParts(true);
			PageSetup setup = PageSetup.getInstance(document);
			setup.createContentPanel(true);
			// Every step of this walk is one click: B = toolbar, C = check box; L = table, R = chart.
			for (String click : "BL BR BR CL CR CR BL CL BR CR BL BL CL BR".split(" ")) {
				boolean table = click.charAt(1) == 'L';
				if (click.charAt(0) == 'B') {
					document.setPartVisible(table,
							!(table ? params.isLeftPartVisible() : params.isRightPartVisible()));
					setup.showPartSelection();
				} else {
					(table ? setup.printSpreadSheet : setup.printGantt).doClick(0);
				}
				assertTrue(params.isLeftPartVisible() || params.isRightPartVisible(), click);
				assertEquals(params.isLeftPartVisible(), setup.printSpreadSheet.isSelected(), click);
				assertEquals(params.isRightPartVisible(), setup.printGantt.isSelected(), click);
				assertEquals(params.isLeftPartVisible(), document.isShowSpreadsheet(), click);
				assertEquals(params.isRightPartVisible(), document.isShowGantt(), click);
			}
		}));
	}

	@ParameterizedTest(name = "preview panel = {0}")
	@ValueSource(booleans = { false, true })
	void paperSelectorRetainsItsPreferredWidthWhenWiderThanTheDimensionFields(boolean previewPanel) throws Exception {
		SwingUtilities.invokeAndWait(() -> withLocalSettings(settings(1, 3, letterLandscape()), () -> {
			PageSetup setup = PageSetup.getInstance(document());
			JPanel panel = (JPanel) setup.createContentPanel(previewPanel);
			Dimension preferred = setup.paperSize.getPreferredSize();
			int formWidth = setup.paperSize.getParent().getPreferredSize().width;
			int selectorWidth = Math.max(formWidth, preferred.width) + 40;
			setup.paperSize.setPreferredSize(new Dimension(selectorWidth, preferred.height));
			// The panel has no native peer, so invalidate cached FormLayout sizes directly.
			for (Container parent = setup.paperSize.getParent(); parent != null; parent = parent.getParent())
				parent.invalidate();

			layoutAtAssignedBounds(panel);

			assertTrue(setup.paperSize.getWidth() >= selectorWidth,
					() -> "Paper selector width " + setup.paperSize.getWidth() + " is less than " + selectorWidth);
		}));
	}

	/** Issue #2943: the preview side panel must show the whole value of its scale and page-count spinners. */
	@Test
	@ResourceLock(Resources.LOCALE)
	void previewPanelSpinnersShowTheirLargestValueInLineWithTheMarginFields() throws Exception {
		Locale original = Locale.getDefault();
		var originalLookAndFeel = UIManager.getLookAndFeel();
		try {
			SwingUtilities.invokeAndWait(() -> withLocalSettings(settings(1, 3, letterLandscape()), () -> {
				FlatLafSupport.initialize();
				GraphPageable document = document();
				for (Locale locale : new Locale[] { Locale.JAPANESE, Locale.ENGLISH }) {
					Locale.setDefault(locale);
					Messages.reset();
					PageSetup setup = PageSetup.getInstance(document);
					JPanel panel = (JPanel) setup.createContentPanel(true);
					layoutAtAssignedBounds(panel);
					for (JSpinner spinner : List.of(setup.scaleToWidth, setup.scaleToHeight, setup.fitToWidth, setup.fitToHeight)) {
						var field = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
						String largest = largestText(spinner, field);
						int needed = field.getFontMetrics(field.getFont()).stringWidth(largest)
								+ field.getInsets().left + field.getInsets().right;
						assertTrue(field.getWidth() >= needed, () -> locale + " clips " + largest
								+ ": width " + field.getWidth() + " < " + needed);
						assertEquals(xIn(panel, setup.marginLeft), xIn(panel, spinner), locale + " spinner column");
						assertEquals(setup.marginLeft.getWidth(), spinner.getWidth(), locale + " spinner width");
					}
					for (JLabel label : List.of(setup.scaleToWidthLabel, setup.scaleToHeightLabel,
							setup.fitToWidthLabel, setup.fitToHeightLabel)) {
						assertEquals(xIn(panel, setup.marginRight), xIn(panel, label), locale + " label column");
						assertTrue(label.getWidth() >= label.getPreferredSize().width, locale + " clips " + label.getText());
					}
				}
			}));
		} finally {
			Locale.setDefault(original);
			Messages.reset();
			UIManager.setLookAndFeel(originalLookAndFeel);
		}
	}

	private static String largestText(JSpinner spinner, JFormattedTextField field) {
		try {
			return field.getFormatter().valueToString(((SpinnerNumberModel) spinner.getModel()).getMaximum());
		} catch (ParseException failure) {
			throw new AssertionError(failure);
		}
	}

	private static int xIn(JPanel panel, Component component) {
		return SwingUtilities.convertPoint(component.getParent(), component.getLocation(), panel).x;
	}

	@Test
	void requestedFitHeightSurvivesLayoutRefreshAndPaperChange() {
		withLocalSettings(settings(1, 3, letterLandscape()), () -> {
			GraphPageable document = document();
			PageSetup setup = PageSetup.getInstance(document);
			setup.createContentPanel(false);

			assertEquals(3, ((Number) setup.fitToHeight.getValue()).intValue());
			document.updateZoom(1, 3);
			document.update();
			org.junit.jupiter.api.Assertions.assertTrue(document.getDocumentRowCount() < 3,
					"the fixture must occupy fewer pages than the requested maximum");
			assertEquals(3, ((Number) setup.fitToHeight.getValue()).intValue(),
					"rendered page count must not replace the requested height limit");

			document.setPageFormat(a5Landscape());
			setup.updateZoom();
			document.update();

			assertEquals(3, ((Number) setup.fitToHeight.getValue()).intValue(),
					"a paper change must continue to use the original requested height limit");
			assertEquals(1, document.getDocumentColCount());
			org.junit.jupiter.api.Assertions.assertTrue(document.getDocumentRowCount() <= 3,
					"the drawing must remain within the requested page grid");
		});
	}

	@Test
	void cancelRestoresPreviewAndLeavesThePrintSettingsUsedByTheNextDocumentUntouched() {
		PrintSettings before = settings(1, 3, letterLandscape());
		withLocalSettings(before, () -> {
			GraphPageable document = document();
			PageSetup setup = PageSetup.getInstance(document);
			setup.createContentPanel(false);
			double originalZoomX = document.getTotalZoomX();
			double originalZoomY = document.getTotalZoomY();

			setRequestedLimits(setup, 2, 4);
			document.setPageFormat(a5Landscape());
			document.updateZoom(2, 4);
			document.setScaleToSelected(true);
			setup.cancelDialogChanges();

			assertSame(before, PrintSettingsManager.getSettings(),
					"Cancel must not replace local settings used by a new print document");
			assertEquals(MediaSizeName.NA_LETTER, document.getPageFormat().getSizeName());
			assertEquals(originalZoomX, document.getTotalZoomX(), 1e-9);
			assertEquals(originalZoomY, document.getTotalZoomY(), 1e-9);
			assertFalse(document.isScaleToSelected());

			GraphPageable nextPrint = document();
			assertEquals(MediaSizeName.NA_LETTER, nextPrint.getPageFormat().getSizeName());
			assertEquals(3, nextPrint.getFitToSettings().getRows());
		});
	}

	@Test
	void acceptedSettingsAreReadByANewPrintDocument() {
		withLocalSettings(settings(1, 3, letterLandscape()), () -> {
			GraphPageable preview = document();
			PageSetup setup = PageSetup.getInstance(preview);
			setup.createContentPanel(false);
			setRequestedLimits(setup, 2, 4);
			preview.setPageFormat(a5Landscape());
			setup.updateZoom();
			preview.update();
			setup.saveDialogSettings(); // The PageSetupDialog OK path.

			GraphPageable print = document();
			assertEquals(MediaSizeName.ISO_A5, print.getPageFormat().getSizeName());
			assertEquals(2, print.getFitToSettings().getColumns());
			assertEquals(4, print.getFitToSettings().getRows());
			assertFalse(print.isScaleToSelected());
			assertEquals(preview.getPrintService().getName(), print.getPrintService().getName());
			assertEquals(preview.getTotalZoomX(), print.getTotalZoomX(), 1e-9);
			assertEquals(preview.getTotalZoomY(), print.getTotalZoomY(), 1e-9);
		});
	}

	@Test
	void makeDefaultPersistsPageSetupWhileOkOnlyAffectsTheCurrentSession() throws Exception {
		Preferences preferences = Preferences.userNodeForPackage(PrintSettings.class);
		byte[] before = preferences.getByteArray("printSettings", null);
		PrintSettings cacheBefore = PrintSettingsManager.tmpLocalSettings;
		try {
			SwingUtilities.invokeAndWait(() -> {
				PrintSettingsManager.saveSettings(settings(1, 3, letterLandscape()), true);
				byte[] oldDefault = preferences.getByteArray("printSettings", null);
				GraphPageable preview = document();
				PageSetup dialog = PageSetup.getInstance(preview);
				dialog.createContentPanel(false);
				setRequestedLimits(dialog, 2, 4);
				preview.setPageFormat(a5Landscape());
				dialog.saveDialogSettings();
				assertEquals(MediaSizeName.ISO_A5, document().getPageFormat().getSizeName());
				org.junit.jupiter.api.Assertions.assertArrayEquals(oldDefault,
						preferences.getByteArray("printSettings", null), "OK is session only");

				GraphPageable standalonePreview = document();
				PageSetup sidebar = PageSetup.getInstance(standalonePreview);
				sidebar.createContentPanel(true);
				sidebar.saveSettings.doClick();
				PrintSettingsManager.tmpLocalSettings = null; // force the same disk-read route as a fresh process

				GraphPageable next = document();
				assertEquals(MediaSizeName.ISO_A5, next.getPageFormat().getSizeName());
				assertEquals(2, next.getFitToSettings().getColumns());
				assertEquals(4, next.getFitToSettings().getRows());
			});
		} finally {
			if (before == null) preferences.remove("printSettings");
			else preferences.putByteArray("printSettings", before);
			PrintSettingsManager.tmpLocalSettings = cacheBefore;
		}
	}

	@Test
	void restoredLegacyWorkspacePrintPayloadDoesNotBecomeAProjectOverride() throws Exception {
		boolean wasClientSide = Environment.isClientSide();
		try {
			Environment.setClientSide(true);
			SwingUtilities.invokeAndWait(() -> withLocalSettings(settings(2, 4, a5Landscape()), () -> {
				try {
					Project project = project();
					Project.Workspace workspace = project.new Workspace();
					var print = Project.Workspace.class.getDeclaredField("printSettings");
					print.setAccessible(true);
					var aliases = Project.Workspace.class.getDeclaredField("fieldAliasMap");
					aliases.setAccessible(true);
					aliases.set(workspace, null); // leave the application's field aliases alone
					PrintSettings archived = settings(1, 3, letterLandscape());
					print.set(workspace, archived);
					project.restoreWorkspace(workspace, SavableToWorkspace.PERSIST);

					GraphPageable preview = document(project);
					assertEquals(MediaSizeName.ISO_A5, preview.getPageFormat().getSizeName());
					assertEquals(2, preview.getFitToSettings().getColumns());
					assertEquals(4, preview.getFitToSettings().getRows());
					assertSame(archived, print.get(project.createWorkspace(SavableToWorkspace.PERSIST)),
						"legacy workspace export must keep the original opaque payload");
				} catch (ReflectiveOperationException failure) {
					throw new AssertionError(failure);
				}
			}));
		} finally {
			Environment.setClientSide(wasClientSide);
		}
	}

	private static void layoutAtAssignedBounds(JPanel panel) {
		panel.setSize(panel.getPreferredSize());
		layoutDescendants(panel);
	}

	private static void layoutDescendants(Container parent) {
		parent.doLayout();
		for (Component child : parent.getComponents())
			if (child instanceof Container nested)
				layoutDescendants(nested);
	}

	private static void withLocalSettings(PrintSettings settings, Runnable test) {
		PrintSettings original = (PrintSettings) PrintSettingsManager.getSettings().clone();
		try {
			PrintSettingsManager.saveSettings(settings, false);
			test.run();
		} finally {
			PrintSettingsManager.saveSettings(original, false);
		}
	}

	private static void setRequestedLimits(PageSetup setup, int columns, int rows) {
		setup.beginUpdate();
		setup.fitToWidth.setValue(columns);
		setup.fitToHeight.setValue(rows);
		setup.endUpdate();
	}

	private static PrintSettings settings(int columns, int rows, ExtendedPageFormat pageFormat) {
		PrintSettings settings = new PrintSettings();
		settings.setPageFormat(pageFormat);
		settings.setPdfService(true);
		ArrayList<ScalingSettings> scales = new ArrayList<>(List.of(new ScaleToSettings(), fitTo(columns, rows)));
		settings.setScalingSettings(scales);
		settings.setScalingIndex(1);
		return settings;
	}

	private static FitToSettings fitTo(int columns, int rows) {
		FitToSettings fit = new FitToSettings();
		fit.setColumns(columns);
		fit.setRows(rows);
		return fit;
	}

	private static ExtendedPageFormat letterLandscape() {
		ExtendedPageFormat format = new ExtendedPageFormat(MediaSizeName.NA_LETTER,
				new MediaPrintableArea(10f, 10f, 195.9f, 259.4f, MediaSize.MM));
		format.setOrientation(PageFormat.LANDSCAPE);
		return format;
	}

	private static ExtendedPageFormat a5Landscape() {
		ExtendedPageFormat format = new ExtendedPageFormat(MediaSizeName.ISO_A5,
				new MediaPrintableArea(8f, 8f, 132f, 194f, MediaSize.MM));
		format.setOrientation(PageFormat.LANDSCAPE);
		return format;
	}

	private static GraphPageable document() {
		return document(project());
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("page-setup", undo), undo);
		project.initialize(false, false);
		for (int index = 0; index < 12; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Page setup task " + index);
		}
		project.recalculate();
		return project;
	}

	private static GraphPageable document(Project project) {
		var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineGantt", null);
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, null, null, -1, true);
		return new GraphPageable(renderer, false, false, new PrintService[0], null);
	}
}
