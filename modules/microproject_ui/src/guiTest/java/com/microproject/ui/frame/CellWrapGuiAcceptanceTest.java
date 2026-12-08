/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.InputEvent;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Window;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.Field;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.PrintDocumentFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetParamsImpl;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Physical Wrap Text ribbon journey and Gantt/table geometry integration (#1287). */
class CellWrapGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousRibbonUi;
	private boolean previousNewLook;
	private RibbonDisplayMode previousRibbonDisplayMode;

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window owned : Window.getWindows())
				if (owned instanceof JDialog dialog && dialog.isShowing()) dialog.dispose();
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
		});
		Environment.setRibbonUI(previousRibbonUi);
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void wrapTextHasOneUndoAndRoundTripsWithIndependentPrintGeometry() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop");
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		Project project = project();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"the project window did not become visible");
		DocumentFrame doc = onEdt(manager::getCurrentFrame);
		SpreadSheet sheet = onEdt(doc::getTopSpreadSheet);
		int name = onEdt(() -> {
			for (int c=0; c<sheet.getColumnCount(); c++)
				if (sheet.getColumnModel().getColumn(c).getIdentifier() instanceof Field field
						&& "Field.name".equals(field.getId())) return c;
			throw new AssertionError("No Name column");
		});
		SwingUtilities.invokeAndWait(() -> {
			var column = sheet.getColumnModel().getColumn(name);
			column.setPreferredWidth(155);
			column.setWidth(155);
		});
		int base = onEdt(() -> sheet.getRowHeight(0));
		assertFalse(onEdt(() -> sheet.isColumnCellWrap("Field.name")));
		click(robot, onEdt(() -> screenCell(sheet, name)));
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		AbstractButton format = GuiAcceptanceSupport.findShowingButtonByText(window,
			menu.getString("GanttChartFormat.contextualTitle"));
		click(robot, screenBounds(format));
		GuiAcceptanceSupport.await(() -> onEdt(format::isSelected), "Gantt Format did not open");
		clickCommand(robot, "RibbonWrapText");
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap("Field.name")
				&& sheet.getRowHeight(0) > base), "Wrap Text did not grow the task row");
		assertTrue(renderedTextInkHeight(robot, onEdt(() -> screenCell(sheet, name))) >= 20,
			"physical Name cell must paint multiple text lines, not merely grow vertically");
		assertEquals(onEdt(() -> sheet.getCellRect(1, name, true).y),
			onEdt(() -> doc.getGanttView().getGantt().getRowHeights().yOf(1)));
		var gantt = onEdt(() -> doc.getGanttView().getGantt());
		var taskNode = onEdt(() -> gantt.getCache().getVisibleNodes().getElementAt(1));
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			int x = (int) gantt.getCoord().toX(taskNode.getStart() + (taskNode.getEnd() - taskNode.getStart()) / 2);
			int rowCenter = sheet.getCellRect(1, name, true).y + sheet.getRowHeight(1) / 2;
			double y = ((com.microproject.ui.view.gantt.GanttUI)gantt.getUI()).getBarY(1) + taskNode.getGanttShapeOffset() + taskNode.getGanttShapeHeight() / 2;
			var hit = gantt.getUI().getNodeAt(x, y);
			return Math.abs(y - rowCenter) < 12 && gantt.getVisibleRect().contains(x, (int)y)
					&& hit != null && hit.getObject() == taskNode;
		}), "the bar must paint and hit-test at the center of its expanded table row");
		var printBefore = onEdt(() -> printSnapshot(doc));
		assertTrue(printBefore.firstHeight() > base, "offline print must measure the wrapped text");
		assertTrue(printBefore.pages() > 1, "the print fixture must span multiple sheets");
		assertTrue(printBefore.pageTwoTextPixels() > 100, "page 2 must paint populated cells below its repeated header");
		SwingUtilities.invokeAndWait(() -> sheet.scrollRectToVisible(sheet.getCellRect(48, name, true)));
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.getRowHeight(48) > base),
			"wrapping must measure rows reached by scrolling");
		assertEquals(printBefore, onEdt(() -> printSnapshot(doc)),
			"detached print page ranges and rendered table pixels must not depend on the live viewport");
		SwingUtilities.invokeAndWait(() -> sheet.scrollRectToVisible(sheet.getCellRect(0, name, true)));
		click(robot, onEdt(() -> screenCell(sheet, name)));
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !sheet.isColumnCellWrap("Field.name")
				&& sheet.getRowHeight(0) == base), "one Undo must remove only the text growth");
		clickCommand(robot, "RibbonWrapText");
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap("Field.name")), "second toggle did not wrap");
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, bytes));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		var fields = reopened.getFieldArray();
		assertTrue(java.util.stream.IntStream.range(1, fields.size()).anyMatch(i ->
			"Field.name".equals(fields.get(i).getId()) && fields.isCellWrap(i)));
		var artifacts = java.nio.file.Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		java.nio.file.Files.createDirectories(artifacts);
		var bounds = onEdt(() -> new Rectangle(window.getLocationOnScreen(), window.getSize()));
		javax.imageio.ImageIO.write(robot.createScreenCapture(bounds), "png",
			artifacts.resolve("cell-wrap-" + Locale.getDefault().toLanguageTag() + ".png").toFile());
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.CONTEXT_MENU)
	void taskUsageHeaderWrapKeepsBothDistributionRowsInTheSameGroup() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop");
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		showProject(project());
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		DocumentFrame doc = onEdt(manager::getCurrentFrame);
		SwingUtilities.invokeAndWait(() -> assertTrue(doc.activateView(MenuActionConstants.ACTION_TASK_USAGE_DETAIL)));
		var usage = onEdt(doc::getTaskUsageDetailView);
		var sheet = onEdt(usage::getSpreadSheet);
		var time = onEdt(usage::getTimeSpreadSheet);
		SwingUtilities.invokeAndWait(() -> {
			var model = (com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetModel) time.getModel();
			if (model.getRowMultiple() < 2) usage.addDetailFields(java.util.List.of(usage.getAvailableDetailFields().getFirst()));
		});
		int multiple = onEdt(() -> ((com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetModel)
			time.getModel()).getRowMultiple());
		assertTrue(multiple >= 2);
		int nameColumn = onEdt(() -> {
			for (int c=0; c<sheet.getColumnCount(); c++)
				if (sheet.getColumnModel().getColumn(c).getIdentifier() instanceof Field field && field.isNameField())
					return c;
			throw new AssertionError("Missing Usage name column");
		});
		String fieldId = onEdt(() -> ((Field)sheet.getColumnModel().getColumn(nameColumn).getIdentifier()).getId());
		SwingUtilities.invokeAndWait(() -> {
			var column = sheet.getColumnModel().getColumn(nameColumn);
			column.setPreferredWidth(145);
			column.setWidth(145);
			// Task Usage's default table starts with cost fields. Bring Name onscreen.
			sheet.scrollRectToVisible(sheet.getCellRect(0, nameColumn, true));
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			var column = sheet.getTableHeader().getHeaderRect(nameColumn);
			return sheet.getTableHeader().isShowing() && sheet.getTableHeader().getVisibleRect()
					.contains(column.x + column.width / 2, column.height / 2);
		}), "the actual Name column heading must be in the Task Usage viewport");
		Point header = onEdt(() -> {
			var bounds = sheet.getTableHeader().getHeaderRect(nameColumn);
			Point point = sheet.getTableHeader().getLocationOnScreen();
			point.translate(bounds.x + bounds.width / 2, bounds.height / 2);
			return point;
		});
		robot.mouseMove(header.x, header.y);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		String text = com.microproject.i18n.Messages.getString("SpreadSheetColumnMenu.CellWrap");
		try {
			GuiAcceptanceSupport.await(() -> onEdt(() -> showingPopupCheckBox(text) != null),
				"the Usage name heading did not offer Wrap Text");
		} catch (AssertionError failure) {
			var artifacts = java.nio.file.Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
			java.nio.file.Files.createDirectories(artifacts);
			var bounds = onEdt(() -> new Rectangle(window.getLocationOnScreen(), window.getSize()));
			javax.imageio.ImageIO.write(robot.createScreenCapture(bounds), "png", artifacts.resolve("usage-popup-failure.png").toFile());
			throw failure;
		}
		click(robot, screenBounds(onEdt(() -> showingPopupCheckBox(text))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap(fieldId)
				&& time.hasMeasuredRowHeights()), "Task Usage vertical wrapping was not synchronized");

		SwingUtilities.invokeAndWait(() -> {
			assertEquals(time.getRowHeight(), time.getRowHeight(0), "first detail row retains its baseline");
			assertTrue(time.getRowHeight(multiple - 1) > time.getRowHeight(), "last detail row absorbs the extra height");
			assertEquals(sheet.getCellRect(1, nameColumn, true).y, time.getCellRect(multiple, 0, true).y);
			int bottom = time.getCellRect(multiple, 0, true).y - 1;
			assertEquals(multiple - 1, time.rowAtPoint(new Point(1, bottom)), "additional space belongs to the last detail row");
		});
		var artifacts = java.nio.file.Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		java.nio.file.Files.createDirectories(artifacts);
		var bounds = onEdt(() -> new Rectangle(window.getLocationOnScreen(), window.getSize()));
		javax.imageio.ImageIO.write(robot.createScreenCapture(bounds), "png",
			artifacts.resolve("cell-wrap-usage-" + Locale.getDefault().toLanguageTag() + ".png").toFile());
	}

	private static JCheckBoxMenuItem showingPopupCheckBox(String text) {
		for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
			if (element instanceof JPopupMenu popup && popup.isShowing())
				for (var child : popup.getComponents())
					if (child instanceof JCheckBoxMenuItem item && text.equals(item.getText())) return item;
		return null;
	}

	private static int renderedTextInkHeight(Robot robot, Rectangle cell) {
		Rectangle interior = new Rectangle(cell.x + 17, cell.y + 3, cell.width - 21, cell.height - 6);
		BufferedImage image = robot.createScreenCapture(interior);
		int first = -1, last = -1;
		for (int y = 0; y < image.getHeight(); y++) {
			int ink = 0;
			for (int x = 0; x < image.getWidth(); x++) {
				int rgb = image.getRGB(x, y);
				if ((rgb & 0xffffff) < 0x646464) ink++;
			}
			if (ink >= 3) {
				if (first == -1) first = y;
				last = y;
			}
		}
		return first == -1 ? 0 : last - first + 1;
	}

	private static Rectangle screenCell(SpreadSheet sheet, int column) {
		Rectangle cell = sheet.getCellRect(0, column, true);
		Point screen = sheet.getLocationOnScreen();
		cell.translate(screen.x, screen.y);
		return cell;
	}

	private record PrintSnapshot(Rectangle bounds, int firstHeight, int pages, int pageTwoStart,
			int pageOneRaster, int pageTwoRaster, long pageTwoTextPixels, int chartRaster) { }

	private static PrintSnapshot printSnapshot(DocumentFrame doc) {
		GraphPageable document = PrintDocumentFactory.getInstance().createDocument(doc, false, true,
			new javax.print.PrintService[0], null);
		var renderer = document.getRenderer();
		var params = (SpreadSheetParamsImpl) renderer.getParams();
		params.setRightPartVisible(false);
		params.setPrintBounds(new Rectangle(0, 0, 680, 430));
		var printCopy = renderer.createSafePrintCopy();
		var copiedParams = (SpreadSheetParamsImpl) printCopy.getParams();
		assertNotSame(params.getRowHeights(), copiedParams.getRowHeights(), "print workers own their height indexes");
		assertNotSame(params.getColumnModel(), copiedParams.getColumnModel(), "print workers own their cell renderers");
		assertTrue(copiedParams.getRowHeights().hasAutomaticHeights());
		int[][] raster = new int[2][];
		for (int page = 0; page < 2; page++) {
			BufferedImage image = new BufferedImage(680, 430, BufferedImage.TYPE_INT_RGB);
			var graphics = image.createGraphics();
			try {
				graphics.setColor(java.awt.Color.WHITE);
				graphics.fillRect(0, 0, 680, 430);
				renderer.paint(graphics, page, 0);
			} finally {
				graphics.dispose();
			}
			raster[page] = image.getRGB(20, 90, 480, 120, null, 0, 480);
		}
		BufferedImage secondCopy = new BufferedImage(680, 430, BufferedImage.TYPE_INT_RGB);
		var copyGraphics = secondCopy.createGraphics();
		try {
			copyGraphics.setColor(java.awt.Color.WHITE);
			copyGraphics.fillRect(0, 0, 680, 430);
			printCopy.paint(copyGraphics, 1, 0);
		} finally {
			copyGraphics.dispose();
		}
		assertArrayEquals(raster[1], secondCopy.getRGB(20, 90, 480, 120, null, 0, 480),
			"the safe-print worker copy must preserve the deterministic second page");
		long textPixels = Arrays.stream(raster[1]).filter(rgb -> (rgb & 0xFFFFFF) < 0x555555).count();
		Rectangle tableBounds = params.getDrawingBounds();
		int firstHeight = params.getRowHeights().heightOf(0);
		int pageCount = params.getPrintRows();
		int pageTwoStart = params.getRowPageInfo(1).getStart();
		params.setLeftPartVisible(false);
		params.setRightPartVisible(true);
		BufferedImage chart = new BufferedImage(680, 430, BufferedImage.TYPE_INT_RGB);
		var graphics = chart.createGraphics();
		try {
			graphics.setClip(0, 0, chart.getWidth(), chart.getHeight());
			renderer.paint(graphics, 0, 0);
		} finally {
			graphics.dispose();
		}
		var dependencies = params.getCache().getVisibleDependencies().getIterator();
		assertTrue(dependencies.hasNext(), "the detached chart fixture has a link");
		var link = (com.microproject.ui.view.model.cache.GraphicDependency) dependencies.next();
		var path = link.getPath().getPathIterator(null);
		double[] xy = new double[6];
		assertFalse(path.isDone(), "offline painting must route the link");
		path.currentSegment(xy);
		int barOffset = params.getConfiguration().getGanttBarYOffset() + params.getConfiguration().getGanttBarHeight() / 2;
		assertEquals(params.getRowHeights().contentYOf(0) + barOffset, xy[1], 0.1);
		while (!path.isDone()) {
			path.currentSegment(xy);
			path.next();
		}
		assertEquals(params.getRowHeights().contentYOf(1) + barOffset, xy[1], 0.1);
		return new PrintSnapshot(tableBounds, firstHeight, pageCount, pageTwoStart,
			Arrays.hashCode(raster[0]), Arrays.hashCode(raster[1]), textPixels,
			Arrays.hashCode(chart.getRGB(0, 0, 680, 430, null, 0, 680)));
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - wrap text acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			RibbonController ribbon = findRibbonController(window);
			if (ribbon == null) throw new AssertionError("application ribbon controller was not installed");
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			manager.addProjectFrame(project);
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.setSize(1280, 760);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(false);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
		});
	}

	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("cell-wrap", undo), undo);
		project.initialize(false, false);
		NormalTask first = null;
		for (int index = 0; index < 55; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName(Locale.getDefault().getLanguage().equals("ja")
				? "計画を確認し、長いタスク名を指定した列幅で複数行に折り返して表示する作業 " + index
				: "Verify the full task name is wrapped across several lines in a moderately narrow column " + index);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay() * 4);
			if (index == 0) first = task;
			if (index == 1) DependencyService.getInstance().newDependency(first, task, DependencyType.SS, 0L, project);
		}
		project.recalculate();
		return project;
	}

	private void clickCommand(Robot robot, String commandId) throws Exception {
		AbstractButton button = RibbonGuiSupport.findVisibleOrExpand(robot, window, commandId);
		click(robot, screenBounds(button));
	}

	private static RibbonController findRibbonController(Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof RibbonController ribbon) return ribbon;
			if (component instanceof Container child) {
				RibbonController found = findRibbonController(child);
				if (found != null) return found;
			}
		}
		return null;
	}
}
