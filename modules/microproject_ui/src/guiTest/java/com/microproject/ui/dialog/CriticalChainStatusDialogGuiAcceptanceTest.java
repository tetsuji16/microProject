/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.WindowEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;
import javax.swing.AbstractButton;
import javax.swing.JFileChooser;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.views.CriticalChainBufferChartPanel;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.views.DockableProjectToolView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.util.SwingFileChooserProvider;
import com.microproject.util.UiServices;

/**
 * Non-headless regression coverage for the CCPM result windows.  The analysis
 * is deliberately applied before the modal dialog opens, so it is cached and
 * can complete before the dialog becomes displayable (the timing that caused
 * the former blank-dialog defect).
 */
class CriticalChainStatusDialogGuiAcceptanceTest {
	private DialogObserver observer;
	private UiServices.FileChooserProvider previousChooser;
	private String previousSystemChooserProperty;
	private Path exportDirectory;

	@AfterEach
	void closeDialogs() throws Exception {
		if (observer != null) observer.close();
		UiServices.setFileChooserProvider(previousChooser);
		if (previousSystemChooserProperty == null) System.clearProperty("flatlaf.useSystemFileChooser");
		else System.setProperty("flatlaf.useSystemFileChooser", previousSystemChooserProperty);
		if (exportDirectory != null) {
			try (var files = Files.list(exportDirectory)) {
				for (Path file : files.toList()) Files.deleteIfExists(file);
			}
			Files.deleteIfExists(exportDirectory);
		}
		for (Window window : Window.getWindows()) {
			if ((window instanceof CriticalChainStatusDialogBox || window instanceof ResourceLevelingDialogBox)
				&& window.isDisplayable()) {
				SwingUtilities.invokeAndWait(window::dispose);
			}
		}
	}

	@Test
	void robotExportsCcpmCsvThroughSharedChooserAndCancelHtmlWithoutCreatingOutput() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for chooser acceptance coverage.");
		previousChooser = UiServices.getFileChooserProvider();
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		com.microproject.ui.testsupport.SwingFileChooser.select();
		UiServices.setFileChooserProvider(new SwingFileChooserProvider());
		exportDirectory = Files.createTempDirectory("ccpm-report-chooser-");
		Project project = newProjectWithTasks();
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		DockableProjectToolView dialog = openEmbeddedNetwork(project, robot, false);
		click(robot, findButton(dialog, "CSV"));
		GuiAcceptanceSupport.await(() -> visibleFileChooser() != null, "CCPM CSV export did not open the shared chooser");
		Window csvChooser = visibleFileChooser();
		JFileChooser csvComponent = findFileChooser(csvChooser);
		assertEquals("CSV (*.csv)", csvComponent.getFileFilter().getDescription(), "CCPM CSV export must select its CSV filter");
		SwingUtilities.invokeAndWait(() -> csvComponent.setSelectedFile(exportDirectory.resolve("buffer-report").toFile()));
		click(robot, findApproveButton(csvChooser));
		GuiAcceptanceSupport.await(() -> Files.exists(exportDirectory.resolve("buffer-report.csv")),
			"CCPM CSV approve did not write a .csv report");
		assertTrue(Files.size(exportDirectory.resolve("buffer-report.csv")) > 0, "CCPM CSV report must contain output");

		click(robot, findButton(dialog, "HTML"));
		GuiAcceptanceSupport.await(() -> visibleFileChooser() != null, "CCPM HTML export did not open the shared chooser");
		Window htmlChooser = visibleFileChooser();
		JFileChooser htmlApproveComponent = findFileChooser(htmlChooser);
		assertEquals("HTML (*.html)", htmlApproveComponent.getFileFilter().getDescription(), "CCPM HTML export must select its HTML filter");
		SwingUtilities.invokeAndWait(() -> htmlApproveComponent.setSelectedFile(exportDirectory.resolve("buffer-report").toFile()));
		click(robot, findApproveButton(htmlChooser));
		GuiAcceptanceSupport.await(() -> Files.exists(exportDirectory.resolve("buffer-report.html")),
			"CCPM HTML approve did not write an .html report");
		assertTrue(Files.size(exportDirectory.resolve("buffer-report.html")) > 0, "CCPM HTML report must contain output");

		click(robot, findButton(dialog, "HTML"));
		GuiAcceptanceSupport.await(() -> visibleFileChooser() != null, "CCPM HTML export did not reopen for cancellation");
		Window cancelledHtmlChooser = visibleFileChooser();
		JFileChooser htmlCancelComponent = findFileChooser(cancelledHtmlChooser);
		assertEquals("HTML (*.html)", htmlCancelComponent.getFileFilter().getDescription(), "CCPM HTML filter must persist on repeated open");
		SwingUtilities.invokeAndWait(() -> htmlCancelComponent.setSelectedFile(exportDirectory.resolve("cancelled-report.html").toFile()));
		click(robot, findCancelButton(cancelledHtmlChooser));
		GuiAcceptanceSupport.await(() -> visibleFileChooser() == null, "CCPM HTML Cancel did not close the shared chooser");
		assertFalse(Files.exists(exportDirectory.resolve("cancelled-report.html")), "cancel must not create an HTML report");

