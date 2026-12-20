/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.JFrame;
import javax.swing.JDialog;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.field.Field;
import com.microproject.ui.dialog.CriticalChainStatusDialogBox;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.view.configuration.BarStyles;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.schedule.ConstraintType;
import com.microproject.options.CalendarOption;
import com.microproject.node.Node;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;

/** Robot acceptance coverage for the checked-in CCPM sample's visible progress state. */
class CcpmSampleProgressGuiAcceptanceTest {
	private JFrame frame;
	private Gantt gantt;
	private SpreadSheet sheet;
	private Project project;
	private final Map<String, Integer> taskRows = new LinkedHashMap<>();
	private int durationColumn;
	private int percentCompleteColumn;
	private DialogObserver observer;
	private boolean restoreThemeAfterTest;
	private boolean previousDarkTheme;

	@AfterEach
	void closeWindows() throws Exception {
		if (observer != null) observer.close();
		for (Window window : Window.getWindows()) {
			if (window instanceof CriticalChainStatusDialogBox && window.isDisplayable()) {
				SwingUtilities.invokeAndWait(window::dispose);
			}
		}
		if (frame != null) SwingUtilities.invokeAndWait(() -> { frame.dispose(); frame = null; });
		if (gantt != null) { gantt.cleanUp(); gantt = null; }
		if (restoreThemeAfterTest) {
			if (previousDarkTheme) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
			restoreThemeAfterTest = false;
		}
	}

	@Test
	void mixedProgressSampleRendersInGanttAndCcpmStatusDialogs() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		FlatLafSupport.ensureInitialized();
		previousDarkTheme = !MicroProjectTheme.tokens().appBackground().equals(MicroProjectThemeTokens.light().appBackground());
		restoreThemeAfterTest = true;
		Project project = loadSample();
		showGantt(project);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		GuiAcceptanceSupport.await(() -> frame.isShowing() && gantt.isShowing(), "sample Gantt window did not become visible");
		assertTrue(hasRenderedGanttNode(), "the sample Gantt must render task bars");
		capture(robot, frame, "ccpm-sample-progress-gantt.png");

