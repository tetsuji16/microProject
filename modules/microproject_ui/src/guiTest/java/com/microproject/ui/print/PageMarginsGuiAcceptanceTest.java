/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

import javax.imageio.ImageIO;
import javax.print.PrintService;
import javax.print.attribute.standard.Media;
import javax.print.attribute.standard.MediaPrintableArea;
import javax.print.attribute.standard.MediaSize;
import javax.print.attribute.standard.MediaSizeName;
import javax.swing.JFormattedTextField;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.print.FitToSettings;
import com.microproject.print.PrintSettings;
import com.microproject.print.ScaleToSettings;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #3104: page margins in the settings panel of the print preview. The frame is never shown. */
class PageMarginsGuiAcceptanceTest {

	@ParameterizedTest(name = "orientation = {0}")
	@ValueSource(ints = { PageFormat.PORTRAIT, PageFormat.LANDSCAPE, PageFormat.REVERSE_LANDSCAPE })
	void pdfStartsWithEqualMarginsAndKeepsEachEnteredValue(int orientation) throws Exception {
		check(new PDFPrintService(), true, orientation, new double[] { 5, 15, 7, 12 }, new double[] { 5, 15, 7, 12 });
	}

	@ParameterizedTest(name = "orientation = {0}")
	@ValueSource(ints = { PageFormat.PORTRAIT, PageFormat.LANDSCAPE, PageFormat.REVERSE_LANDSCAPE })
	void printerStartsWithEqualMarginsAndStopsAtItsLimit(int orientation) throws Exception {
		check(printerWithFourMillimetreLimit(), false, orientation, new double[] { 1, 15, 2, 12 }, new double[] { 4, 15, 4, 12 });
	}

	private static void check(PrintService printer, boolean pdf, int orientation, double[] entered, double[] accepted)
			throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		onEventThread(() -> {
			PrintSettings original = (PrintSettings) PrintSettingsManager.getSettings().clone();
			PrintPreviewFrame frame = null;
			try {
				PrintSettingsManager.saveSettings(settings(printer, pdf, orientation), false);
				GraphPageable document = document(pdf ? new PrintService[0] : new PrintService[] { printer }, pdf ? null : printer);
				frame = document.getPrintPreviewFrame();
				frame.pack();
				PageSetup setup = frame.pageSetup;
				List<JFormattedTextField> sides = List.of(setup.marginLeft, setup.marginRight, setup.marginTop, setup.marginBottom);
				if (pdf) capture(frame, "page-margins-" + orientation);
				double[] expected = { 10, 10, 10, 10 };
				assertMargins(expected, document, sides);
				for (int side = 0; side < sides.size(); side++) {
					expected[side] = accepted[side];
					sides.get(side).setValue(entered[side]);
					assertMargins(expected, document, sides);
				}
			} finally {
				if (frame != null) frame.dispose();
				PrintSettingsManager.saveSettings(original, false);
			}
			return null;
		});
	}

	private static void assertMargins(double[] expected, GraphPageable document, List<JFormattedTextField> sides) {
		double[] shown = sides.stream().mapToDouble(side -> ((Number) side.getValue()).doubleValue()).toArray();
		assertArrayEquals(expected, shown, 0.05, "shown " + Arrays.toString(shown));
		double[] used = document.getPageFormat().getMargins(true);
		assertArrayEquals(expected, used, 0.05, "used " + Arrays.toString(used));
	}

	static PrintSettings settings(PrintService printer, boolean pdf, int orientation) {
		ExtendedPageFormat format = new ExtendedPageFormat(MediaSizeName.ISO_A4,
				ExtendedPageFormat.getDefaultMediaPrintableArea(printer, MediaSizeName.ISO_A4, pdf));
		format.setOrientation(orientation);
		PrintSettings settings = new PrintSettings();
		settings.setPageFormat(format);
		settings.setPdfService(pdf);
		settings.setScalingSettings(new ArrayList<>(List.of(new ScaleToSettings(), new FitToSettings())));
		settings.setScalingIndex(0);
		return settings;
	}

	static GraphPageable document(PrintService[] services, PrintService defaultService) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("page-margins", undo), undo);
		project.initialize(false, false);
		for (int index = 0; index < 12; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Task " + (index + 1));
		}
		project.recalculate();
		var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineGantt", null);
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, null, null, -1, true);
		return new GraphPageable(renderer, false, false, services, defaultService);
	}

	private static PrintService printerWithFourMillimetreLimit() {
		return (PrintService) Proxy.newProxyInstance(PrintService.class.getClassLoader(),
				new Class<?>[] { PrintService.class }, (proxy, method, arguments) -> switch (method.getName()) {
					case "getName", "toString" -> "Test printer";
					case "equals" -> proxy == arguments[0];
					case "hashCode" -> System.identityHashCode(proxy);
					case "getSupportedAttributeValues" -> arguments[0] == MediaPrintableArea.class
							? new MediaPrintableArea[] { new MediaPrintableArea(4f, 4f, 202f, 289f, MediaSize.MM) }
							: new Media[] { MediaSizeName.ISO_A4 };
					default -> method.getReturnType() == boolean.class ? Boolean.FALSE : null;
				});
	}

	static void capture(PrintPreviewFrame frame, String name) throws Exception {
		captureRoot(() -> frame.getRootPane(), name);
	}

	static void captureRoot(Supplier<JRootPane> rootSupplier, String name) throws Exception {
		String directory = System.getProperty("microproject.gui.artifacts.dir");
		if (directory == null) return;
		BufferedImage image = SwingUiDispatcher.callAndWait(() -> {
			assertTrue(SwingUtilities.isEventDispatchThread(), "Print preview must be painted on the EDT");
			JRootPane root = rootSupplier.get();
			BufferedImage rendered = new BufferedImage(root.getWidth(), root.getHeight(), BufferedImage.TYPE_INT_RGB);
			Graphics2D graphics = rendered.createGraphics();
			try {
				root.printAll(graphics);
			} finally {
				graphics.dispose();
			}
			return rendered;
		});
		Path target = Path.of(directory, name + "-" + Locale.getDefault().getLanguage() + ".png");
		Files.createDirectories(target.getParent());
		ImageIO.write(image, "png", target.toFile());
	}

	static void onEventThread(Callable<Void> work) throws Exception {
		FutureTask<Void> task = new FutureTask<>(work);
		SwingUtilities.invokeAndWait(task);
		task.get();
	}
}