		click(robot, findButton(dialog, "CSV"));
		GuiAcceptanceSupport.await(() -> visibleFileChooser() != null, "CCPM CSV export did not reopen for cancellation");
		Window cancelledCsvChooser = visibleFileChooser();
		assertEquals("CSV (*.csv)", findFileChooser(cancelledCsvChooser).getFileFilter().getDescription(),
			"CCPM CSV filter must return after the HTML export");
		SwingUtilities.invokeAndWait(() -> findFileChooser(cancelledCsvChooser)
			.setSelectedFile(exportDirectory.resolve("cancelled-report.csv").toFile()));
		click(robot, findCancelButton(cancelledCsvChooser));
		GuiAcceptanceSupport.await(() -> visibleFileChooser() == null, "CCPM CSV Cancel did not close the shared chooser");
		assertFalse(Files.exists(exportDirectory.resolve("cancelled-report.csv")), "cancel must not create a CSV report");
	}

	@Test
	void bufferSettingsOnlyOpensAfterCompletingTheClick() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		var dialog = openStatusDialog(newProjectWithTasks(), robot);
		String label = UsabilityStrings.text("ccpm.configure");
		GuiAcceptanceSupport.await(() -> findButton(dialog, label) != null, "missing buffer settings button");
		var button = findButton(dialog, label);
		Point center = new Point();
		Point outside = new Point();
		SwingUtilities.invokeAndWait(() -> {
			var origin = button.getLocationOnScreen();
			center.setLocation(origin.x + button.getWidth() / 2, origin.y + button.getHeight() / 2);
			outside.setLocation(center.x, origin.y - 3);
		});
		robot.mouseMove(center.x, center.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			robot.waitForIdle();
			assertTrue(dialog.isShowing(), "press alone must not dismiss the buffer view");
			robot.mouseMove(outside.x, outside.y);
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		robot.waitForIdle();
		assertTrue(dialog.isShowing(), "dragging off must cancel the settings action");
		assertTrue(findResourceLevelingDialog() == null, "cancelled click opened settings");
		click(robot, button);
		GuiAcceptanceSupport.await(() -> findResourceLevelingDialog() != null, "completed click did not open settings");
	}

	@Test
	void bufferImpactRevealsTheSelectedTaskInItsOwnDocument() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Project project = newProjectWithTasks();
		var service = new CriticalChainService();
		var settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		var ids = service.analysis(project).criticalTaskIds();
		assertTrue(ids.size() >= 2);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		var dialog = openStatusDialog(project, robot);
		String jump = UsabilityStrings.text("ccpm.impact.jump");
		GuiAcceptanceSupport.await(() -> findButton(dialog, jump) != null, "missing current buffer impact");
		var button = findButton(dialog, jump);
		SwingUtilities.invokeAndWait(() -> {
			var panel = (CriticalChainImpactPanel)button.getParent();
			var layout = (java.awt.BorderLayout)panel.getLayout();
			((javax.swing.JComboBox<?>)layout.getLayoutComponent(java.awt.BorderLayout.CENTER)).setSelectedIndex(1);
		});
		click(robot, button);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "buffer status did not return to task table");
		SwingUtilities.invokeAndWait(() -> {
			var sheet = observer.graphicManager.getCurrentFrame().getTopSpreadSheet();
			var task = project.getTaskList().stream().filter(t -> t.getUniqueId() == ids.get(1)).findFirst().orElseThrow();
			int expected = sheet.taskNodeToViewRow(project.getTaskModel().search(task));
			assertTrue(expected >= 0);
			assertEquals(expected, sheet.getSelectedRow());
			assertEquals(1, sheet.getSelectedRowCount());
		});
	}

	@Test
	@com.microproject.ui.testsupport.GuiJourney(com.microproject.ui.testsupport.GuiJourney.InputMechanism.DIALOG_ROW_JUMP)
	void physicalNetworkJumpRevealsFilteredTaskAndRestoresPreviousSelection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Project project = newProjectWithTasks();
		var service = new CriticalChainService();
		var settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		Task original = project.getTaskList().getFirst();
		Task target = project.getTaskList().getLast();
		assertTrue(service.analysis(project).criticalTaskIds().contains(target.getUniqueId()));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		observer = new DialogObserver();
		observer.open(project, robot);
		DocumentFrame frame = observer.graphicManager.getCurrentFrame();
		SwingUtilities.invokeAndWait(() -> {
			var sheet = frame.getTopSpreadSheet();
			var cache = (com.microproject.ui.view.model.cache.ViewNodeModelCache) sheet.getCache();
			var transformer = (com.microproject.ui.view.model.transform.NodeCacheTransformer) cache.getVisibleNodes().getTransformer();
			transformer.setCcpmTaskFilter(node -> node.getImpl() != target);
			cache.update();
			sheet.restoreTaskRowSelection(java.util.List.of(project.getTaskModel().search(original)));
			assertEquals(-1, sheet.taskNodeToViewRow(project.getTaskModel().search(target)));
		});
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		boolean undo = project.getUndoController().canUndo();
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_SHIFT);
		robot.keyPress(KeyEvent.VK_N);
		robot.keyRelease(KeyEvent.VK_N);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> isDockableActive(frame), "network did not open");
		var view = frame.getCriticalChainNetworkView();
		GuiAcceptanceSupport.await(() -> visibleComponentExists(view, CriticalChainGraphPanel.class), "graph not rendered");
		AtomicReference<CriticalChainGraphPanel> graphRef = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			var queue = new ArrayDeque<Component>();
			queue.add(view);
			while (!queue.isEmpty()) {
				var component = queue.removeFirst();
				if (component instanceof CriticalChainGraphPanel graph) { graphRef.set(graph); break; }
				if (component instanceof java.awt.Container parent)
					java.util.Collections.addAll(queue, parent.getComponents());
			}
			assertEquals("task:" + original.getUniqueId(), graphRef.get().getSelectedNodeKey());
		});
		var graph = graphRef.get();
		String viewTab = java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title");
		click(robot, GuiAcceptanceSupport.findShowingButtonByText(observer.ownerFrame, viewTab));
		click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, observer.ownerFrame, "RibbonPrivacyMask"));
		GuiAcceptanceSupport.await(() -> com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project), "privacy toggle did not apply");
		SwingUtilities.invokeAndWait(() -> {
			var point=graph.screenPointForNode("task:" + original.getUniqueId());
			SwingUtilities.convertPointFromScreen(point,graph);
			var event=new java.awt.event.MouseEvent(graph,java.awt.event.MouseEvent.MOUSE_MOVED,0L,0,point.x,point.y,0,false);
			assertFalse(graph.getToolTipText(event).contains(original.getName()));
			var queue=new ArrayDeque<Component>(); queue.add(view);
			javax.swing.JComboBox<?> related=null;
			while(!queue.isEmpty()) {
				var component=queue.removeFirst();
				if(component instanceof javax.swing.JComboBox<?> combo && "ccpm.navigation.tasks".equals(combo.getName())) {related=combo; break;}
				if(component instanceof java.awt.Container parent) java.util.Collections.addAll(queue,parent.getComponents());
			}
			assertTrue(related!=null && related.isShowing(), "navigation selector physically attached");
			assertFalse(related.getToolTipText().contains(original.getName()));
			assertEquals("task:" + original.getUniqueId(), graph.getSelectedNodeKey());
		});
		click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, observer.ownerFrame, "RibbonPrivacyMask"));
		GuiAcceptanceSupport.await(() -> !com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project), "privacy toggle did not clear");
		SwingUtilities.invokeAndWait(() -> {
			var point=graph.screenPointForNode("task:" + original.getUniqueId());
			SwingUtilities.convertPointFromScreen(point,graph);
			var event=new java.awt.event.MouseEvent(graph,java.awt.event.MouseEvent.MOUSE_MOVED,0L,0,point.x,point.y,0,false);
			assertTrue(graph.getToolTipText(event).contains(original.getName()));
		});
		AtomicReference<Point> center = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> center.set(graph.screenPointForNode("task:" + target.getUniqueId())));
		assertTrue(center.get() != null);
		robot.mouseMove(center.get().x, center.get().y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> assertEquals("task:" + target.getUniqueId(), graph.getSelectedNodeKey()));
		click(robot, findButton(view, UsabilityStrings.text("ccpm.navigation.show")));
		GuiAcceptanceSupport.await(() -> frame.isStandardGanttViewActive(), "related task navigation did not return to Gantt");
		SwingUtilities.invokeAndWait(() -> assertEquals(java.util.List.of(target.getUniqueId()), frame.selectedTaskUniqueIds()));
		var restore = findButton(frame, UsabilityStrings.text("ccpm.navigation.restore"));
		assertTrue(restore != null && restore.isShowing());
		click(robot, restore);
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(java.util.List.of(original.getUniqueId()), frame.selectedTaskUniqueIds());
			assertEquals(-1, frame.getTopSpreadSheet().taskNodeToViewRow(project.getTaskModel().search(target)));
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(dirty, project.needsSaving());
			assertEquals(undo, project.getUndoController().canUndo());
		});
		// Open the separate modal buffer status while the owning document is already masked.
		click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, observer.ownerFrame, "RibbonPrivacyMask"));
		GuiAcceptanceSupport.await(() -> com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project), "privacy mask not set before buffer opening");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_SHIFT);
		robot.keyPress(KeyEvent.VK_K);
		robot.keyRelease(KeyEvent.VK_K);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		var bufferDialog = observer.awaitDialog();
		GuiAcceptanceSupport.await(() -> findButton(bufferDialog, UsabilityStrings.text("ccpm.impact.jump")) != null,
			"buffer impact selector not attached");
		SwingUtilities.invokeAndWait(() -> {
			var jump = findButton(bufferDialog,UsabilityStrings.text("ccpm.impact.jump"));
			var layout = (java.awt.BorderLayout)((CriticalChainImpactPanel)jump.getParent()).getLayout();
			var combo = (javax.swing.JComboBox<?>)layout.getLayoutComponent(java.awt.BorderLayout.CENTER);
			assertTrue(combo.isShowing());
			assertFalse(combo.getToolTipText().contains(original.getName()));
			assertFalse(combo.getSelectedItem().toString().contains(target.getName()));
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(dirty, project.needsSaving());
			assertEquals(undo, project.getUndoController().canUndo());
		});
		click(robot,findButton(bufferDialog,UsabilityStrings.text("common.close")));
		GuiAcceptanceSupport.await(() -> !bufferDialog.isShowing(), "masked buffer did not close");
		click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, observer.ownerFrame, "RibbonPrivacyMask"));
		GuiAcceptanceSupport.await(() -> !com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project), "privacy mask not restored after buffer");
	}

	@Test
	void appliedProjectShowsNetworkInTheDocumentAndBufferChartInADialog() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for CCPM dialog coverage.");
		Project project = newProjectWithTasks();
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		assertFalse(service.analysis(project).criticalTaskIds().isEmpty(), "fixture must create a cached critical-chain analysis");

		assertCriticalChainNetworkUsesDocumentView(project, true);
		assertDialogShows(project, CriticalChainStatusDialogBox.Surface.BUFFER_STATUS, CriticalChainBufferChartPanel.class);
	}

	@Test
	void keyboardFocusOnReopenedBufferHistoryHasAVisibleCueBeforeSelection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		Project project = newProjectWithTasks();
		CriticalChainService service = new CriticalChainService();
		var settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, saved);
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		var dialog = openStatusDialog(reopened, robot);
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(dialog, dialog.getContentPane(), robot, true,
			"CCPM buffer history keyboard fixture");
		GuiAcceptanceSupport.await(() -> visibleComponentExists(dialog, CriticalChainBufferChartPanel.class),
			"Buffer chart did not appear");
		var chart = com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(dialog).stream()
			.filter(c -> c instanceof CriticalChainBufferChartPanel && c.isShowing())
			.map(CriticalChainBufferChartPanel.class::cast).findFirst().orElseThrow();
		GuiAcceptanceSupport.await(() -> chart.activeObservationCount() > 0, "No history point");
		if (chart.isFocusOwner()) pressHistoryKey(robot, KeyEvent.VK_TAB);
		awaitHistoryCue(robot, chart, dialog, CuePhase.BEFORE);
		for (int i = 0; i < 16 && !chart.isFocusOwner(); i++) pressHistoryKey(robot, KeyEvent.VK_TAB);
		awaitHistoryCue(robot, chart, dialog, CuePhase.FOCUSED);
		assertTrue(chart.selectedPoint() == null);
		pressHistoryKey(robot, KeyEvent.VK_HOME);
		GuiAcceptanceSupport.await(() -> chart.selectedPoint() != null, "Home did not select the first observation");
		pressHistoryKey(robot, KeyEvent.VK_TAB);
		awaitHistoryCue(robot, chart, dialog, CuePhase.AFTER);
	}

	private enum CuePhase { BEFORE, FOCUSED, AFTER }

	private record CueSample(Point origin, int background) {}

	// Keep the perimeter and its clear inset in the same physical screenshot. A cached
	// desktop pixel can point at an axis or even another window after layout or movement.
	private static void awaitHistoryCue(Robot robot, CriticalChainBufferChartPanel chart,
		Window dialog, CuePhase phase) throws Exception {
		GuiAcceptanceSupport.await(() -> {
			var sample = cueSample(chart, dialog, phase);
			if (sample == null) return false;
			var image = robot.createScreenCapture(new Rectangle(sample.origin().x, sample.origin().y, 44, 44));
			boolean focused = phase == CuePhase.FOCUSED;
			for (int offset : new int[] {20, 30, 40}) {
				// The focus rectangle is at inset 3. These top/left stretches precede
				// the plot, axes and observation labels, including after Home selection.
				if ((image.getRGB(offset, 3) != sample.background()) != focused
					|| (image.getRGB(3, offset) != sample.background()) != focused
					|| image.getRGB(offset, 8) != sample.background()
					|| image.getRGB(8, offset) != sample.background()) return false;
			}
			return sample.equals(cueSample(chart, dialog, phase));
		}, "Buffer history keyboard focus or visible perimeter disagreed: " + phase);
	}

	private static CueSample cueSample(CriticalChainBufferChartPanel chart, Window dialog, CuePhase phase) {
		AtomicReference<CueSample> sample = new AtomicReference<>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
				if (!chart.isShowing() || chart.getWidth() < 44 || chart.getHeight() < 44 || !dialog.isActive()
					|| owner == null || !SwingUtilities.isDescendingFrom(owner, dialog)
					|| (owner == chart) != (phase == CuePhase.FOCUSED)
					|| (phase == CuePhase.AFTER && owner == dialog)) return;
				sample.set(new CueSample(chart.getLocationOnScreen(), chart.getBackground().getRGB()));
			});
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new AssertionError("Interrupted while observing chart focus", interrupted);
		} catch (java.lang.reflect.InvocationTargetException failure) {
			throw new AssertionError("Could not observe chart focus", failure.getCause());
		}
		return sample.get();
	}

	private static void pressHistoryKey(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	@Test
	void reloadedMpoRetainsCcpmBaselineAndRendersBothStatusSurfaces() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for CCPM dialog coverage.");
		Project project = newProjectWithTasks();
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, saved);
		Project restored = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertTrue(service.findSettings(restored) != null && service.findSettings(restored).isEnabled(),
			"reloaded MPO must retain enabled CCPM settings");
		assertTrue(service.findBaseline(restored) != null, "reloaded MPO must retain the CCPM baseline");

		assertCriticalChainNetworkUsesDocumentView(restored, false);
		assertDialogShows(restored, CriticalChainStatusDialogBox.Surface.BUFFER_STATUS, CriticalChainBufferChartPanel.class);
	}

	@Test
	void unconfiguredNetworkViewKeepsConfigureInTheDocumentAfterCancel() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for CCPM document-view coverage.");
		Project project = newProjectWithTasks();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		DockableProjectToolView activeView = openEmbeddedNetwork(project, robot, false);
		AbstractButton configure = findButton(activeView, UsabilityStrings.text("ccpm.configure"));
		assertTrue(configure != null && configure.isShowing(), "unconfigured network must expose Configure in the document");
		click(robot, configure);
		GuiAcceptanceSupport.await(() -> findResourceLevelingDialog() != null, "Configure did not open CCPM settings");
		ResourceLevelingDialogBox settings = findResourceLevelingDialog();
		click(robot, findButton(settings, UsabilityStrings.text("common.close")));
		GuiAcceptanceSupport.await(() -> !settings.isShowing(), "closing CCPM settings did not return to the network view");
		assertTrue(findButton(activeView, UsabilityStrings.text("ccpm.configure")).isShowing(),
			"the unconfigured network must retain Configure after settings cancel");
		assertTrue(labelVisible(activeView, UsabilityStrings.text("ccpm.noAppliedPlan")),
			"the document view must continue to report that no Critical Chain plan is applied");
		observer.close();
		observer = null;
	}

	private void assertCriticalChainNetworkUsesDocumentView(Project project, boolean viaRibbon) throws Exception {
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		DockableProjectToolView view = openEmbeddedNetwork(project, robot, viaRibbon);
		DocumentFrame frame = observer.graphicManager.getCurrentFrame();
		GuiAcceptanceSupport.await(() -> visibleComponentExists(view, CriticalChainGraphPanel.class),
			"the embedded Critical Chain view did not render its graph");
		assertEquals(MenuActionConstants.ACTION_CCPM_NETWORK, view.getViewName());
		assertEquals(0, findVisibleStatusDialogCount(), "the network route must not open a floating status window");
		assertTrue(view.getComponents().length > 0, "the active document must own the graph view");
		if (viaRibbon)
			click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, observer.ownerFrame, "RibbonWBS"));
		else
			SwingUtilities.invokeAndWait(() -> frame.activateView(MenuActionConstants.ACTION_WBS));
		assertEquals(MenuActionConstants.ACTION_WBS, getActiveViewName(frame), "WBS must remain reachable from the document");
		SwingUtilities.invokeAndWait(() -> frame.activateView(MenuActionConstants.ACTION_GANTT));
		assertEquals(MenuActionConstants.ACTION_GANTT, getActiveViewName(frame), "Gantt must remain reachable from the document");
		if (viaRibbon)
			assertNetworkAnalysisIsDocumentSpecific(frame, view);
		observer.close();
		observer = null;
	}

	private void assertNetworkAnalysisIsDocumentSpecific(DocumentFrame firstFrame, DockableProjectToolView firstView)
			throws Exception {
		Project secondProject = newProjectWithTasks();
		AtomicReference<DocumentFrame> secondFrame = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			secondFrame.set(observer.graphicManager.addProjectFrame(secondProject));
			secondFrame.get().activateView(MenuActionConstants.ACTION_CCPM_NETWORK);
		});
		DockableProjectToolView secondView = secondFrame.get().getCriticalChainNetworkView();
		assertTrue(labelVisible(secondView, UsabilityStrings.text("ccpm.noAppliedPlan")),
			"the second document must show its own unapplied state");
		assertFalse(visibleComponentExists(secondView, CriticalChainGraphPanel.class),
			"the second document must not display the first project's graph");
		SwingUtilities.invokeAndWait(() -> {
			observer.graphicManager.activateDocumentWindow(firstFrame);
			firstFrame.activateView(MenuActionConstants.ACTION_CCPM_NETWORK);
		});
		GuiAcceptanceSupport.await(() -> visibleComponentExists(firstView, CriticalChainGraphPanel.class),
			"returning to the first document must restore its own network");
	}

	private DockableProjectToolView openEmbeddedNetwork(Project project, Robot robot, boolean viaRibbon) throws Exception {
		observer = new DialogObserver();
		observer.open(project, robot);
		if (viaRibbon) {
			String viewTab = java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title");
			click(robot, GuiAcceptanceSupport.findShowingButtonByText(observer.ownerFrame, viewTab));
			click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, observer.ownerFrame, "RibbonCCPMNetwork"));
		} else {
			robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
			robot.keyPress(java.awt.event.KeyEvent.VK_SHIFT);
			robot.keyPress(java.awt.event.KeyEvent.VK_N);
			robot.keyRelease(java.awt.event.KeyEvent.VK_N);
			robot.keyRelease(java.awt.event.KeyEvent.VK_SHIFT);
			robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		}
		DocumentFrame frame = observer.graphicManager.getCurrentFrame();
		GuiAcceptanceSupport.await(() -> isDockableActive(frame),
			"the Critical Chain command did not activate a view in the current document");
		AtomicReference<DockableProjectToolView> view = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> view.set((DockableProjectToolView) frame.getActiveTopView()));
		return view.get();
	}

	private static boolean isDockableActive(DocumentFrame frame) {
		AtomicReference<Boolean> result = new AtomicReference<>(Boolean.FALSE);
		try {
			SwingUtilities.invokeAndWait(() -> result.set(frame.getActiveTopView()
				instanceof DockableProjectToolView));
		} catch (Exception exception) {
			throw new IllegalStateException("Could not inspect the active document view", exception);
		}
		return result.get().booleanValue();
	}

	private static boolean labelVisible(java.awt.Container container, String text) {
		AtomicReference<Boolean> result = new AtomicReference<>(Boolean.FALSE);
		try {
			SwingUtilities.invokeAndWait(() -> result.set(findLabel(container, text)));
		} catch (Exception exception) {
			throw new IllegalStateException("Could not inspect the Critical Chain view feedback", exception);
		}
		return result.get().booleanValue();
	}

	private static boolean findLabel(java.awt.Container container, String text) {
		for (Component component : container.getComponents()) {
			if (component instanceof javax.swing.JLabel label && text.equals(label.getText())) return true;
			if (component instanceof java.awt.Container nested && findLabel(nested, text)) return true;
		}
		return false;
	}

	@Test
	void robotAppliesCcpmAndUndoRedoSurvivesMpoReload() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for CCPM acceptance coverage.");
		Project project = newProjectWithTasks();
		// Keep the CCPM apply as the first history entry so one physical Ctrl+Z
		// proves that the user-facing Apply action is reversible.
		project.getUndoController().discardAllEdits();
		CriticalChainService service = new CriticalChainService();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		DockableProjectToolView network = openEmbeddedNetwork(project, robot, false);
		GuiAcceptanceSupport.await(() -> findButton(network, UsabilityStrings.text("ccpm.configure")) != null,
			"unconfigured network did not expose CCPM setup");
		click(robot, findButton(network, UsabilityStrings.text("ccpm.configure")));
		GuiAcceptanceSupport.await(() -> findResourceLevelingDialog() != null,
			"physical configure route did not open CCPM settings");
		ResourceLevelingDialogBox settings = findResourceLevelingDialog();
		assertTrue(findButton(settings, UsabilityStrings.text("leveling.apply")) != null,
			"CCPM settings must expose Apply");
		AbstractButton toggle = findButton(settings, UsabilityStrings.text("ccpm.enabled"));
		click(robot, toggle);
		assertFalse(findButton(settings, UsabilityStrings.text("leveling.apply")).isEnabled(),
			"changing CCPM mode must invalidate the displayed preview");
		assertTrue(service.findBaseline(project) == null);
		click(robot, toggle);
		assertFalse(findButton(settings, UsabilityStrings.text("leveling.apply")).isEnabled());
		click(robot, findButton(settings, UsabilityStrings.text("leveling.preview")));
		assertTrue(findButton(settings, UsabilityStrings.text("leveling.apply")).isEnabled());
		click(robot, findButton(settings, UsabilityStrings.text("leveling.apply")));
		GuiAcceptanceSupport.await(() -> service.findBaseline(project) != null,
			"physical Apply did not generate and persist the CCPM baseline");
		assertFalse(service.analysis(project).criticalTaskIds().isEmpty(),
			"applied fixture must produce a non-empty critical chain");
		click(robot, findButton(settings, UsabilityStrings.text("common.close")));
		GuiAcceptanceSupport.await(() -> !settings.isShowing(), "CCPM settings did not close");
		GuiAcceptanceSupport.await(() -> visibleComponentExists(network, CriticalChainGraphPanel.class),
			"the network result view did not refresh after CCPM settings closed");
		assertTrue(findButton(network, "CSV").isShowing(), "the refreshed network must expose export");
		assertEquals(0, findVisibleStatusDialogCount(), "the network must remain in the document after applying the plan");
		observer.close();
		observer = null;
		CriticalChainStatusDialogBox buffer = openStatusDialog(project, robot);
		// The analysis aggregates in a worker, so the chart arrives after the dialog opens.
		GuiAcceptanceSupport.await(() -> visibleComponentExists(buffer, CriticalChainBufferChartPanel.class),
			"applied plan must render the buffer view");
		assertTrue(labelVisible(buffer, UsabilityStrings.text("ccpm.summary.history")));
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_Z);
		robot.keyRelease(java.awt.event.KeyEvent.VK_Z);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> service.findBaseline(project) == null,
			"Ctrl+Z did not undo the CCPM apply");
		GuiAcceptanceSupport.await(() -> labelVisible(buffer, UsabilityStrings.text("ccpm.noAppliedPlan")),
			"Undo must remove the applied summary");
		assertTrue(findButton(buffer, UsabilityStrings.text("ccpm.configure")).isShowing());
		assertFalse(visibleComponentExists(buffer, CriticalChainBufferChartPanel.class));
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_Y);
		robot.keyRelease(java.awt.event.KeyEvent.VK_Y);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> service.findBaseline(project) != null,
			"Ctrl+Y did not restore the CCPM apply");
		GuiAcceptanceSupport.await(() -> labelVisible(buffer, UsabilityStrings.text("ccpm.summary.recorded")),
			"Redo must not reuse a previous analysis or create an observation");
		assertFalse(labelVisible(buffer, UsabilityStrings.text("ccpm.summary.history")));
		assertTrue(findButton(buffer, "CSV").isShowing());
		SwingUtilities.invokeAndWait(buffer::dispose);
		observer.close();
		observer = null;

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved), "MPO save rejected the applied CCPM project");
		Project restored = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertTrue(service.findBaseline(restored) != null, "MPO reload lost the applied CCPM baseline");
		assertFalse(service.analysis(restored).criticalTaskIds().isEmpty(), "MPO reload lost the generated critical chain");
		assertCriticalChainNetworkUsesDocumentView(restored, false);
		assertDialogShows(restored, CriticalChainStatusDialogBox.Surface.BUFFER_STATUS, CriticalChainBufferChartPanel.class);
	}

	private void assertDialogShows(Project project, CriticalChainStatusDialogBox.Surface surface,
		Class<? extends Component> expectedComponent) throws Exception {
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Baseline baseline = service.findBaseline(project);
		boolean couldUndo = project.getUndoController().canUndo();
		var starts = project.getTaskList().stream().map(Task::getStart).toList();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		observer = new DialogObserver();
		observer.open(project, robot);
		// The root-pane keyboard route is the documented physical shortcut for
		// the same network and buffer commands exposed on the ribbon.
		int shortcut = surface == CriticalChainStatusDialogBox.Surface.NETWORK
			? java.awt.event.KeyEvent.VK_N : java.awt.event.KeyEvent.VK_K;
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_SHIFT);
		robot.keyPress(shortcut);
		robot.keyRelease(shortcut);
		robot.keyRelease(java.awt.event.KeyEvent.VK_SHIFT);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		CriticalChainStatusDialogBox dialog = observer.awaitDialog();
		GuiAcceptanceSupport.await(() -> visibleComponentExists(dialog, expectedComponent),
			"CCPM " + surface + " dialog did not render " + expectedComponent.getSimpleName());
		assertTrue(isShowing(dialog), "CCPM result dialog must remain visibly open while its graph is rendered");
		SwingUtilities.invokeAndWait(() -> { dialog.setAlwaysOnTop(true); dialog.toFront(); dialog.requestFocus(); });
		AbstractButton close = findButton(dialog, UsabilityStrings.text("common.close"));
		assertTrue(close != null && close.isShowing(), "CCPM result must expose a physical Close button");
		click(robot, close);
		GuiAcceptanceSupport.await(() -> !isShowing(dialog), "physical Close did not close the modal CCPM dialog");
		assertFalse(isShowing(dialog), "physical Close must hide the rendered result");
		assertEquals(baseline, service.findBaseline(project), "read-only analysis must not change the CCPM baseline");
		assertEquals(starts, project.getTaskList().stream().map(Task::getStart).toList(),
			"opening and closing the result must not move tasks");
		assertEquals(couldUndo, project.getUndoController().canUndo(),
			"read-only analysis must not add or consume Undo history");
		observer.close();
		observer = null;
	}

	private static String getActiveViewName(DocumentFrame frame) {
		AtomicReference<String> result = new AtomicReference<>();
		try {
			SwingUtilities.invokeAndWait(() -> result.set(frame.getActiveTopView().getViewName()));
		} catch (Exception exception) {
			throw new IllegalStateException("Could not inspect the active document view", exception);
		}
		return result.get();
	}

	private static boolean visibleComponentExists(Component window, Class<? extends Component> expectedComponent) {
		AtomicReference<Boolean> result = new AtomicReference<>(Boolean.FALSE);
		try {
			SwingUtilities.invokeAndWait(() -> {
				Deque<Component> pending = new ArrayDeque<>();
				pending.add(window);
				while (!pending.isEmpty()) {
					Component component = pending.removeFirst();
					if (expectedComponent.isInstance(component) && component.isShowing()) {
						result.set(Boolean.TRUE);
						return;
					}
					if (component instanceof java.awt.Container container) {
						for (Component child : container.getComponents()) pending.addLast(child);
					}
				}
			});
		} catch (Exception exception) {
			throw new IllegalStateException("Could not inspect the CCPM result dialog", exception);
		}
		return result.get().booleanValue();
	}

	private static boolean isShowing(Window window) {
		AtomicReference<Boolean> result = new AtomicReference<>(Boolean.FALSE);
		try {
			SwingUtilities.invokeAndWait(() -> result.set(window.isShowing()));
		} catch (Exception exception) {
			throw new IllegalStateException("Could not inspect CCPM dialog visibility", exception);
		}
		return result.get().booleanValue();
	}

	private static ResourceLevelingDialogBox findResourceLevelingDialog() {
		for (Window window : Window.getWindows()) {
			if (window instanceof ResourceLevelingDialogBox dialog && dialog.isVisible()) return dialog;
		}
		return null;
	}

	private static int findVisibleStatusDialogCount() {
		int count = 0;
		for (Window window : Window.getWindows())
			if (window instanceof CriticalChainStatusDialogBox && window.isVisible()) count++;
		return count;
	}

	static AbstractButton findButton(java.awt.Container container, String text) {
		for (Component child : container.getComponents()) {
			if (child instanceof AbstractButton button && text.equals(button.getText())) return button;
			if (child instanceof java.awt.Container nested) {
				AbstractButton button = findButton(nested, text);
				if (button != null) return button;
			}
		}
		return null;
	}

	private CriticalChainStatusDialogBox openStatusDialog(Project project, Robot robot) throws Exception {
		observer = new DialogObserver();
		observer.open(project, robot);
		observer.show(project, CriticalChainStatusDialogBox.Surface.BUFFER_STATUS);
		CriticalChainStatusDialogBox dialog = observer.awaitDialog();
		GuiAcceptanceSupport.await(dialog::isActive, "CCPM result dialog did not become active");
		SwingUtilities.invokeAndWait(() -> { dialog.setAlwaysOnTop(true); dialog.toFront(); dialog.requestFocus(); });
		return dialog;
	}

	static void click(Robot robot, Component component) throws Exception {
		Point point = new Point();
		SwingUtilities.invokeAndWait(() -> {
			Point location = component.getLocationOnScreen();
			point.setLocation(location.x + component.getWidth() / 2, location.y + component.getHeight() / 2);
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	static Window visibleFileChooser() {
		for (Window window : Window.getWindows())
			if (window.isShowing() && findFileChooser(window) != null) return window;
		return null;
	}

	static JFileChooser findFileChooser(java.awt.Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof JFileChooser chooser) return chooser;
			if (component instanceof java.awt.Container nested) {
				JFileChooser chooser = findFileChooser(nested);
				if (chooser != null) return chooser;
			}
		}
		return null;
	}

	static AbstractButton findApproveButton(Window chooser) {
		return findChooserButton(chooser, "approve");
	}

	static AbstractButton findCancelButton(Window chooser) {
		return findChooserButton(chooser, "cancel");
	}

	private static AbstractButton findChooserButton(Window chooser, String command) {
		Deque<Component> pending = new ArrayDeque<>();
		pending.add(chooser);
		while (!pending.isEmpty()) {
			Component component = pending.removeFirst();
			if (component instanceof AbstractButton button) {
				String action = button.getActionCommand();
				String text = button.getText();
				String saveText = javax.swing.UIManager.getString("FileChooser.saveButtonText", chooser.getLocale());
				if (command.equals("approve") && text != null && text.equals(saveText)) return button;
				if (action != null && action.toLowerCase(java.util.Locale.ROOT).contains(command)) return button;
				if (text != null && (command.equalsIgnoreCase(text.trim())
					|| (command.equals("cancel") && (text.contains("取消") || text.contains("キャンセル")))
					|| (command.equals("approve") && (text.contains("保存") || text.contains("開く"))))) return button;
			}
			if (component instanceof java.awt.Container nested)
				java.util.Collections.addAll(pending, nested.getComponents());
		}
		throw new AssertionError("chooser has no " + command + " button");
	}

	static Project newProjectWithTasks() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ccpm-status-dialog", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("CCPM status dialog acceptance");
		// Move Project is a forward-scheduling command in MSP.  Make the fixture
		// satisfy that precondition so the Robot route exercises the real dialog.
		project.setForward(true);
		Task first = project.createScriptedTask();
		first.setName("Design");
		Task second = project.createScriptedTask();
		second.setName("Build");
		DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, project);
		Resource resource = pool.createScriptedResource();
		resource.setName("Shared resource");
		Assignment.getInstance(first, resource, 1.0, 0);
		Assignment.getInstance(second, resource, 1.0, 0);
		return project;
	}

	private static final class DialogObserver implements AWTEventListener {
		private final AtomicReference<CriticalChainStatusDialogBox> dialog = new AtomicReference<>();
		private final AtomicReference<Throwable> showFailure = new AtomicReference<>();
		private final CountDownLatch showReturned = new CountDownLatch(1);
		private final java.util.Set<Window> existingWindows = java.util.Collections.newSetFromMap(
			new java.util.IdentityHashMap<>());
		private MainRibbonFrame ownerFrame;
		private GraphicManager graphicManager;
		private final AtomicReference<FindDialog> unexpectedFindDialog = new AtomicReference<>();

		void open(Project project, Robot robot) throws Exception {
			DocumentFrame[] documentFrame = new DocumentFrame[1];
			Toolkit.getDefaultToolkit().addAWTEventListener(this, AWTEvent.WINDOW_EVENT_MASK);
			SwingUtilities.invokeAndWait(() -> {
				java.util.Collections.addAll(existingWindows, Window.getWindows());
				ownerFrame = new MainRibbonFrame("CCPM status dialog acceptance", null);
				graphicManager = new GraphicManager(ownerFrame);
				ownerFrame.setGraphicManager(graphicManager);
				graphicManager.initView();
				documentFrame[0] = graphicManager.addProjectFrame(project);
				ownerFrame.setSize(1100, 700);
				ownerFrame.setLocationByPlatform(true);
				ownerFrame.setAlwaysOnTop(true);
				ownerFrame.setVisible(true);
			});
			GuiAcceptanceSupport.await(() -> ownerFrame.isShowing() && documentFrame[0].isShowing(),
				"CCPM owner application frame did not become visible");
			GuiAcceptanceSupport.activateAndAwaitRenderedWindow(ownerFrame, ownerFrame.getContentPane(), robot, true,
				"CCPM owner application frame");
			FindDialog[] visibleFindDialog = new FindDialog[1];
			SwingUtilities.invokeAndWait(() -> {
				for (Window window : Window.getWindows())
					if (window instanceof FindDialog findDialog && findDialog.isShowing()) visibleFindDialog[0] = findDialog;
			});
			assertTrue(unexpectedFindDialog.get() == null && visibleFindDialog[0] == null,
				"Physically activating the CCPM owner must not open or retain a Find dialog");
		}

		void show(Project project, CriticalChainStatusDialogBox.Surface surface) {
			SwingUtilities.invokeLater(() -> {
				try {
					CriticalChainStatusDialogBox.show(ownerFrame, project, surface);
				} catch (Throwable failure) {
					showFailure.compareAndSet(null, failure);
					throw new AssertionError("CCPM result dialog show failed on the EDT", failure);
				} finally {
					showReturned.countDown();
				}
			});
		}

		void close() {
			Toolkit.getDefaultToolkit().removeAWTEventListener(this);
			if (graphicManager != null) {
				try {
					SwingUtilities.invokeAndWait(() -> graphicManager.cleanUp());
				} catch (Exception failure) {
					throw new IllegalStateException("Could not close CCPM owner document", failure);
				}
			}
			if (ownerFrame != null) {
				try {
					SwingUtilities.invokeAndWait(ownerFrame::dispose);
				} catch (Exception failure) {
					throw new IllegalStateException("Could not close CCPM owner frame", failure);
				}
			}
		}

		CriticalChainStatusDialogBox awaitDialog() throws Exception {
			try {
				GuiAcceptanceSupport.await(() -> {
					Throwable failure = showFailure.get();
					if (failure != null) throw new AssertionError("CCPM result dialog show failed on the EDT", failure);
					if (dialog.get() != null && dialog.get().isShowing()) return true;
					for (Window window : Window.getWindows()) {
						if (!existingWindows.contains(window) && window instanceof CriticalChainStatusDialogBox statusDialog
							&& statusDialog.isShowing()) {
							dialog.compareAndSet(null, statusDialog);
							return true;
						}
					}
					return false;
				}, "CCPM result dialog did not open");
			} catch (AssertionError failure) {
				if (showFailure.get() != null) throw failure;
				throw new AssertionError(failure.getMessage() + "\n" + diagnostics(), failure);
			}
			return dialog.get();
		}

		private static String diagnostics() {
			StringBuilder details = new StringBuilder("Window inventory:");
			for (Window window : Window.getWindows()) {
				details.append("\n  ").append(window.getClass().getName())
					.append(" visible=").append(window.isVisible())
					.append(" displayable=").append(window.isDisplayable())
					.append(" bounds=").append(window.getBounds());
			}
			details.append("\nEDT thread stacks:");
			Thread.getAllStackTraces().forEach((thread, stack) -> {
				if (thread.getName().startsWith("AWT-EventQueue")) {
					details.append("\n  ").append(thread.getName()).append(" state=").append(thread.getState());
					for (StackTraceElement element : stack) details.append("\n    at ").append(element);
				}
			});
			return details.toString();
		}

		@Override
		public void eventDispatched(AWTEvent event) {
			if (event instanceof WindowEvent windowEvent && windowEvent.getID() == WindowEvent.WINDOW_OPENED) {
				if (windowEvent.getWindow() instanceof CriticalChainStatusDialogBox statusDialog) {
					dialog.compareAndSet(null, statusDialog);
				} else if (windowEvent.getWindow() instanceof FindDialog findDialog
					&& !existingWindows.contains(findDialog)) {
					unexpectedFindDialog.compareAndSet(null, findDialog);
				}
			}
		}
	}
}