		// The checked-in sample begins at a realistic mixed-progress checkpoint.
		// Rewind it through the visible tracking sheet for this new-project scenario.
		setAllLeafTaskProgressThroughVisibleSpreadsheet(robot, 0D);
		assertEquals(0D, project.getPercentComplete(), 0.00001D);

		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		assertNotNull(service.findBaseline(project), "CCPM apply must establish a baseline before opening status dialogs");
		MicroProjectTheme.installDark();
		showAndCapture(robot, project, CriticalChainStatusDialogBox.Surface.NETWORK,
			CriticalChainGraphPanel.class, "ccpm-sample-progress-network.png");
		showBufferTransitionScenario(robot, project, service);
	}

	@Test
	void robotRetractsSelectedObservationAndRestoresItWithUndoRedo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Project fixture = loadSample();
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(fixture);
		settings.setEnabled(true);
		service.apply(fixture, null, settings);
		this.project = fixture;
		var historyBeforeOpen = fixture.findTransientDocumentState(CriticalChainBufferHistory.class);
		var originalPoints = historyBeforeOpen == null ? java.util.List.of() : historyBeforeOpen.points();
		var dirtyBeforeOpen = fixture.captureDirtyState();
		observer = new DialogObserver(); observer.open();
		SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(null, fixture,
			CriticalChainStatusDialogBox.Surface.BUFFER_STATUS));
		CriticalChainStatusDialogBox dialog = observer.awaitDialog();
		GuiAcceptanceSupport.await(dialog::isActive, "CCPM buffer dialog did not become active");
		SwingUtilities.invokeAndWait(() -> { dialog.setAlwaysOnTop(true); dialog.toFront(); dialog.requestFocus(); });
		GuiAcceptanceSupport.await(() -> visibleComponentExists(dialog, CriticalChainBufferChartPanel.class), "CCPM buffer chart did not render");
		CriticalChainBufferChartPanel chart = findComponent(dialog, CriticalChainBufferChartPanel.class);
		assertNotNull(chart);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		var viewed = fixture.findTransientDocumentState(CriticalChainBufferHistory.class);
		assertEquals(historyBeforeOpen, viewed, "viewing must not allocate a history");
		assertEquals(originalPoints, viewed == null ? java.util.List.of() : viewed.points());
		assertEquals(dirtyBeforeOpen, fixture.captureDirtyState());
		assertEquals(originalPoints, reopenedPoints(fixture), "Save As after preview must not persist a tentative point");
		recordCurrent(robot, dialog, fixture);
		CriticalChainBufferHistory history = fixture.findTransientDocumentState(CriticalChainBufferHistory.class);
		assertTrue(chart.activeObservationCount() > 0, "the dialog must contain an active observation");
		CriticalChainBufferHistory.Point point = history.points().getLast();
		assertEquals(history.points(), reopenedPoints(fixture),
			"Save As after recording must preserve the exact stored observations, including their IDs");
		// A second observer recorded the same values. Both IDs share one marker.
		var earlier = new CriticalChainBufferHistory.Point(point.observedAt().minusNanos(1),
			"other", "other", point.progressPercent(), point.consumptionPercent(), point.zone(), point.baselineId());
		SwingUtilities.invokeAndWait(() -> {
			history.add(earlier);
			chart.reloadHistory();
		});
		int before = chart.activeObservationCount();
		Rectangle marker = new Rectangle();
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Point center = chart.screenPointForObservation(point.observationId());
			if (center == null) throw new AssertionError("observation marker is not physically visible");
			marker.setBounds(center.x - 5, center.y - 5, 10, 10);
		});
		robot.waitForIdle();
		robot.mouseMove(marker.x + 5, marker.y + 5); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> {
			AbstractButton button = findButton(dialog, UsabilityStrings.text("ccpm.retractObservation"));
			return button != null && button.isEnabled();
		}, "retraction command did not enable after physical point selection: selected="
			+ (chart.selectedPoint() == null ? "null" : chart.selectedPoint().observationId())
			+ ", enabled=" + findButton(dialog, UsabilityStrings.text("ccpm.retractObservation")).isEnabled()
			+ ", edt=" + SwingUtilities.isEventDispatchThread());
		GuiAcceptanceSupport.await(() -> chart.isFocusOwner() && point.equals(chart.selectedPoint()),
			"marker click must focus the chart and select the most recent observation");
		robot.keyPress(KeyEvent.VK_LEFT); robot.keyRelease(KeyEvent.VK_LEFT);
		GuiAcceptanceSupport.await(() -> earlier.equals(chart.selectedPoint()), "Left did not select the overlapping observation");
		robot.keyPress(KeyEvent.VK_RIGHT); robot.keyRelease(KeyEvent.VK_RIGHT);
		GuiAcceptanceSupport.await(() -> point.equals(chart.selectedPoint()), "Right did not restore the latest observation");
		assertEquals(before, history.points().size());
		assertTrue(history.retractions().isEmpty());
		AbstractButton retract = findButton(dialog, UsabilityStrings.text("ccpm.retractObservation"));
		Rectangle retractBounds = onScreen(retract);
		robot.mouseMove(retractBounds.x + retractBounds.width / 2, retractBounds.y + retractBounds.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		JDialog confirmation = awaitConfirmation();
		JTextField reason = findComponent(confirmation, JTextField.class);
		assertNotNull(reason, "confirmation must expose a reason field");
		Rectangle reasonBounds = onScreen(reason);
		robot.mouseMove(reasonBounds.x + 10, reasonBounds.y + reasonBounds.height / 2); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		typeAscii(robot, "accidental plot");
		AbstractButton ok = findConfirmationButton(confirmation);
		assertNotNull(ok, "confirmation must expose an OK action");
		Rectangle okBounds = onScreen(ok);
		robot.mouseMove(okBounds.x + okBounds.width / 2, okBounds.y + okBounds.height / 2); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> chart.activeObservationCount() == before - 1 && history.retractions().size() == 1,
			"physical retraction did not remove the active point and add its audit record");
		assertEquals(point.observationId(), history.retractions().getFirst().observationId());
		robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(KeyEvent.VK_Z); robot.keyRelease(KeyEvent.VK_Z); robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> chart.activeObservationCount() == before && history.retractions().isEmpty(), "Ctrl+Z did not restore the observation");
		robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(KeyEvent.VK_Y); robot.keyRelease(KeyEvent.VK_Y); robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> chart.activeObservationCount() == before - 1 && history.retractions().size() == 1, "Ctrl+Y did not re-apply the retraction");
		robot.keyPress(KeyEvent.VK_ESCAPE); robot.keyRelease(KeyEvent.VK_ESCAPE);
	}

	private void showGantt(Project project) throws Exception {
		this.project = project;
		SwingUtilities.invokeAndWait(() -> {
			sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "ccpm-sample-progress", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.summary", true);
			for (var iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
				Task task = (Task) iterator.next();
				if (!task.isSummary()) {
					Node node = (Node) cache.getModel().search(task);
					taskRows.put(task.getName(), ((SpreadSheetModel) sheet.getModel()).findGraphicNodeRow(cache.getGraphicNode(node)));
				}
			}
			durationColumn = findColumn(sheet, "Field.duration");
			percentCompleteColumn = findColumn(sheet, "Field.percentComplete");
			gantt = new Gantt(project, "Gantt");
			gantt.setCache(cache);
			gantt.setCoord(new CoordinatesConverter(project));
			gantt.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "standard"));
			frame = new JFrame("microProject — CCPM 標準システム導入");
			JComponent root = frame.getRootPane();
			root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "EditField");
			ActionMap actions = root.getActionMap();
			actions.put("EditField", new AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) { sheet.editActiveCell(); }
			});
			JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(sheet), new JScrollPane(gantt));
			split.setResizeWeight(0.46);
			frame.add(split);
			frame.setPreferredSize(new Dimension(1180, 640));
			frame.pack();
			frame.setLocationByPlatform(true);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
			gantt.updateSize();
		});
	}

	private void showAndCapture(Robot robot, Project project, CriticalChainStatusDialogBox.Surface surface,
		Class<? extends Component> expected, String artifact) throws Exception {
		observer = new DialogObserver();
		observer.open();
		SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(frame, project, surface));
		CriticalChainStatusDialogBox dialog = observer.awaitDialog();
		GuiAcceptanceSupport.await(() -> visibleComponentExists(dialog, expected), "CCPM dialog did not render " + expected.getSimpleName());
		SwingUtilities.invokeAndWait(() -> {
			dialog.setAlwaysOnTop(true);
			dialog.toFront();
			dialog.requestFocus();
		});
		robot.waitForIdle();
		capture(robot, dialog, artifact);
		if (expected == CriticalChainGraphPanel.class) assertDarkGraphColors(robot, dialog);
		clickClose(robot, dialog);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "CCPM dialog did not close after the Robot click");
		observer.close();
		observer = null;
	}

	private static void assertDarkGraphColors(Robot robot, Window dialog) throws Exception {
		CriticalChainGraphPanel panel = findComponent(dialog, CriticalChainGraphPanel.class);
		assertNotNull(panel, "Critical Chain Network panel is missing");
		GuiAcceptanceSupport.await(() -> panel.isShowing()
			&& panel.getBackground().equals(MicroProjectTheme.tokens().tableBackground()),
			"Critical Chain Network must show the active dark canvas token");
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		Rectangle panelBounds = new Rectangle();
		SwingUtilities.invokeAndWait(() -> {
			Point location = panel.getLocationOnScreen();
			Rectangle visible = panel.getVisibleRect();
			panelBounds.setBounds(location.x + visible.x, location.y + visible.y, visible.width, visible.height);
		});
		Rectangle captureBounds = panelBounds.intersection(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
		assertTrue(captureBounds.width > 0 && captureBounds.height > 0, "Critical Chain Network canvas must be physically visible on screen");
		BufferedImage image = robot.createScreenCapture(captureBounds);
		Path artifacts = Path.of("build", "reports", "guiTest-artifacts");
		Files.createDirectories(artifacts);
		ImageIO.write(image, "png", artifacts.resolve("issue-945-critical-chain-network-dark.png").toFile());
		System.out.println("CCPM dark physical diagnostic: panel=" + panelBounds + ", capture=" + captureBounds
			+ ", panelBackground=" + colorHex(panel.getBackground()) + ", tokenBackground=" + colorHex(tokens.tableBackground())
			+ ", appBackground=" + colorHex(tokens.appBackground()) + ", labelForeground=" + colorHex(tokens.labelForeground())
			+ ", opaque=" + panel.isOpaque() + ", activeDialog=" + dialog.isActive()
			+ ", exactLabelPixel=" + containsColor(image, tokens.labelForeground())
			+ ", nearLabelPixels=" + countColorNear(image, tokens.labelForeground(), 48));
		assertTrue(countColorNear(image, tokens.labelForeground(), 48) >= 5,
			"visible Critical Chain Network text must render near the active readable foreground token");
		assertTrue(containsColor(image, tokens.headerBackground()),
			"visible Critical Chain Network task nodes must use the active dark node background token");
	}

	private static boolean containsColor(BufferedImage image, java.awt.Color color) {
		for (int y = 0; y < image.getHeight(); y++)
			for (int x = 0; x < image.getWidth(); x++)
				if (image.getRGB(x, y) == color.getRGB()) return true;
		return false;
	}

	private static int countColorNear(BufferedImage image, java.awt.Color target, int tolerance) {
		int count = 0;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				java.awt.Color pixel = new java.awt.Color(image.getRGB(x, y), true);
				if (Math.abs(pixel.getRed() - target.getRed()) <= tolerance
					&& Math.abs(pixel.getGreen() - target.getGreen()) <= tolerance
					&& Math.abs(pixel.getBlue() - target.getBlue()) <= tolerance) count++;
			}
		}
		return count;
	}

	private static String colorHex(java.awt.Color color) {
		return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
	}

	private void showBufferTransitionScenario(Robot robot, Project project, CriticalChainService service) throws Exception {
		CriticalChainService.Analysis safeStart = service.preview(project, null, service.findSettings(project));
		assertEquals(CriticalChainService.BufferStatus.GREEN, safeStart.projectBuffer().status(),
			"the baseline state must start in the safe zone");
		CriticalChainStatusDialogBox dialog = openBufferDialog(project);
		CriticalChainBufferChartPanel chart = findComponent(dialog, CriticalChainBufferChartPanel.class);
		assertNotNull(chart, "CCPM buffer chart is missing");
		assertEquals(1, CriticalChainBufferChartPanel.observationCount(chart), "the initial safe observation must be visible");
		assertEquals(0D, project.getPercentComplete(), 0.00001D, "the first chart point must be 0% / 0%");
		recordCurrent(robot, dialog, project);
		closeDialog(robot, dialog);

		Task completion = task(project, "プロジェクト完了");
		// The scenario deliberately measures duration-driven delivery delay;
		// remove a finish constraint that would legally move the start instead.
		completion.setScheduleConstraint(ConstraintType.ASAP, 0L);
		long originalDuration = completion.getDuration();
		int originalDays = (int) (originalDuration / CalendarOption.getInstance().getMillisPerDay());

		setAllLeafTaskProgressThroughVisibleSpreadsheet(robot, 0.25D);
		editDurationThroughVisibleSpreadsheet(robot, "プロジェクト完了", originalDays + 20);
		CriticalChainService.Analysis earlyDelay = service.analysis(project);
		double earlyProgress = project.getPercentComplete();
		assertTrue(earlyProgress > 0D && earlyDelay.projectBuffer().consumedMillis() > 0L,
			() -> "an early delivery checkpoint must move right and consume a small part of the buffer: percent="
				+ project.getPercentComplete() + " consumptionMillis=" + earlyDelay.projectBuffer().consumedMillis());
		dialog = openBufferDialog(project);
		chart = findComponent(dialog, CriticalChainBufferChartPanel.class);
		assertEquals(2, CriticalChainBufferChartPanel.observationCount(chart), "the early checkpoint must follow 0% / 0%");
		recordCurrent(robot, dialog, project);
		closeDialog(robot, dialog);

		setAllLeafTaskProgressThroughVisibleSpreadsheet(robot, 0.50D);
		editDurationThroughVisibleSpreadsheet(robot, "プロジェクト完了", originalDays + 21);
		CriticalChainService.Analysis midDelay = service.analysis(project);
		double midProgress = project.getPercentComplete();
		assertTrue(midProgress > earlyProgress && midDelay.projectBuffer().consumedMillis() > earlyDelay.projectBuffer().consumedMillis(),
			() -> "a mid-project integration delay must visibly increase buffer use: early="
				+ earlyDelay.projectBuffer().consumedMillis() + ", mid=" + midDelay.projectBuffer().consumedMillis());
		dialog = openBufferDialog(project);
		chart = findComponent(dialog, CriticalChainBufferChartPanel.class);
		assertEquals(3, CriticalChainBufferChartPanel.observationCount(chart), "the mid-project checkpoint must be retained");
		recordCurrent(robot, dialog, project);
		closeDialog(robot, dialog);

		setAllLeafTaskProgressThroughVisibleSpreadsheet(robot, 0.75D);
		editDurationThroughVisibleSpreadsheet(robot, "プロジェクト完了", originalDays + 19);
		CriticalChainService.Analysis recovery = service.analysis(project);
		assertTrue(project.getPercentComplete() > midProgress && recovery.projectBuffer().consumedMillis() < midDelay.projectBuffer().consumedMillis(),
			() -> "resolving part of the integration delay must reduce buffer use while delivery keeps progressing: early="
				+ earlyDelay.projectBuffer().consumedMillis() + ", mid=" + midDelay.projectBuffer().consumedMillis()
				+ ", recovery=" + recovery.projectBuffer().consumedMillis() + ", percent=" + project.getPercentComplete());
		dialog = openBufferDialog(project);
		chart = findComponent(dialog, CriticalChainBufferChartPanel.class);
		assertEquals(4, CriticalChainBufferChartPanel.observationCount(chart),
			"the chart must retain the initial, early, mid-project, and recovery checkpoints");
		capture(robot, dialog, "ccpm-sample-progress-buffer-transition.png");
		recordCurrent(robot, dialog, project);
		closeDialog(robot, dialog);
	}

	private static java.util.List<CriticalChainBufferHistory.Point> reopenedPoints(Project project) throws Exception {
		var archive = new java.io.ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		var reopened = new MpoFileImporter().loadProject(new java.io.ByteArrayInputStream(archive.toByteArray()));
		var history = reopened.findTransientDocumentState(CriticalChainBufferHistory.class);
		return history == null ? java.util.List.of() : history.points();
	}

	private static void recordCurrent(Robot robot, CriticalChainStatusDialogBox dialog, Project project) throws Exception {
		var button = findButton(dialog, UsabilityStrings.text("ccpm.recordObservation"));
		assertNotNull(button);
		assertTrue(button.isEnabled());
		var before = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		int count = before == null ? 0 : before.points().size();
		var bounds = onScreen(button);
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		var beforeClick = java.time.Instant.now();
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> {
			var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
			return history != null && history.points().size() == count + 1 && !button.isEnabled();
		}, "explicit record must append exactly one observation");
		var saved = project.findTransientDocumentState(CriticalChainBufferHistory.class).points().getLast();
		assertTrue(!saved.observedAt().isBefore(beforeClick), "record time must not be the preview time");
	}

	private CriticalChainStatusDialogBox openBufferDialog(Project project) throws Exception {
		observer = new DialogObserver(); observer.open();
		SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(frame, project, CriticalChainStatusDialogBox.Surface.BUFFER_STATUS));
		CriticalChainStatusDialogBox dialog = observer.awaitDialog();
		GuiAcceptanceSupport.await(() -> visibleComponentExists(dialog, CriticalChainBufferChartPanel.class), "CCPM buffer dialog did not render its chart");
		return dialog;
	}

	private void closeDialog(Robot robot, CriticalChainStatusDialogBox dialog) throws Exception {
		clickClose(robot, dialog);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "CCPM dialog did not close after the Robot click");
		observer.close(); observer = null;
	}

	private void setAllLeafTaskProgressThroughVisibleSpreadsheet(Robot robot, double progress) throws Exception {
		for (String taskName : taskRows.keySet()) {
			editThroughVisibleSpreadsheet(robot, taskName, percentCompleteColumn, Math.round(progress * 100D) + "%");
		}
	}

	private void editDurationThroughVisibleSpreadsheet(Robot robot, String taskName, int days) throws Exception {
		editThroughVisibleSpreadsheet(robot, taskName, durationColumn, String.valueOf(days));
		assertEquals(days * CalendarOption.getInstance().getMillisPerDay(), task(project, taskName).getDuration());
	}

	private void editThroughVisibleSpreadsheet(Robot robot, String taskName, int column, String value) throws Exception {
		Rectangle cell = new Rectangle();
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront(); frame.requestFocus(); sheet.requestFocusInWindow();
			Integer row = taskRows.get(taskName);
			assertNotNull(row, "missing visible task row: " + taskName);
			sheet.changeSelection(row.intValue(), column, false, false);
			Rectangle bounds = sheet.getCellRect(row.intValue(), column, true);
			java.awt.Point point = sheet.getLocationOnScreen();
			cell.setBounds(point.x + bounds.x, point.y + bounds.y, bounds.width, bounds.height);
		});
		GuiAcceptanceSupport.await(frame::isFocused, "the sample Gantt window did not become active before the spreadsheet click");
		robot.mouseMove(cell.x + cell.width / 2, cell.y + cell.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> frame.isFocused() && sheet.isFocusOwner(),
			"the spreadsheet click did not leave the sample Gantt window and sheet focused");
		SwingUtilities.invokeAndWait(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(
			new KeyEvent(sheet, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_F2, KeyEvent.CHAR_UNDEFINED)));
		GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not start visible duration editing");
		SwingUtilities.invokeAndWait(() -> {
			((JTextComponent) sheet.getEditorComponent()).setText(value);
			assertTrue(sheet.getCellEditor().stopCellEditing(), "visible scenario editor rejected: " + value);
		});
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "duration edit did not commit");
	}

	private static int findColumn(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int modelColumn = 0; modelColumn < model.getColumnCount(); modelColumn++) {
			Field field = model.getFieldInColumn(modelColumn);
			if (field != null && fieldId.equals(field.getId())) return sheet.convertColumnIndexToView(modelColumn);
		}
		throw new IllegalArgumentException("Sample task table has no " + fieldId + " column");
	}

	private boolean hasRenderedGanttNode() throws Exception {
		boolean[] rendered = new boolean[1];
		SwingUtilities.invokeAndWait(() -> {
			for (int y = 0; y < Math.min(gantt.getHeight(), gantt.getRowHeight() * 20) && !rendered[0]; y += 2) {
				for (int x = 0; x < Math.min(gantt.getWidth(), 1200) && !rendered[0]; x += 2) rendered[0] = gantt.getUI().getNodeAt(x, y) != null;
			}
		});
		return rendered[0];
	}

	private static void clickClose(Robot robot, CriticalChainStatusDialogBox dialog) throws Exception {
		AbstractButton button = findButton(dialog);
		assertNotNull(button, "CCPM status dialog must expose a close button");
		Rectangle bounds = new Rectangle();
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Point point = button.getLocationOnScreen();
			bounds.setBounds(point.x, point.y, button.getWidth(), button.getHeight());
		});
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static AbstractButton findButton(java.awt.Container parent) {
		for (Component component : parent.getComponents()) {
			if (component instanceof AbstractButton button && button.isShowing()
				&& UsabilityStrings.text("common.close").equals(button.getText())) return button;
			if (component instanceof java.awt.Container nested) {
				AbstractButton button = findButton(nested);
				if (button != null) return button;
			}
		}
		return null;
	}

	private static AbstractButton findButton(java.awt.Container parent, String text) {
		for (Component component : parent.getComponents()) {
			if (component instanceof AbstractButton button && text.equals(button.getText())) return button;
			if (component instanceof java.awt.Container nested) {
				AbstractButton found = findButton(nested, text);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static Rectangle onScreen(Component component) throws Exception {
		Rectangle bounds = new Rectangle();
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Point point = component.getLocationOnScreen();
			bounds.setBounds(point.x, point.y, component.getWidth(), component.getHeight());
		});
		return bounds;
	}

	private static JDialog awaitConfirmation() throws Exception {
		AtomicReference<JDialog> found = new AtomicReference<>();
		GuiAcceptanceSupport.await(() -> {
			for (Window window : Window.getWindows())
				if (window instanceof JDialog dialog && dialog.isShowing() && findComponent(dialog, JTextField.class) != null) {
					found.set(dialog); return true;
				}
			return false;
		}, "retraction confirmation dialog did not open");
		return found.get();
	}

	private static AbstractButton findConfirmationButton(JDialog dialog) {
		for (Component component : dialog.getComponents()) {
			AbstractButton found = findConfirmationButton(component);
			if (found != null) return found;
		}
		return null;
	}

	private static AbstractButton findConfirmationButton(Component component) {
		if (component instanceof AbstractButton button && button.isShowing()
			&& ("OK".equalsIgnoreCase(button.getText()) || "確認".equals(button.getText()))) return button;
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents()) {
				AbstractButton found = findConfirmationButton(child);
				if (found != null) return found;
			}
		return null;
	}

	private static void typeAscii(Robot robot, String text) {
		for (char character : text.toCharArray()) {
			int code = KeyEvent.getExtendedKeyCodeForChar(character);
			if (code == KeyEvent.VK_UNDEFINED) continue;
			robot.keyPress(code); robot.keyRelease(code);
		}
	}

	private static boolean visibleComponentExists(Window window, Class<? extends Component> type) {
		AtomicReference<Boolean> visible = new AtomicReference<>(false);
		try {
			SwingUtilities.invokeAndWait(() -> {
				Deque<Component> pending = new ArrayDeque<>(); pending.add(window);
				while (!pending.isEmpty()) {
					Component component = pending.removeFirst();
					if (type.isInstance(component) && component.isShowing()) { visible.set(true); return; }
					if (component instanceof java.awt.Container container) for (Component child : container.getComponents()) pending.addLast(child);
				}
			});
		} catch (Exception exception) { throw new IllegalStateException("Could not inspect CCPM dialog", exception); }
		return visible.get();
	}

	private static <T extends Component> T findComponent(java.awt.Container parent, Class<T> type) {
		for (Component component : parent.getComponents()) {
			if (type.isInstance(component)) return type.cast(component);
			if (component instanceof java.awt.Container nested) {
				T found = findComponent(nested, type);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static void capture(Robot robot, Window window, String fileName) throws Exception {
		Rectangle bounds = new Rectangle();
		SwingUtilities.invokeAndWait(() -> {
			Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			window.setLocation(screen.x + Math.max(0, (screen.width - window.getWidth()) / 2),
				screen.y + Math.max(0, (screen.height - window.getHeight()) / 2));
			window.toFront(); window.requestFocus();
			RootPaneContainer rootPaneContainer = (RootPaneContainer) window;
			java.awt.Point point = rootPaneContainer.getRootPane().getLocationOnScreen();
			bounds.setBounds(point.x, point.y, rootPaneContainer.getRootPane().getWidth(), rootPaneContainer.getRootPane().getHeight());
		});
		BufferedImage image = robot.createScreenCapture(bounds);
		Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(directory);
		ImageIO.write(image, "png", directory.resolve(fileName).toFile());
		assertTrue(image.getWidth() > 400 && image.getHeight() > 300, "captured UI is unexpectedly small");
	}

	private static Project loadSample() throws Exception {
		File sample = null;
		for (String prefix : new String[] { "samples", "../samples", "../../samples" }) {
			File candidate = Path.of(prefix, "CCPM 標準システム導入 20タスク.mpo").toFile();
			if (candidate.isFile()) { sample = candidate; break; }
		}
		assertTrue(sample.isFile(), "checked-in CCPM sample is missing");
		MpoFileImporter importer = new MpoFileImporter();
		importer.setFileName(sample.getAbsolutePath());
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.importFile();
		return importer.getProject();
	}

	private static Task task(Project project, String name) {
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Task task = (Task) tasks.next();
			if (name.equals(task.getName())) return task;
		}
		throw new AssertionError("Missing task: " + name);
	}

	private static final class DialogObserver implements AWTEventListener {
		private final AtomicReference<CriticalChainStatusDialogBox> dialog = new AtomicReference<>();
		void open() { Toolkit.getDefaultToolkit().addAWTEventListener(this, AWTEvent.WINDOW_EVENT_MASK); }
		void close() { Toolkit.getDefaultToolkit().removeAWTEventListener(this); }
		CriticalChainStatusDialogBox awaitDialog() throws Exception {
			GuiAcceptanceSupport.await(() -> dialog.get() != null, "CCPM status dialog did not open");
			return dialog.get();
		}
		@Override public void eventDispatched(AWTEvent event) {
			if (event instanceof WindowEvent windowEvent && windowEvent.getID() == WindowEvent.WINDOW_OPENED
				&& windowEvent.getWindow() instanceof CriticalChainStatusDialogBox statusDialog) dialog.compareAndSet(null, statusDialog);
		}
	}
}
