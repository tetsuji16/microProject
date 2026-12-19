/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Dimension;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JScrollBar;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.CollaborationUserIdentity;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.view.configuration.CellStyles;
import com.microproject.configuration.Init;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.views.GanttView;
import com.microproject.model.task.ProjectFactory;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.session.SessionFactory;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.Environment;
import com.microproject.ui.util.SwingFileChooserProvider;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiServices;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.util.temporary.TemporaryRoot;
import com.microproject.workspace.WorkspaceSetting;

/** Verifies that a physical Save reports a shared-workspace conflict and still saves the MPO. */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class WorkspaceConflictSaveGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private Project project;
	private CollaborationSession peerSession;
	private boolean previousRibbon;
	private boolean previousNewLook;
	private boolean previousClientSide;
	private UiServices.FileChooserProvider previousChooser;
	private JobQueue previousJobQueue;
	private RibbonDisplayMode previousRibbonMode;
	private String previousTemporaryRoot;
	private boolean environmentCaptured;

	@Test
	void physicalSaveReportsWorkspaceConflictAndRetainsProjectData(@TempDir Path tempDirectory) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		captureEnvironment(tempDirectory);
		Path mpo = tempDirectory.resolve("workspace-conflict.mpo");
		writeMpo(mpo, "Workspace conflict fixture");
		createWindow("microProject — workspace conflict save acceptance");
		installOpenChooser(mpo);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		openMpoThroughBackstage(robot);
		DocumentFrame frame = awaitDocument(mpo);
		project = frame.getProject();
		assertNotNull(project.getCollaborationSession(), "opening an MPO must initialize its collaboration workspace session");
		assertFalse(project.getCollaborationSession().hasWorkspaceConflictNotice(),
			"the initial workspace baseline must not already have a conflict");

		peerSession = new CollaborationSession(null, mpo.toString(), CollaborationUserIdentity.currentUserKey());
		assertEquals(null, peerSession.loadWorkspace(), "both session baselines must start without a saved workspace");
		assertTrue(peerSession.saveWorkspace(new ConflictWorkspace("peer-session-layout")),
			"the peer session must publish a distinct workspace after the UI session captured its baseline");
		peerSession = null;

		assertFalse(onEdt(project::needsSaving), "the opened MPO fixture must begin clean before the user edit");
		Task task = onEdt(() -> project.getTaskList().stream()
			.filter(candidate -> "workspace conflict task".equals(candidate.getName())).findFirst().orElseThrow());
		String savedTaskName = "workspace conflict task saved after conflict";
		editTaskName(robot, frame, task, savedTaskName);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(project::needsSaving),
			"the physical task-name edit must make the Save operation eligible");
		clickFilePageCommand(robot, "save");
		String savedWarning = "The project was saved, but workspace recovery remains unresolved. Both workspace copies were preserved.";
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> !project.needsSaving()
			&& containsText(frame.statusBar, savedWarning)),
			"physical Save did not finish the MPO write and surface the unresolved workspace conflict in the status bar");
		assertFalse(onEdt(project::needsSaving), "workspace conflict must not leave the MPO edit unsaved");

		Project reopened;
		try (var input = Files.newInputStream(mpo)) {
			reopened = new MpoFileImporter().loadProject(input);
		}
		assertEquals("Workspace conflict fixture", reopened.getName(), "the real Save route must retain the MPO project");
		Task persistedTask = reopened.getTaskList().stream().filter(candidate -> savedTaskName.equals(candidate.getName()))
			.findFirst().orElseThrow(() -> new AssertionError("MPO save lost its original task data"));
		assertTrue(persistedTask instanceof NormalTask);
	}

	@Test
	void reopeningMpoClampsOutOfRangeWorkspaceDivider(@TempDir Path tempDirectory) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		captureEnvironment(tempDirectory);
		Path mpo = tempDirectory.resolve("divider-reopen.mpo");
		writeMpo(mpo, "Workspace divider fixture");
		createWindow("microProject — divider restore acceptance");
		installOpenChooser(mpo);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		openMpoThroughBackstage(robot);
		DocumentFrame initial = awaitDocument(mpo);
		project = initial.getProject();
		DocumentFrame.Workspace workspace = onEdt(() -> (DocumentFrame.Workspace) initial.createWorkspace(SavableToWorkspace.VIEW));
		String viewName = onEdt(() -> initial.getActiveTopView().getViewName());
		GanttView.Workspace ganttWorkspace = (GanttView.Workspace) workspace.getViews().get(viewName);
		assertNotNull(ganttWorkspace);
		ganttWorkspace.setDividerLocation(10000);
		Project closingProject = project;
		long initialProjectId = closingProject.getUniqueId();
		SwingUtilities.invokeAndWait(() -> manager.closeDocumentWindow(initial));
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> manager.findFrameForProjectFile(mpo.toString()) == null),
			"the first document did not close");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> ProjectFactory.getInstance().findFromId(initialProjectId) == null
			&& !ProjectFactory.getInstance().hasPendingClose(closingProject)),
			"the first project and its closing workspace publisher did not finish before the peer edit");
		project = null;
		peerSession = new CollaborationSession(null, mpo.toString(), CollaborationUserIdentity.currentUserKey());
		peerSession.loadWorkspace();
		assertTrue(peerSession.saveWorkspace(workspace), "the out-of-range workspace must be saved to disk");
		peerSession.stop();
		peerSession = null;
		CollaborationSession check = new CollaborationSession(null, mpo.toString(), CollaborationUserIdentity.currentUserKey());
		DocumentFrame.Workspace diskWorkspace = (DocumentFrame.Workspace) check.loadWorkspace();
		assertNotNull(diskWorkspace, "the saved workspace must be reloaded from disk");
		assertEquals(10000, ((GanttView.Workspace) diskWorkspace.getViews().get(viewName)).getDividerLocation());
		check.stop();
		openMpoThroughBackstage(robot);
		DocumentFrame reopened = awaitDocument(mpo);
		project = reopened.getProject();
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> reopened.getActiveTopView() instanceof GanttView view
			&& view.isShowing() && view.getWidth() > 0 && view.getDividerLocation() > 0),
			"reopened Gantt view did not lay out its restored workspace");
		SwingUtilities.invokeAndWait(() -> {
			GanttView view = (GanttView) reopened.getActiveTopView();
			assertNotNull(reopened.workspace, "the reopened document must apply the persisted workspace");
			assertEquals(10000, ((GanttView.Workspace) reopened.workspace.getViews().get(viewName)).getDividerLocation(),
				"the actual reopen route must receive the out-of-range saved coordinate");
			SpreadSheet sheet = view.getSpreadSheet();
			int edge = SwingUtilities.convertPoint(sheet, sheet.getColumnModel().getTotalColumnWidth(), 0, view).x;
			assertTrue(edge < view.getWidth() - view.getDividerSize() - 96,
				"the final column must end before the normal pane-width limit: edge=" + edge + " width=" + view.getWidth());
			assertTrue(view.getDividerLocation() <= edge + 2,
				"reopening the MPO must clamp its saved divider to the last column: divider="
					+ view.getDividerLocation() + " edge=" + edge);
			assertTrue(view.getDividerLocation() < 10000, "the saved out-of-range coordinate must be corrected");
		});
	}

	@Test
	void physicalGanttZoomAndScrollSurviveMpoWorkspaceReload(@TempDir Path tempDirectory) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		captureEnvironment(tempDirectory);
		Path mpo = tempDirectory.resolve("gantt-viewport-reopen.mpo");
		writeGanttViewportMpo(mpo);
		createWindow("microProject — Gantt viewport restore acceptance");
		installOpenChooser(mpo);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		openMpoThroughBackstage(robot);
		DocumentFrame initial = awaitDocument(mpo);
		project = initial.getProject();
		Project closingProject = project;
		long projectId = closingProject.getUniqueId();
		GanttView initialView = awaitLaidOutGantt(initial);
		Task selectedTask = onEdt(() -> project.getTaskList().stream()
			.filter(candidate -> "viewport successor".equals(candidate.getName())).findFirst().orElseThrow());
		selectTaskRow(robot, initial, selectedTask);
		long persistedSelectionId = selectedTask.getUniqueId();
		List<TaskScheduleSnapshot> taskScheduleBeforeViewport = onEdt(() -> taskSchedule(project));
		List<DependencySnapshot> dependenciesBeforeViewport = onEdt(() -> dependencySnapshot(project));
		UndoHistorySnapshot undoBeforeViewport = onEdt(() -> undoHistory(project));
		onEdt(() -> {
			initial.getCoord().extendViewBefore(3_650);
			initial.getCoord().extendViewAfter(3_650);
			return null;
		});
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			JScrollBar bar = ganttPane(initialView).getHorizontalScrollBar();
			return bar.getMaximum() > bar.getVisibleAmount();
		}), "the extended fixture must have a scrollable horizontal range");
		int initialScale = onEdt(() -> initial.getCoord().getTimescaleManager().getCurrentScaleIndex());
		boolean canZoomIn = onEdt(() -> initial.getCoord().canZoomIn());
		boolean canZoomOut = onEdt(() -> initial.getCoord().canZoomOut());
		assertTrue(canZoomIn || canZoomOut, "the fixture must begin at a scale that supports physical zoom");
		int wheelDirection = canZoomIn ? -1 : 1;
		Point zoomPoint = viewportCenterOnScreen(initialView);
		robot.mouseMove(zoomPoint.x, zoomPoint.y);
		robot.keyPress(KeyEvent.VK_CONTROL);
		for (int step = 0; step < 3; step++) robot.mouseWheel(wheelDirection);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical Ctrl+wheel Gantt zoom");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> initial.getCoord().getTimescaleManager().getCurrentScaleIndex()
			!= initialScale), "physical Ctrl+wheel did not change the Gantt scale (index=" + initialScale
					+ ", canZoomIn=" + canZoomIn + ", canZoomOut=" + canZoomOut + ")");

		int xAfterZoom = onEdt(() -> ganttPane(initialView).getViewport().getViewPosition().x);
		int scrollbarValueBefore = onEdt(() -> ganttPane(initialView).getHorizontalScrollBar().getValue());
		int scrollbarMaximum = onEdt(() -> ganttPane(initialView).getHorizontalScrollBar().getMaximum());
		int scrollbarExtent = onEdt(() -> ganttPane(initialView).getHorizontalScrollBar().getVisibleAmount());
		Point scrollButton = horizontalIncreaseButtonOnScreen(initialView);
		for (int step = 0; step < 4; step++) {
			robot.mouseMove(scrollButton.x, scrollButton.y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical horizontal scrollbar increase-button scroll");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> ganttPane(initialView).getViewport().getViewPosition().x
			!= xAfterZoom), "physical horizontal scrollbar click did not move the Gantt viewport (button="
					+ scrollButton + ", value=" + scrollbarValueBefore + ", max=" + scrollbarMaximum
					+ ", extent=" + scrollbarExtent + ", x=" + xAfterZoom + ")");
		int scrollbarValueAfter = onEdt(() -> ganttPane(initialView).getHorizontalScrollBar().getValue());

		assertEquals(taskScheduleBeforeViewport, onEdt(() -> taskSchedule(project)),
			"physical zoom and scrolling must not change task dates");
		assertEquals(dependenciesBeforeViewport, onEdt(() -> dependencySnapshot(project)),
			"physical zoom and scrolling must not change dependency endpoints, type, or lag");
		assertEquals(undoBeforeViewport, onEdt(() -> undoHistory(project)),
			"physical zoom and scrolling must not add, remove, or reorder Undo edits");
		int savedScale = onEdt(() -> initial.getCoord().getTimescaleManager().getCurrentScaleIndex());
		Point savedPosition = onEdt(() -> ganttPane(initialView).getViewport().getViewPosition());
		int savedViewWidth = onEdt(() -> ganttPane(initialView).getViewport().getViewSize().width);
		double savedLeftDate = onEdt(() -> initial.getCoord().toTime(savedPosition.x));
		double onePixel = onEdt(() -> Math.abs(initial.getCoord().toTime(savedPosition.x + 1) - savedLeftDate));
		Dimension originalWindowSize = onEdt(window::getSize);
		var displayMode = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDisplayMode();
		System.out.printf("#1563 physical route: screen=%dx%d window=%s zoom=%d->%d scrollbar value=%d->%d max=%d extent=%d click=%s savedX=%d%n",
			displayMode.getWidth(), displayMode.getHeight(), originalWindowSize, initialScale, savedScale,
			scrollbarValueBefore, scrollbarValueAfter, scrollbarMaximum, scrollbarExtent, scrollButton, savedPosition.x);

		SwingUtilities.invokeAndWait(() -> manager.closeDocumentWindow(initial));
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> manager.findFrameForProjectFile(mpo.toString()) == null),
			"the Gantt viewport document did not close");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> ProjectFactory.getInstance().findFromId(projectId) == null
			&& !ProjectFactory.getInstance().hasPendingClose(closingProject)),
			"the Gantt viewport project and its closing workspace publisher did not finish");
		project = null;
		CollaborationSession freshSession = new CollaborationSession(null, mpo.toString(), CollaborationUserIdentity.currentUserKey());
		DocumentFrame.Workspace savedWorkspace;
		try {
			savedWorkspace = (DocumentFrame.Workspace) freshSession.loadWorkspace();
		} finally {
			freshSession.stop();
		}
		assertNotNull(savedWorkspace, "a fresh session must read the workspace written when the MPO closed");
		var diskCoord = (com.microproject.ui.view.timescale.CoordinatesConverter.Workspace) savedWorkspace.getCoord();
		assertEquals(savedScale, diskCoord.getCurrentScaleIndex(),
			"the independently loaded workspace must retain the physical zoom scale");
		String ganttName = onEdt(() -> initialView.getViewName());
		GanttView.Workspace savedGantt = (GanttView.Workspace) savedWorkspace.getViews().get(ganttName);
		assertNotNull(savedGantt);
		assertEquals(savedPosition, ((com.microproject.ui.view.timescale.ScaledScrollPane.Workspace) savedGantt.getScrollPane())
			.getViewPosition(), "the independently loaded workspace must retain the physical scroll position");

		openMpoThroughBackstage(robot);
		DocumentFrame reopened = awaitDocument(mpo);
		project = reopened.getProject();
		GanttView reopenedView = awaitLaidOutGantt(reopened);
		awaitStableViewport(robot, reopenedView);
		SpreadSheet reopenedSheet = onEdt(reopened::getTopSpreadSheet);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> reopened.getSelectedTaskIds().contains(persistedSelectionId)),
			"the MPO reopen must restore the task selection persisted in the workspace");
		Task reopenedSelectedTask = onEdt(() -> project.getTaskList().stream()
			.filter(candidate -> candidate.getUniqueId() == persistedSelectionId).findFirst().orElseThrow());
		assertTrue(onEdt(() -> reopenedSheet.isRowSelected(rowForTask(reopenedSheet, reopenedSelectedTask))),
			"the restored task selection must be visible in the reopened spreadsheet");
		assertEquals(originalWindowSize, onEdt(window::getSize), "the File/Open comparison must use the same window size");
		double reopenedLeftDate = onEdt(() -> reopened.getCoord().toTime(ganttPane(reopenedView).getViewport().getViewPosition().x));
		double reopenedOnePixel = onEdt(() -> {
			int x = ganttPane(reopenedView).getViewport().getViewPosition().x;
			return Math.abs(reopened.getCoord().toTime(x + 1) - reopened.getCoord().toTime(x));
		});
		int reopenedX = onEdt(() -> ganttPane(reopenedView).getViewport().getViewPosition().x);
		int reopenedViewWidth = onEdt(() -> ganttPane(reopenedView).getViewport().getViewSize().width);
		System.out.printf("#1563 viewport evidence: savedOrigin=%d savedEnd=%d savedScale=%d savedX=%d savedLeft=%.0f viewWidth=%d; "
			+ "reopenedOrigin=%d reopenedEnd=%d reopenedScale=%d reopenedX=%d reopenedLeft=%.0f viewWidth=%d extent=%s window=%s%n",
			diskCoord.getOrigin(), diskCoord.getEnd(), savedScale, savedPosition.x, savedLeftDate, savedViewWidth,
			onEdt(() -> reopened.getCoord().getOrigin()), onEdt(() -> reopened.getCoord().getEnd()),
			onEdt(() -> reopened.getCoord().getTimescaleManager().getCurrentScaleIndex()), reopenedX, reopenedLeftDate, reopenedViewWidth,
			onEdt(() -> ganttPane(reopenedView).getViewport().getExtentSize()), onEdt(window::getSize));
		assertTrue(Math.abs(reopenedLeftDate - savedLeftDate) <= Math.max(onePixel, reopenedOnePixel),
			"the MPO File/Open route must restore the saved left-edge date within one pixel: saved=" + savedLeftDate
					+ ", reopened=" + reopenedLeftDate + ", savedX=" + savedPosition.x);
		assertEquals(savedScale, onEdt(() -> reopened.getCoord().getTimescaleManager().getCurrentScaleIndex()),
			"the MPO File/Open route must restore the exact Gantt scale index");
		assertEquals(taskScheduleBeforeViewport, onEdt(() -> taskSchedule(project)),
			"layout restoration must not change task dates");
		assertEquals(dependenciesBeforeViewport, onEdt(() -> dependencySnapshot(project)),
			"layout restoration must retain dependency endpoints, type, and lag");

		double leftBeforeLaterResize = onEdt(() -> {
			JViewport viewport = ganttPane(reopenedView).getViewport();
			return reopened.getCoord().toTime(viewport.getViewPosition().x);
		});
		double leftPixel = onEdt(() -> Math.abs(reopened.getCoord().toTime(1) - reopened.getCoord().toTime(0)));
		int oldWidth = onEdt(() -> window.getWidth());
		Point windowOrigin = onEdt(window::getLocationOnScreen);
		int resizeX = windowOrigin.x + oldWidth - 1;
		int resizeY = windowOrigin.y + onEdt(window::getHeight) / 2;
		// The window can already fill the 1024-pixel reference display, so the
		// right edge is dragged inwards; there is no room to drag it outwards.
		robot.mouseMove(resizeX, resizeY);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int step = 1; step <= 9; step++)
			robot.mouseMove(resizeX - step * 10, resizeY);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical window-edge resize after Gantt restore");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> window.getWidth() <= oldWidth - 50),
			"the physical window-edge drag did not narrow the application window");
		int resizedWindowWidth = onEdt(window::getWidth);
		awaitStableViewport(robot, reopenedView);
		double leftAfterLaterResize = onEdt(() -> {
			JViewport viewport = ganttPane(reopenedView).getViewport();
			return reopened.getCoord().toTime(viewport.getViewPosition().x);
		});
		assertTrue(Math.abs(leftAfterLaterResize - leftBeforeLaterResize) <= leftPixel,
			"a later window resize must preserve the current Gantt left-edge date");
		System.out.printf("#1563 later physical resize: windowWidth=%d->%d leftDate=%.0f->%.0f%n",
			oldWidth, resizedWindowWidth, leftBeforeLaterResize, leftAfterLaterResize);
	}

	@AfterEach
	void restoreEnvironment() throws Exception {
		if (project != null) {
			long projectId = project.getUniqueId();
			DocumentFrame openFrame = manager == null ? null : onEdt(() -> manager.getFrameForProject(project));
			if (openFrame != null) {
				SwingUtilities.invokeAndWait(() -> manager.closeDocumentWindow(openFrame));
				GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> ProjectFactory.getInstance().findFromId(projectId) == null),
					"the GUI acceptance project did not leave the shared portfolio during cleanup");
			}
			if (project.getCollaborationSession() != null) {
				project.getCollaborationSession().stop();
				project.setCollaborationSession(null);
			}
			project = null;
		}
		if (peerSession != null) peerSession.stop();
		if (manager != null) SwingUtilities.invokeAndWait(manager::cleanUp);
		if (window != null) SwingUtilities.invokeAndWait(window::dispose);
		if (environmentCaptured) {
			Alert.setPresenter(null);
			Environment.setRibbonUI(previousRibbon);
			Environment.setNewLook(previousNewLook);
			Environment.setClientSide(previousClientSide);
			UiServices.setFileChooserProvider(previousChooser);
			SessionFactory.getInstance().setJobQueue(previousJobQueue);
			RibbonDisplayPreferences.save(previousRibbonMode);
			UiDispatch.setDispatcher(null);
			if (previousTemporaryRoot == null) System.clearProperty(TemporaryRoot.ROOT_PROPERTY);
			else System.setProperty(TemporaryRoot.ROOT_PROPERTY, previousTemporaryRoot);
		}
	}

	private void captureEnvironment(Path tempDirectory) {
		previousRibbon = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousJobQueue = SessionFactory.getInstance().getJobQueue();
		previousRibbonMode = RibbonDisplayPreferences.load();
		previousTemporaryRoot = System.getProperty(TemporaryRoot.ROOT_PROPERTY);
		System.setProperty(TemporaryRoot.ROOT_PROPERTY, tempDirectory.resolve("isolated-temp").toString());
		environmentCaptured = true;
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		Alert.setPresenter(new SwingAlertPresenter());
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
	}

	private void createWindow(String title) throws Exception {
		Init.initialize();
		assertNotNull(CellStyles.getInstance(), "application cell styles must be initialized before creating the window");
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame(title, null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1200, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(window::isShowing), "GUI acceptance window did not show");
	}

	private void installOpenChooser(Path mpo) {
		SwingFileChooserProvider fallback = new SwingFileChooserProvider();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				return save ? fallback.chooseFileName(true, selectedFileName, parent) : mpo.toString();
			}
			@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				return save ? List.of() : List.of(mpo.toString());
			}
		});
	}

	private void openMpoThroughBackstage(Robot robot) throws Exception {
		click(robot, onEdt(() -> findText(window.getRibbonPanel(), "File", "ファイル")));
		clickNamed(robot, "officeBackstageNav-open");
		clickNamed(robot, "officeBackstageCommand-RibbonOpenProject");
	}

	private DocumentFrame awaitDocument(Path mpo) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			DocumentFrame candidate = manager.findFrameForProjectFile(mpo.toString());
			return candidate != null && candidate.getProject() != null
				&& candidate.getProject().getCollaborationSession() != null;
		}), "File/Open did not initialize the MPO document and its collaboration session");
		return onEdt(() -> manager.findFrameForProjectFile(mpo.toString()));
	}

	private void clickFilePageCommand(Robot robot, String page) throws Exception {
		click(robot, onEdt(() -> findText(window.getRibbonPanel(), "File", "ファイル")));
		clickNamed(robot, "officeBackstageNav-" + page);
	}

	private GanttView awaitLaidOutGantt(DocumentFrame frame) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> frame.getActiveTopView() instanceof GanttView view
			&& view.isShowing() && view.getWidth() > 0 && ganttPane(view).getViewport().getExtentSize().width > 0),
			"Gantt view did not reach a visible viewport layout");
		return onEdt(() -> (GanttView) frame.getActiveTopView());
	}

	private void awaitStableViewport(Robot robot, GanttView view) throws Exception {
		robot.waitForIdle();
		Point previousPosition = null;
		Dimension previousExtent = null;
		int stableSamples = 0;
		for (int attempt = 0; attempt < 20 && stableSamples < 3; attempt++) {
			Thread.sleep(100);
			Point position = onEdt(() -> ganttPane(view).getViewport().getViewPosition());
			Dimension extent = onEdt(() -> ganttPane(view).getViewport().getExtentSize());
			if (position.equals(previousPosition) && extent.equals(previousExtent)) stableSamples++;
			else stableSamples = 0;
			previousPosition = position;
			previousExtent = extent;
		}
		assertTrue(stableSamples >= 3, "Gantt viewport did not settle after the File/Open layout");
	}

	private Point viewportCenterOnScreen(GanttView view) throws Exception {
		return onEdt(() -> {
			JViewport viewport = ganttPane(view).getViewport();
			Point origin = viewport.getLocationOnScreen();
			return new Point(origin.x + viewport.getWidth() / 2, origin.y + viewport.getHeight() / 2);
		});
	}

	private Point horizontalIncreaseButtonOnScreen(GanttView view) throws Exception {
		return onEdt(() -> {
			JScrollBar bar = ganttPane(view).getHorizontalScrollBar();
			Point origin = bar.getLocationOnScreen();
			return new Point(origin.x + bar.getWidth() - 7, origin.y + bar.getHeight() / 2);
		});
	}

	private static com.microproject.ui.view.timescale.ScaledScrollPane ganttPane(Container container) {
		for (Component child : container.getComponents()) {
			if (child instanceof com.microproject.ui.view.timescale.ScaledScrollPane pane) return pane;
			if (child instanceof Container nested) {
				var pane = ganttPaneOrNull(nested);
				if (pane != null) return pane;
			}
		}
		throw new AssertionError("Gantt scaled scroll pane is missing");
	}

	private static com.microproject.ui.view.timescale.ScaledScrollPane ganttPaneOrNull(Container container) {
		for (Component child : container.getComponents()) {
			if (child instanceof com.microproject.ui.view.timescale.ScaledScrollPane pane) return pane;
			if (child instanceof Container nested) {
				var pane = ganttPaneOrNull(nested);
				if (pane != null) return pane;
			}
		}
		return null;
	}

	private static List<TaskScheduleSnapshot> taskSchedule(Project project) {
		return project.getTaskList().stream()
			.map(task -> new TaskScheduleSnapshot(task.getUniqueId(), task.getStart(), task.getEnd())).toList();
	}

	private static List<DependencySnapshot> dependencySnapshot(Project project) {
		return project.getTaskList().stream()
			.flatMap(task -> task.getSuccessorList().stream())
			.map(Dependency.class::cast)
			.map(dependency -> new DependencySnapshot(
				((Task) dependency.getPredecessor()).getUniqueId(),
				((Task) dependency.getSuccessor()).getUniqueId(),
				dependency.getDependencyKind(), dependency.getLag()))
			.sorted(java.util.Comparator.comparingLong(DependencySnapshot::predecessorId)
				.thenComparingLong(DependencySnapshot::successorId))
			.toList();
	}

	private static UndoHistorySnapshot undoHistory(Project project) {
		var controller = project.getUndoController();
		return new UndoHistorySnapshot(snapshotNames(controller.getEditNames()),
			snapshotNames(controller.getUndoNames(50)), snapshotNames(controller.getRedoNames(50)),
			controller.getUndoName(), controller.getRedoName(), controller.canUndo(), controller.canRedo());
	}

	private static List<String> snapshotNames(List<String> names) {
		return names == null ? List.of() : List.copyOf(names);
	}

	private record TaskScheduleSnapshot(long taskId, long start, long end) { }
	private record DependencySnapshot(long predecessorId, long successorId, DependencyType.Kind kind, long lag) { }
	private record UndoHistorySnapshot(List<String> editNames, List<String> undoNames, List<String> redoNames,
		String nextUndo, String nextRedo, boolean canUndo, boolean canRedo) { }

	private void selectTaskRow(Robot robot, DocumentFrame frame, Task task) throws Exception {
		SpreadSheet sheet = onEdt(frame::getTopSpreadSheet);
		int[] cell = onEdt(() -> new int[] { rowForTask(sheet, task), nameColumn(sheet) });
		SwingUtilities.invokeAndWait(window::toFront);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(window::isActive), "application window did not activate for task selection");
		Point point = onEdt(() -> cellCenterOnScreen(sheet, cell[0], cell[1]));
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical task row selection");
		assertEquals(cell[0], onEdt(sheet::getSelectedRow), "Robot must select the task row");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> frame.getSelectedTaskIds().contains(task.getUniqueId())),
			"the physical task-row selection did not reach the document selection");
	}

	private void editTaskName(Robot robot, DocumentFrame frame, Task task, String value) throws Exception {
		SpreadSheet sheet = onEdt(frame::getTopSpreadSheet);
		int[] cell = onEdt(() -> new int[] { rowForTask(sheet, task), nameColumn(sheet) });
		Point point = onEdt(() -> cellCenterOnScreen(sheet, cell[0], cell[1]));
		SwingUtilities.invokeAndWait(window::toFront);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(window::isActive), "application window did not activate for task edit");
		point = onEdt(() -> cellCenterOnScreen(sheet, cell[0], cell[1]));
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical selection of task name cell");
		assertEquals(cell[0], onEdt(sheet::getSelectedRow), "Robot must select the task-name row");
		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(sheet::isEditing), "physical F2 did not start task-name editing");
		JTextComponent input = onEdt(() -> (JTextComponent) ((NameCellComponent) sheet.getEditorComponent()).getTextComponent());
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(input::isFocusOwner), "task-name editor did not receive focus");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		for (char character : value.toCharArray()) {
			int keyCode = character == ' ' ? KeyEvent.VK_SPACE : KeyEvent.getExtendedKeyCodeForChar(character);
			if (keyCode == KeyEvent.VK_UNDEFINED) throw new AssertionError("No physical key for character: " + character);
			robot.keyPress(keyCode);
			robot.keyRelease(keyCode);
		}
		robot.waitForIdle();
		assertEquals(value, onEdt(input::getText), "Robot must deliver the complete replacement task name");
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> !sheet.isEditing() && value.equals(task.getName())
			&& value.equals(renderedTaskName(sheet, task))),
			"physical task-name input did not commit to both model and rendered spreadsheet");
	}

	private static int rowForTask(SpreadSheet sheet, Task task) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int row = 0; row < sheet.getRowCount(); row++) {
			var node = model.getNodeForDisplayRow(row);
			if (node != null && node.getImpl() == task) return row;
		}
		throw new AssertionError("Task is not visible in the task spreadsheet: " + task.getUniqueId());
	}

	private static int nameColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int modelColumn = 0; modelColumn < model.getColumnCount(); modelColumn++) {
			var field = model.getFieldInColumn(modelColumn);
			if (field != null && field.isNameField()) return sheet.convertColumnIndexToView(modelColumn);
		}
		throw new AssertionError("Task-name column is absent from the visible spreadsheet");
	}

	private static Point cellCenterOnScreen(SpreadSheet sheet, int row, int column) {
		sheet.scrollRectToVisible(sheet.getCellRect(row, column, true));
		Rectangle cell = sheet.getCellRect(row, column, true);
		Point origin = sheet.getLocationOnScreen();
		return new Point(origin.x + cell.x + Math.max(2, cell.width / 2), origin.y + cell.y + cell.height / 2);
	}

	private static String renderedTaskName(SpreadSheet sheet, Task task) {
		int row = rowForTask(sheet, task);
		int column = nameColumn(sheet);
		Component rendered = sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column);
		if (rendered instanceof NameCellComponent nameCell) return nameCell.getText();
		if (rendered instanceof JLabel label) return label.getText();
		return rendered.toString();
	}

	private void clickNamed(Robot robot, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			Component component = named(window, name);
			return component instanceof AbstractButton button && button.isShowing() && button.isEnabled();
		}), "Backstage command is not visible and enabled: " + name);
		click(robot, onEdt(() -> named(window, name)));
	}

	private void click(Robot robot, Component component) throws Exception {
		assertNotNull(component, "physical target component is missing");
		SwingUtilities.invokeAndWait(window::toFront);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(window::isActive), "application window did not activate");
		Point point = onEdt(() -> {
			Rectangle bounds = component.getBounds();
			Point origin = component.getLocationOnScreen();
			return new Point(origin.x + Math.max(2, bounds.width / 2), origin.y + Math.max(2, bounds.height / 2));
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical click " + component.getName());
	}

	private static boolean containsText(Component root, String expected) {
		if (root instanceof JLabel label && expected.equals(label.getText())) return true;
		if (root instanceof Container container)
			for (Component child : container.getComponents()) if (containsText(child, expected)) return true;
		return false;
	}

	private static Component named(Component root, String name) {
		if (root == null) return null;
		if (name.equals(root.getName())) return root;
		if (root instanceof Container container)
			for (Component child : container.getComponents()) {
				Component found = named(child, name);
				if (found != null) return found;
			}
		return null;
	}

	private static Component findText(Component root, String... labels) {
		if (root instanceof AbstractButton button && button.getText() != null
				&& java.util.Arrays.stream(labels).anyMatch(label -> label.equalsIgnoreCase(button.getText().trim()))) return button;
		if (root instanceof Container container)
			for (Component child : container.getComponents()) {
				Component found = findText(child, labels);
				if (found != null) return found;
			}
		return null;
	}

	private static boolean onEdtUnchecked(Callable<Boolean> action) {
		try { return onEdt(action); }
		catch (Exception failure) { throw new IllegalStateException("Could not inspect Swing state on EDT", failure); }
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeLater(task);
		return task.get(5, TimeUnit.SECONDS);
	}

	private static void writeMpo(Path target, String projectName) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project source = Project.createProject(ResourcePool.createRourcePool("workspace-conflict-pool", undo), undo);
		source.initialize(false, false);
		source.setName(projectName);
		NormalTask task = source.createScriptedTask();
		task.setName("workspace conflict task");
		source.recalculate();
		MpoFileImporter exporter = new MpoFileImporter();
		exporter.setProject(source);
		exporter.setFileName(target.toString());
		exporter.exportFile();
		assertTrue(Files.isRegularFile(target), "fixed MPO fixture must be written for the GUI Open route");
	}

	private static void writeGanttViewportMpo(Path target) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project source = Project.createProject(ResourcePool.createRourcePool("gantt-viewport-pool", undo), undo);
		source.initialize(false, false);
		source.setName("Gantt viewport fixture");
		NormalTask predecessor = source.createScriptedTask();
		predecessor.setName("viewport predecessor");
		NormalTask successor = source.createScriptedTask();
		successor.setName("viewport successor");
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 86_400_000L, source);
		source.recalculate();
		MpoFileImporter exporter = new MpoFileImporter();
		exporter.setProject(source);
		exporter.setFileName(target.toString());
		exporter.exportFile();
		assertTrue(Files.isRegularFile(target), "fixed MPO fixture must be written for the GUI Open route");
	}

	private record ConflictWorkspace(String marker) implements WorkspaceSetting {
		private static final long serialVersionUID = 1L;
	}
}
