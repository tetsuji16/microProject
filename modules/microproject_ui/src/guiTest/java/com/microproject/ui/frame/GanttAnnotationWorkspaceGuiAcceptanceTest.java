/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.MenuSelectionManager;
import javax.swing.UIManager;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.i18n.Messages;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.dialog.SheetTextStylesDialog;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiServices;
import com.microproject.workspace.SavableToWorkspace;

/** Physical chart, ribbon and native workspace parity for #2126. */
class GanttAnnotationWorkspaceGuiAcceptanceTest {
	private static final String RESOURCE = GanttView.ANNOTATION_FIELD_RESOURCE_NAMES;
	private static final String TASK = GanttView.ANNOTATION_FIELD_TASK_NAME;
	private static final String HIDDEN = Gantt.ANNOTATION_FIELD_HIDDEN;
	private static final List<String> LABEL_ACTIONS = List.of(MenuActionConstants.ACTION_LABEL_RESOURCE_NAMES,
		MenuActionConstants.ACTION_LABEL_TASK_NAME);

	@Test
	void drawingToolDragPaintsShapesAndEscapeDoesNotCommit() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		var project = project("Draw on chart");
		var task = addTasks(project);
		try (var app = GuiProjectWindow.open(project)) {
			var frame = app.manager().getCurrentFrame();
			var chart = frame.getGanttView().getGantt();
			Point taskPoint = onEdt(() -> {
				var sheet = frame.getActiveSpreadSheet();
				for (int i = 0; i < chart.getCache().getSize(); i++) {
					if (!(chart.getCache().getElementAt(i) instanceof GraphicNode row) || row.getNode().getImpl() != task) continue;
					var cell = sheet.getCellRect(i, 1, true);
					var p = sheet.getLocationOnScreen();
					p.translate(cell.x + cell.width / 2, cell.y + cell.height / 2);
					return p;
				}
				throw new AssertionError("Task row missing");
			});
			app.robot().mouseMove(taskPoint.x, taskPoint.y);
			app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
			app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.await(() -> onEdt(() -> GanttDrawingCommand.available(app.manager())), "task was not selected");
			selectTab(app, "GanttChartFormat.contextualTitle");
			long start = task.getStart(), end = task.getEnd();
			for (int step = 0; step < 3; step++) {
				boolean cancel = step == 0, text = step == 2;
				clickRibbon(app, "RibbonGanttDrawings");
				var dialog = onEdt(() -> java.util.Arrays.stream(Window.getWindows())
					.filter(w -> w instanceof JDialog jd && w.isShowing() && menuText("RibbonGanttDrawings.text").equals(jd.getTitle()))
					.map(JDialog.class::cast).findFirst().orElseThrow());
				WindowAcceptanceAssertions.clickComponent(app.robot(), onEdt(() -> named(dialog, text ? "ganttDrawTextBox" : "ganttDrawRectangle")));
				WindowAcceptanceAssertions.clickComponent(app.robot(), GuiAcceptanceSupport.findShowingButtonByText(dialog, UIManager.getString("OptionPane.okButtonText")));
				GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing() && chart.isFocusOwner()), "chart was not armed");
				Point a = onEdt(() -> { var p = chart.getLocationOnScreen(); var r = chart.getVisibleRect(); p.translate(r.x + (text ? 155 : 50), r.y + 80); return p; });
				var robot = app.robot();
				robot.mouseMove(a.x + 40, a.y + 18); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
				robot.mouseMove(a.x, a.y);
				if (cancel) {
					robot.keyPress(KeyEvent.VK_ESCAPE); robot.keyRelease(KeyEvent.VK_ESCAPE);
				}
				robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
				robot.waitForIdle();
				if (text) {
					GuiAcceptanceSupport.await(() -> onEdt(() -> {
						var editor = GanttDrawingRibbonGuiAcceptanceTest.textEditor(chart);
						return editor != null && editor.isFocusOwner();
					}), "the drawn text box did not take the typing");
					robot.keyPress(KeyEvent.VK_A); robot.keyRelease(KeyEvent.VK_A);
					robot.keyPress(KeyEvent.VK_B); robot.keyRelease(KeyEvent.VK_B);
					robot.mouseMove(a.x + 20, a.y + 60);
					robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
					GuiAcceptanceSupport.await(() -> onEdt(() -> GanttDrawingRibbonGuiAcceptanceTest.textEditor(chart) == null
						&& project.getGanttDrawings().size() == 2), "a click elsewhere did not finish the text box");
				}
				if (cancel) assertTrue(project.findGanttDrawings() == null || project.findGanttDrawings().isEmpty());
				else {
					GuiAcceptanceSupport.await(() -> robot.getPixelColor(a.x + 20, a.y + 9).getRGB() == 0xff80ddd6, "drawn rectangle not painted");
					var d = project.getGanttDrawings().getDrawings().getLast();
					assertEquals(text ? "ab" : "", d.text());
					assertEquals(text ? com.microproject.model.gantt.GanttDrawing.Kind.TEXT_BOX
						: com.microproject.model.gantt.GanttDrawing.Kind.RECTANGLE, d.kind());
					assertEquals(40d, d.width());
					assertEquals(18d, d.height());
					assertEquals(task.getUniqueId(), d.anchorTaskUniqueId());
				}
			}
			assertEquals(start, task.getStart()); assertEquals(end, task.getEnd());
		}
	}

	@Test
	void drawingRibbonAddsAndRemovesOnlyTheChosenRectangle() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		var project = project("Drawing controls");
		var task = addTasks(project);
		var sentinel = project.getGanttDrawings().add(project, com.microproject.model.gantt.GanttDrawing.Kind.LINE,
			task.getUniqueId(), com.microproject.model.gantt.GanttDrawing.AnchorSide.START, 0,2,12,2,0xff111111,0,"");
		try (var app = GuiProjectWindow.open(project)) {
			var frame = app.manager().getCurrentFrame();
			var chart = frame.getGanttView().getGantt();
			int row = onEdt(() -> {
				for (int i=0;i<chart.getCache().getSize();i++)
					if (chart.getCache().getElementAt(i) instanceof GraphicNode g && g.getNode().getImpl()==task) return i;
				return -1;
			});
			assertTrue(row >= 0);
			Point point = onEdt(() -> {
				var sheet = frame.getActiveSpreadSheet(); Rectangle cell=sheet.getCellRect(row,1,true);
				sheet.scrollRectToVisible(cell); var pt=sheet.getLocationOnScreen(); pt.translate(cell.x+cell.width/2,cell.y+cell.height/2); return pt;
			});
			app.robot().mouseMove(point.x,point.y); app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
			app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.await(() -> onEdt(() -> GanttDrawingCommand.available(app.manager())), "drawing target not selected");
			selectTab(app,"GanttChartFormat.contextualTitle");
			long start=task.getStart(), finish=task.getEnd();
			Point pixel=onEdt(() -> {
				var region=annotationArea(chart,task);
				assertNotNull(region);
				var pt=chart.getLocationOnScreen();pt.translate(region.x+5,region.y+5);return pt;
			});
			int fill=0xff80ddd6;
			onEdt(() -> {project.markSaved(); return null;});
			for (int step=0;step<3;step++) {
				clickRibbon(app,"RibbonGanttDrawings");
				var dialog=onEdt(() -> java.util.Arrays.stream(Window.getWindows())
					.filter(w -> w instanceof JDialog jd && w.isShowing() && menuText("RibbonGanttDrawings.text").equals(jd.getTitle()))
					.map(JDialog.class::cast).findFirst().orElseThrow());
				if(step==2) {
					WindowAcceptanceAssertions.clickComponent(app.robot(),onEdt(() -> named(dialog,"ganttDrawingRemove")));
					JComboBox<?> combo=onEdt(() -> UiComponentWalker.flatten(dialog).stream().filter(c->"ganttDrawingSelection".equals(c.getName())).map(JComboBox.class::cast).findFirst().orElseThrow());
					assertEquals(2, onEdt(combo::getItemCount));
					WindowAcceptanceAssertions.clickComponent(app.robot(),combo);
					app.robot().keyPress(KeyEvent.VK_END);app.robot().keyRelease(KeyEvent.VK_END);
					app.robot().keyPress(KeyEvent.VK_ENTER);app.robot().keyRelease(KeyEvent.VK_ENTER);
					assertEquals(1,onEdt(combo::getSelectedIndex));
				}
				if(step==0) { app.robot().keyPress(KeyEvent.VK_ESCAPE); app.robot().keyRelease(KeyEvent.VK_ESCAPE); }
				else WindowAcceptanceAssertions.clickComponent(app.robot(),GuiAcceptanceSupport.findShowingButtonByText(dialog,UIManager.getString("OptionPane.okButtonText")));
				GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()), "drawing dialog failed to close");
				if(step==0) {
					assertEquals(List.of(sentinel), project.getGanttDrawings().getDrawings());
					assertTrue(!project.needsSaving(), "Escape must not dirty the document");
				}
				if(step==1) {
					var d=project.getGanttDrawings().getDrawings().get(1);
					assertTrue(project.needsSaving());
					GuiAcceptanceSupport.await(() -> app.robot().getPixelColor(pixel.x,pixel.y).getRGB()==fill, "added rectangle not drawn");
					assertEquals(task.getUniqueId(),d.anchorTaskUniqueId());
					assertEquals(com.microproject.model.gantt.GanttDrawing.Kind.RECTANGLE,d.kind());
				}
			}
			assertEquals(List.of(sentinel),project.getGanttDrawings().getDrawings());
			GuiAcceptanceSupport.await(() -> app.robot().getPixelColor(pixel.x,pixel.y).getRGB()!=fill, "deleted rectangle still visible");
			for(int k : new int[]{KeyEvent.VK_Z,KeyEvent.VK_Y}) {
				app.robot().keyPress(KeyEvent.VK_CONTROL);app.robot().keyPress(k);
				app.robot().keyRelease(k);app.robot().keyRelease(KeyEvent.VK_CONTROL);
				int count=k==KeyEvent.VK_Z?1:0;
				GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size()==count+1)
					&& (app.robot().getPixelColor(pixel.x,pixel.y).getRGB()==fill)==(count==1), "history did not update model and actual screen");
			}
			onEdt(() -> {project.setReadOnly(true);return null;});
			assertTrue(onEdt(() -> !GanttDrawingCommand.available(app.manager())), "read-only drawing commands must refuse writes");
			assertEquals(start,task.getStart()); assertEquals(finish,task.getEnd());
		}
	}

	@Test
	void trackingLayoutReopensAndPaintsItsSavedProfile(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		var first = project("Tracking profile owner");
		var task = addTasks(first);
		final int magenta = 0xef19c2;
		first.getGanttBarFormatOverrides().set("TrackingGantt", task.getUniqueId(),
			new com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat(0x22bb33, 0x22bb33, 0x22bb33));
		first.getGanttBarFormatOverrides().set("Gantt", task.getUniqueId(),
			new com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat(magenta, magenta, magenta));
		Path file = temp.resolve("tracking-profile.mpo");
		try (var app = GuiProjectWindow.open(first)) {
			selectTab(app, "GanttChartFormat.contextualTitle");
			GuiAcceptanceSupport.await(() -> magentaRows(app) > 3, "standard view must paint its own custom color");
			int standardHeight = magentaRows(app);
			styleDialog(app, "RibbonLayout", "standard", "Tracking", true);
			styleDialog(app, "RibbonLayout", "Tracking", "standard", false);
			styleDialog(app, "RibbonBarStyles", "Tracking", null, false);
			GuiAcceptanceSupport.await(() -> { int h = magentaRows(app); return h > 0 && h < standardHeight; },
				"Tracking layout should paint a narrower current bar without taking the other view's color");
			UiServices.setFileChooserProvider((save, selected, owner) -> file.toString());
			selectTab(app, "FileRibbonTask.title");
			clickNamed(app, "officeBackstageNav-saveAs");
			clickNamed(app, "officeBackstageCommand-RibbonSaveProjectAs");
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(file) && onEdt(() ->
				file.toString().equals(first.getFileName()) && !first.isDirty() && hasBoundCollaboration(first)
					&& !app.manager().getJobQueue().hasExecutingJobs()),
				"native Save As did not complete");
			byte[] bytes = Files.readAllBytes(file);
			var savedTime = Files.getLastModifiedTime(file);
			closeTrackingProfile(app, first);
			selectTab(app, "FileRibbonTask.title");
			clickNamed(app, "officeBackstageNav-open");
			clickNamed(app, "officeBackstageCommand-RibbonOpenProject");
			GuiAcceptanceSupport.await(() -> onEdt(() -> {
				var frame = app.manager().findFrameForProjectFile(file.toString());
				return frame != null && frame == app.manager().getCurrentFrame() && frame.getProject() != first
					&& hasBoundCollaboration(frame.getProject()) && frame.getProject().getCollaborationWorkspace() == null
					&& !app.manager().getJobQueue().hasExecutingJobs();
			}), "fresh document did not reopen");
			GuiAcceptanceSupport.await(() -> { int h = magentaRows(app); return h > 0 && h < standardHeight; },
				"Tracking layout should paint a narrower current bar without taking the other view's color");
			selectTab(app, "GanttChartFormat.contextualTitle");
			styleDialog(app, "RibbonLayout", "Tracking", null, false);
			selectTab(app, "ViewRibbonTask.title");
			clickRibbon(app, "RibbonTrackingGantt");
			GuiAcceptanceSupport.await(() -> onEdt(() -> com.microproject.ui.menu.MenuActionConstants.ACTION_TRACKING_GANTT
					.equals(app.manager().getCurrentFrame().getTopViewId()))
				&& coloredRows(app, true) > 0 && magentaRows(app) == 0,
				"the actual Tracking Gantt must paint its own green task override after reopen, not Standard's magenta");
			var frame = onEdt(app.manager()::getCurrentFrame);
			var reopened = frame.getProject();
			var beforeReport = reopened.getGanttBarFormatOverrides().snapshot();
			assertTrue(!reopened.needsSaving(), "reopen and navigation must not dirty the saved document");
			selectTab(app, "ReportRibbonTask.title");
			clickRibbon(app, "RibbonReport");
			selectTab(app, "ViewRibbonTask.title");
			WindowAcceptanceAssertions.clickComponent(app.robot(),
				RibbonGuiSupport.openAndFindLowerView(app.robot(), app.window(), "RibbonReportDetailGantt"));
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveTopView() == frame.getReportView()
				&& frame.getActiveBottomView() == frame.getGanttView() && frame.getGanttView().isShowing()),
				"Report and the real lower Standard Gantt must both stay visible");
			assertEquals(beforeReport, reopened.getGanttBarFormatOverrides().snapshot(),
				"navigation from Tracking Gantt into the Report lower pane must not write either saved profile");
			assertTrue(!reopened.needsSaving(), "opening the lower Gantt is not a document edit");
			assertTrue(onEdt(() -> frame.getGanttView().getGantt().isTrackingBarStyle()),
				"the lower Standard view must apply its saved compact profile");
			GuiAcceptanceSupport.await(() -> magentaRows(app) > 0 && coloredRows(app, true) == 0,
				"the compact lower Standard Gantt must paint its own saved magenta override");
			assertArrayEquals(bytes, Files.readAllBytes(file));
			// Closing only the test window does not close the reopened project or stop its
			// collaboration poller. Finish the real document-close route before @TempDir.
			closeTrackingProfile(app, reopened);
			assertArrayEquals(bytes, Files.readAllBytes(file), "closing the reopened profile must not save the MPO");
			assertEquals(savedTime, Files.getLastModifiedTime(file));
		}
	}

	private static void closeTrackingProfile(GuiProjectWindow app, Project project) throws Exception {
		var session = onEdt(project::getCollaborationSession);
		assertNotNull(session, "the saved profile must have a real collaboration session");
		close(app, project);
		assertTrue(onEdt(() -> project.getCollaborationSession() == null), "normal document close must detach its session");
		GuiAcceptanceSupport.await(() -> !com.microproject.collaboration.CollaborationSession.stoppedSessionsStillHoldingFiles()
			.contains(session.getSidecarFileName()), "the closed profile still owns same-path collaboration files");
	}

	private static int magentaRows(GuiProjectWindow app) {
		return coloredRows(app, false);
	}

	private static int coloredRows(GuiProjectWindow app, boolean green) {
		Rectangle bounds = onEdt(() -> {
			var chart = app.manager().getCurrentFrame().getGanttView().getGantt();
			var visible = chart.getVisibleRect();
			var origin = chart.getLocationOnScreen();
			visible.translate(origin.x, origin.y);
			return visible;
		});
		if (bounds.isEmpty()) return 0;
		var shot = app.robot().createScreenCapture(bounds);
		int rows = 0;
		for (int y = 0; y < shot.getHeight(); y++) {
			int matches = 0;
			for (int x = 0; x < shot.getWidth(); x++) {
				int rgb = shot.getRGB(x, y);
				int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
				// The bars are bright; the colored edges of LCD text are dark and must not count as a bar (#3732).
				if ((green ? g > 150 && g > r + 100 && g > b + 85 : r > 200 && r > g + 65 && b > g + 55) && ++matches >= 6) { rows++; break; }
			}
		}
		return rows;
	}

	private static void styleDialog(GuiProjectWindow app, String command, String expected, String next, boolean accept)
			throws Exception {
		clickRibbon(app, command);
		String title = menuText(command + ".text");
		java.util.function.Supplier<JDialog> showing = () -> java.util.Arrays.stream(Window.getWindows())
			.filter(w -> w instanceof JDialog d && d.isShowing() && title.equals(d.getTitle()))
			.map(JDialog.class::cast).findFirst().orElse(null);
		GuiAcceptanceSupport.await(() -> onEdt(showing::get) != null, "bar style dialog did not open");
		var dialog = onEdt(showing::get);
		JComboBox<?> combo = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
			.filter(c -> c instanceof JComboBox<?> box && box.getItemCount() == 2 && "Tracking".equals(box.getItemAt(1)))
			.map(JComboBox.class::cast).findFirst().orElseThrow());
		assertEquals(expected, onEdt(combo::getSelectedItem));
		if (next != null) {
			WindowAcceptanceAssertions.clickComponent(app.robot(), combo);
			int key = next.equals("Tracking") ? KeyEvent.VK_END : KeyEvent.VK_HOME;
			app.robot().keyPress(key); app.robot().keyRelease(key);
			app.robot().keyPress(KeyEvent.VK_ENTER); app.robot().keyRelease(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> onEdt(() -> next.equals(combo.getSelectedItem())), "style not chosen");
		}
		WindowAcceptanceAssertions.clickComponent(app.robot(), GuiAcceptanceSupport.findShowingButtonByText(dialog,
			UIManager.getString(accept ? "OptionPane.okButtonText" : "OptionPane.cancelButtonText")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()), "bar style dialog did not close");
	}

	@Test
	void fileOpenPaintsTheSavedDrawingAtItsAnchoredScreenPosition(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		Project original = project("Gantt drawing round trip");
		NormalTask task = addTasks(original);
		final int fill = 0xff15c863;
		original.getGanttDrawings().add(original, com.microproject.model.gantt.GanttDrawing.Kind.RECTANGLE,
			task.getUniqueId(), com.microproject.model.gantt.GanttDrawing.AnchorSide.START,
			10, 5, 24, 15, 0xff000000, fill, "");
		Path saved = temp.resolve("drawing.mpo");
		try (GuiProjectWindow app = GuiProjectWindow.open(original)) {
			UiServices.setFileChooserProvider((save, selected, owner) -> saved.toString());
			selectTab(app, "FileRibbonTask.title");
			clickNamed(app, "officeBackstageNav-saveAs");
			clickNamed(app, "officeBackstageCommand-RibbonSaveProjectAs");
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(saved) && onEdt(() ->
				saved.toString().equals(original.getFileName()) && !app.manager().getJobQueue().hasExecutingJobs()),
				"native Save As did not finish");
			byte[] bytes = Files.readAllBytes(saved);
			close(app, original);
			selectTab(app, "FileRibbonTask.title");
			clickNamed(app, "officeBackstageNav-open");
			clickNamed(app, "officeBackstageCommand-RibbonOpenProject");
			GuiAcceptanceSupport.await(() -> onEdt(() -> {
				var frame = app.manager().findFrameForProjectFile(saved.toString());
				return frame != null && frame == app.manager().getCurrentFrame()
					&& frame.getProject() != original && !app.manager().getJobQueue().hasExecutingJobs();
			}), "fresh document did not open");
			var chart = onEdt(() -> app.manager().getCurrentFrame().getGanttView().getGantt());
			Point expected = onEdt(() -> {
				int x = (int)Math.round(chart.getCoord().toX(task.getStart())) + 16;
				chart.scrollRectToVisible(new Rectangle(x - 3, 7, 8, 8));
				Point origin = chart.getLocationOnScreen();
				return new Point(origin.x + x, origin.y + 10);
			});
			GuiAcceptanceSupport.await(() -> app.robot().getPixelColor(expected.x, expected.y).getRGB() == fill,
				"reopened saved drawing was not painted at the expected physical screen pixel");
			assertArrayEquals(bytes, Files.readAllBytes(saved), "open and paint must not write the original MPO");
		}
	}

	@Test
	void popupAndRibbonDialogsKeepOnePaintedWorkspaceChoice(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		var settings = new GlobalPreferences();
		String previousText = settings.getDefaultGanttBarText();
		String previousPosition = settings.getDefaultGanttBarTextPosition();
		try {
			settings.setDefaultGanttBarText(RESOURCE);
			settings.setDefaultGanttBarTextPosition(GlobalPreferences.GANTT_BAR_TEXT_POSITION_RIGHT);
			Project first = project("Annotation original");
			NormalTask annotated = addTasks(first);
			try (GuiProjectWindow app = GuiProjectWindow.open(first)) {
				exerciseAnnotationJourneys(app, first, annotated, temp.resolve("annotation.mpo"));
			}
		} finally {
			var currentSettings = new GlobalPreferences();
			currentSettings.setDefaultGanttBarText(previousText);
			currentSettings.setDefaultGanttBarTextPosition(previousPosition);
		}
	}

	private static void exerciseAnnotationJourneys(GuiProjectWindow app, Project first, NormalTask annotated, Path saved)
			throws Exception {
		DocumentFrame firstFrame = onEdt(app.manager()::getCurrentFrame);
		GanttView firstView = onEdt(firstFrame::getGanttView);
		Gantt chart = onEdt(firstView::getGantt);
		boolean resourceGridlines = onEdt(() -> {
			// Non-default per-view sentinel in this same document; do not change personal defaults.
			boolean visible = !app.manager().getPreferences().isShowRowLines();
			ChartStyleCommands.applySheetGridVisibility(firstFrame.getResourceView(), visible);
			return visible;
		});
		assertIndependentResourceGridlines(firstFrame, resourceGridlines);
		onEdt(() -> {
			first.markSaved();
			return null;
		});
		var snapshot = onEdt(first::captureDirtyState);
		var undo = onEdt(() -> first.getUndoController().getUndoNames(100));
		long start = onEdt(annotated::getStart);
		long finish = onEdt(annotated::getEnd);
		selectTab(app, "GanttChartFormat.contextualTitle");
		awaitChoice(app, firstView, RESOURCE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> annotationArea(chart, annotated) != null),
			"the real task must have room for its annotation beside a visible bar");
		Rectangle region = onEdt(() -> annotationArea(chart, annotated));

		choosePopupLabel(app, chart, "Gantt.Popup.annotationTaskNames");
		awaitChoice(app, firstView, TASK);
		BufferedImage taskPaint = onEdt(() -> paintRegion(chart, region));
		assertIndependentResourceGridlines(firstFrame, resourceGridlines);

		choosePopupLabel(app, chart, "Gantt.Popup.annotationHidden");
		awaitChoice(app, firstView, HIDDEN);
		BufferedImage hiddenPaint = onEdt(() -> paintRegion(chart, region));
		assertIndependentResourceGridlines(firstFrame, resourceGridlines);
		assertTrue(differentPixels(taskPaint, hiddenPaint) > 20, "hiding must remove visible task-name geometry");

		// Opening and accepting each real dialog without changing Hidden must not turn it back into Resource.
		confirmLabelDialog(app, "RibbonTextStyles", "Gantt.Popup.annotationHidden", null);
		awaitChoice(app, firstView, HIDDEN);
		confirmLabelDialog(app, "RibbonLayout", "Gantt.Popup.annotationHidden", null);
		awaitChoice(app, firstView, HIDDEN);

		// The ribbon's normal single-click route and the same paint area must now show the assigned resource.
		var resourceButton = RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), "RibbonLabelResourceNames");
		assertTrue(onEdt(() -> !resourceButton.isSelected()), "the real Resource Names control must not be selected in Hide mode");
		WindowAcceptanceAssertions.clickComponent(app.robot(), resourceButton);
		awaitChoice(app, firstView, RESOURCE);
		BufferedImage resourcePaint = onEdt(() -> paintRegion(chart, region));
		assertIndependentResourceGridlines(firstFrame, resourceGridlines);
		assertTrue(differentPixels(resourcePaint, hiddenPaint) > 20, "the assigned resource must paint beside its task");
		assertTrue(differentPixels(resourcePaint, taskPaint) > 20, "resource and task modes draw different label geometry");

		clickRibbon(app, "RibbonLabelResourceNames");
		awaitChoice(app, firstView, HIDDEN);
		assertTrue(differentPixels(resourcePaint, onEdt(() -> paintRegion(chart, region))) > 20,
			"repeating Resource Names must remove the label");
		clickRibbon(app, "RibbonLabelResourceNames");
		awaitChoice(app, firstView, RESOURCE);
		confirmLabelDialog(app, "RibbonTextStyles", "RibbonLabelResourceNames.text", "RibbonLabelTaskName.text");
		awaitChoice(app, firstView, TASK);
		confirmLabelDialog(app, "RibbonLayout", "RibbonLabelTaskName.text", "Gantt.Popup.annotationHidden");
		awaitChoice(app, firstView, HIDDEN);
		clickRibbon(app, "RibbonLabelTaskName");
		awaitChoice(app, firstView, TASK);
		clickRibbon(app, "RibbonLabelTaskName");
		awaitChoice(app, firstView, HIDDEN);
		assertTrue(differentPixels(taskPaint, onEdt(() -> paintRegion(chart, region))) > 20,
			"repeating Task Name must remove the label");
		assertEquals(snapshot, onEdt(first::captureDirtyState), "annotation changes must not dirty the model");
		assertEquals(undo, onEdt(() -> first.getUndoController().getUndoNames(100)), "annotation changes are not Undo edits");
		assertEquals(start, onEdt(annotated::getStart));
		assertEquals(finish, onEdt(annotated::getEnd));

		// An existing view keeps Hidden when the default changes; a fresh, separate document uses Task.
		DocumentFrame peer = onEdt(() -> {
			app.manager().getPreferences().setDefaultGanttBarText(TASK);
			return app.manager().addProjectFrame(project("Fresh annotation default"));
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> app.manager().getCurrentFrame() == peer), "peer did not activate");
		assertEquals(TASK, onEdt(() -> peer.getGanttView().getCurrentAnnotationFieldId()));
		assertEquals(HIDDEN, onEdt(firstView::getCurrentAnnotationFieldId));
		close(app, peer.getProject());
		app.activate();
		onEdt(() -> { app.manager().activateDocumentWindow(firstFrame); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> app.manager().getCurrentFrame() == firstFrame), "original did not reactivate");
		awaitChoice(app, firstView, HIDDEN);

		// The real File commands run with a deterministic file picker destination.
		assertTrue(onEdt(() -> !hasBoundCollaboration(first)), "the unsaved document must start with no native binding");
		UiServices.setFileChooserProvider((save, selected, owner) -> saved.toString());
		selectTab(app, "FileRibbonTask.title");
		clickNamed(app, "officeBackstageNav-saveAs");
		clickNamed(app, "officeBackstageCommand-RibbonSaveProjectAs");
		// The post-save EDT callback binds the new session and writes its local workspace.
		GuiAcceptanceSupport.await(() -> Files.isRegularFile(saved) && onEdt(() ->
			saved.toString().equals(first.getFileName()) && !first.isDirty() && hasBoundCollaboration(first)
			&& !app.manager().getJobQueue().hasExecutingJobs()), "native Save As and workspace binding did not complete");
		byte[] written = Files.readAllBytes(saved);
		var writtenTime = Files.getLastModifiedTime(saved);
		assertEquals(Project.GanttAnnotation.HIDDEN, archivedAnnotation(saved));
		close(app, first);

		selectTab(app, "FileRibbonTask.title");
		clickNamed(app, "officeBackstageNav-open");
		clickNamed(app, "officeBackstageCommand-RibbonOpenProject");
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			DocumentFrame frame = app.manager().findFrameForProjectFile(saved.toString());
			// The open EDT callback binds collaboration, restores Workspace, and
			// clears the import staging slot before this independent EDT probe can run.
			return frame != null && frame == app.manager().getCurrentFrame() && hasBoundCollaboration(frame.getProject())
				&& frame.getProject().getCollaborationWorkspace() == null && !app.manager().getJobQueue().hasExecutingJobs();
		}), "the saved project and its local workspace did not open as a fresh document");
		DocumentFrame reloaded = onEdt(app.manager()::getCurrentFrame);
		assertNotSame(first, reloaded.getProject());
		GanttView restoredView = onEdt(reloaded::getGanttView);
		awaitChoice(app, restoredView, HIDDEN);
		assertTrue(onEdt(() -> restoredView.getGantt().isAnnotationHidden()));
		// The Resource Sheet option is local workspace state, not a portable MPO setting.
		assertIndependentResourceGridlines(reloaded, resourceGridlines);
		assertArrayEquals(written, Files.readAllBytes(saved), "opening must not rewrite the MPO");
		assertEquals(writtenTime, Files.getLastModifiedTime(saved));

		// The only edit after fresh Open is the chart choice. Exercise the physical Save shortcut.
		choosePopupLabel(app, restoredView.getGantt(), "Gantt.Popup.annotationTaskNames");
		awaitChoice(app, restoredView, TASK);
		assertTrue(onEdt(() -> !reloaded.getProject().needsSaving()));
		assertTrue(onEdt(() -> reloaded.getProject().getGanttAnnotationState().pending()));
		UiServices.setFileChooserProvider((save, selected, owner) -> {
			throw new AssertionError("ordinary Save on a clean existing MPO must not show Save As");
		});
		var robot = app.robot();
		int modifier = System.getProperty("os.name", "").startsWith("Mac") ? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
		robot.keyPress(modifier);
		try {
			robot.keyPress(KeyEvent.VK_S);
			robot.keyRelease(KeyEvent.VK_S);
		} finally {
			robot.keyRelease(modifier);
		}
		GuiAcceptanceSupport.await(() -> onEdt(() -> !reloaded.getProject().getGanttAnnotationState().pending()
			&& !app.manager().getJobQueue().hasExecutingJobs()), "Ctrl+S did not acknowledge the annotation-only MPO save");
		assertEquals(Project.GanttAnnotation.TASK_NAME, archivedAnnotation(saved));
		close(app, reloaded.getProject());

		// Copy only the archive, not its same-path per-user workspace, and use the opposite default.
		Path copyDirectory = Files.createDirectory(saved.resolveSibling("portable-copy"));
		Path copy = Files.copy(saved, copyDirectory.resolve("copy.mpo"));
		byte[] portable = Files.readAllBytes(copy);
		var portableTime = Files.getLastModifiedTime(copy);
		onEdt(() -> { app.manager().getPreferences().setDefaultGanttBarText(RESOURCE); return null; });
		UiServices.setFileChooserProvider((save, selected, owner) -> copy.toString());
		selectTab(app, "FileRibbonTask.title");
		clickNamed(app, "officeBackstageNav-open");
		clickNamed(app, "officeBackstageCommand-RibbonOpenProject");
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			DocumentFrame frame = app.manager().findFrameForProjectFile(copy.toString());
			return frame != null && frame == app.manager().getCurrentFrame() && !app.manager().getJobQueue().hasExecutingJobs();
		}), "the portable-only copy did not open");
		DocumentFrame copied = onEdt(app.manager()::getCurrentFrame);
		awaitChoice(app, onEdt(copied::getGanttView), TASK);
		close(app, copied.getProject());
		assertArrayEquals(portable, Files.readAllBytes(copy), "opening and closing a portable copy must not rewrite it");
		assertEquals(portableTime, Files.getLastModifiedTime(copy));
	}

	private static boolean hasBoundCollaboration(Project project) {
		var session = project.getCollaborationSession();
		var binding = project.getOpenedFileIdentity();
		return session != null && binding != null && binding.equals(session.getBoundProjectFileIdentity());
	}

	private static void assertIndependentResourceGridlines(DocumentFrame frame, boolean expected) throws Exception {
		onEdt(() -> {
			assertEquals(!expected, frame.getGraphicManager().getPreferences().isShowRowLines(),
				"the Resource Sheet sentinel must remain different from the unchanged personal default");
			ResourceView resource = frame.getResourceView();
			assertEquals(expected, resource.getSpreadSheet().isGridVisible(),
				"Gantt annotations must not change the same document's Resource Sheet gridlines");
			var views = ((DocumentFrame.Workspace) frame.createWorkspace(SavableToWorkspace.VIEW)).getViews();
			var saved = (ResourceView.Workspace) views.get(MenuActionConstants.ACTION_RESOURCES);
			assertNotNull(saved, "the Resource Sheet must have its own workspace entry");
			assertEquals(Boolean.valueOf(expected), saved.getGridLinesVisible(),
				"Gantt annotations must not change the Resource Sheet workspace setting");
			return null;
		});
	}

	private static Project.GanttAnnotation archivedAnnotation(Path path) throws Exception {
		try (var zip = new java.util.zip.ZipFile(path.toFile())) {
			var settings = zip.getEntry("settings.xml");
			assertNotNull(settings);
			try (var in = zip.getInputStream(settings)) {
				String xml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
				for (var value : Project.GanttAnnotation.values())
					if (xml.contains("<ganttAnnotation value=\"" + value.name() + "\"/>")) return value;
			}
		}
		return null;
	}

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("gantt annotation", undo), undo);
		project.initialize(false, false);
		long monday = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		project.setName(name);
		ProjectFactory.getInstance().addProject(project, false, false);
		return project;
	}

	private static NormalTask addTasks(Project project) {
		var resource = project.getResourcePool().createScriptedResource();
		resource.setName("Planner");
		NormalTask task = project.createScriptedTask();
		task.setName("Annotation sample task");
		project.connectTask(task);
		task.setManuallyScheduled(false);
		long day = 8L * WorkCalendar.MILLIS_IN_HOUR;
		task.setDuration(2L * day);
		AssignmentService.getInstance().newAssignment(task, resource, 1.0, 0L, project).forceUnits(1.0);
		NormalTask horizon = project.createScriptedTask();
		horizon.setName("Timeline horizon");
		project.connectTask(horizon);
		horizon.setManuallyScheduled(false);
		horizon.setDuration(12L * day);
		project.recalculate();
		return task;
	}

	private static void choosePopupLabel(GuiProjectWindow app, Gantt chart, String messageKey) throws Exception {
		Point where = onEdt(() -> {
			Point origin = chart.getLocationOnScreen();
			Rectangle visible = chart.getVisibleRect();
			return new Point(origin.x + visible.x + visible.width / 3, origin.y + visible.y + visible.height / 3);
		});
		var robot = app.robot();
		robot.mouseMove(where.x, where.y);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> onEdt(() -> chartPopup(chart) != null), "the physical chart popup did not open");
		JPopupMenu root = onEdt(() -> chartPopup(chart));
		JMenu annotations = (JMenu) onEdt(() -> menuItem(root, Messages.getString("Gantt.Popup.annotationStylesMenu")));
		hover(app, annotations);
		JMenu labels = (JMenu) onEdt(() -> menuItem(annotations.getPopupMenu(), Messages.getString("Gantt.Popup.annotationTextMenu")));
		hover(app, labels);
		JRadioButtonMenuItem choice = (JRadioButtonMenuItem) onEdt(() ->
			menuItem(labels.getPopupMenu(), Messages.getString(messageKey)));
		WindowAcceptanceAssertions.clickComponent(robot, choice);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !root.isShowing()), "the chart popup did not close");
	}

	private static JPopupMenu chartPopup(Gantt chart) {
		for (var part : MenuSelectionManager.defaultManager().getSelectedPath()) {
			if (part instanceof JPopupMenu popup && popup.isShowing() && popup.getInvoker() == chart)
				return popup;
		}
		return null;
	}

	private static Component menuItem(JPopupMenu popup, String label) {
		for (Component child : popup.getComponents())
			if (child instanceof AbstractButton button && label.equals(button.getText())) return child;
		throw new AssertionError("No chart popup item named " + label);
	}

	private static void hover(GuiProjectWindow app, JMenu menu) throws Exception {
		Rectangle bounds = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds(menu);
		app.robot().mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		GuiAcceptanceSupport.await(() -> onEdt(() -> menu.getPopupMenu().isShowing()), "submenu did not open: " + menu.getText());
	}

	private static void confirmLabelDialog(GuiProjectWindow app, String command, String previous, String next) throws Exception {
		String title = menuText(command + ".text");
		clickRibbon(app, command);
		JDialog outer = null;
		if (command.equals("RibbonTextStyles")) {
			GuiAcceptanceSupport.await(() -> onEdt(() -> showingSheetTextStyles() != null),
				"the sheet Text Styles dialog did not open");
			outer = onEdt(() -> showingSheetTextStyles());
			JDialog sheetDialog = outer;
			AbstractButton barLabels = onEdt(() -> named(sheetDialog, "sheet-text-styles-bar-label"));
			assertNotNull(barLabels, "Text Styles must expose its Bar Labels button");
			WindowAcceptanceAssertions.clickComponent(app.robot(), barLabels);
		}
		GuiAcceptanceSupport.await(() -> onEdt(() -> showingLabelDialog(title) != null),
			"annotation dialog did not open with an explicit Hide choice: " + command);
		JDialog dialog = onEdt(() -> showingLabelDialog(title));
		JComboBox<?> combo = onEdt(() -> labelCombo(dialog));
		assertEquals(label(previous), onEdt(() -> String.valueOf(combo.getSelectedItem())), "dialog must start at the chart's choice");
		if (next != null) {
			WindowAcceptanceAssertions.clickComponent(app.robot(), combo);
			// The combo order is Resource, Task, Hide.
			int key = next.equals("Gantt.Popup.annotationHidden") ? KeyEvent.VK_END : KeyEvent.VK_DOWN;
			app.robot().keyPress(key);
			app.robot().keyRelease(key);
			app.robot().keyPress(KeyEvent.VK_ENTER);
			app.robot().keyRelease(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> onEdt(() -> label(next).equals(String.valueOf(combo.getSelectedItem()))),
				"keyboard did not choose " + next);
		}
		var ok = GuiAcceptanceSupport.findShowingButtonByText(dialog, UIManager.getString("OptionPane.okButtonText"));
		WindowAcceptanceAssertions.clickComponent(app.robot(), ok);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()), "dialog did not accept " + command);
		if (outer != null) {
			JDialog sheetTextStyles = outer;
			var cancel = onEdt(() -> named(sheetTextStyles, "sheet-text-styles-cancel"));
			WindowAcceptanceAssertions.clickComponent(app.robot(), cancel);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !sheetTextStyles.isShowing()), "sheet Text Styles did not close");
		}
	}

	private static SheetTextStylesDialog showingSheetTextStyles() {
		for (Window window : Window.getWindows())
			if (window instanceof SheetTextStylesDialog dialog && dialog.isShowing()) return dialog;
		return null;
	}

	private static JDialog showingLabelDialog(String title) {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && title.equals(dialog.getTitle())
				&& labelCombo(dialog) != null) return dialog;
		return null;
	}

	private static JComboBox<?> labelCombo(JDialog dialog) {
		for (Component component : UiComponentWalker.flatten(dialog)) {
			if (component instanceof JComboBox<?> combo) {
				for (int i = 0; i < combo.getItemCount(); i++)
					if (label("Gantt.Popup.annotationHidden").equals(String.valueOf(combo.getItemAt(i)))) return combo;
			}
		}
		return null;
	}

	private static Rectangle annotationArea(Gantt chart, NormalTask task) {
		Rectangle visible = chart.getVisibleRect();
		for (int row = 0; row < chart.getCache().getSize(); row++) {
			if (chart.getCache().getElementAt(row) instanceof GraphicNode node && node.getNode().getImpl() == task) {
				int right = (int) Math.ceil(chart.getCoord().toX(node.getEnd()));
				int width = Math.min(200, visible.x + visible.width - right - 6);
				Rectangle region = new Rectangle(right + 6, chart.getRowHeights().yOf(row), width, chart.getRowHeights().heightOf(row));
				return width >= 95 && visible.contains(region) ? region : null;
			}
		}
		return null;
	}

	private static BufferedImage paintRegion(Gantt chart, Rectangle region) {
		BufferedImage image = new BufferedImage(region.width, region.height, BufferedImage.TYPE_INT_RGB);
		var graphics = image.createGraphics();
		try {
			graphics.translate(-region.x, -region.y);
			graphics.setClip(chart.getVisibleRect());
			chart.paint(graphics);
		} finally {
			graphics.dispose();
		}
		return image;
	}

	private static int differentPixels(BufferedImage first, BufferedImage second) {
		int count = 0;
		for (int y = 0; y < first.getHeight(); y++)
			for (int x = 0; x < first.getWidth(); x++)
				if (first.getRGB(x, y) != second.getRGB(x, y)) count++;
		return count;
	}

	private static void awaitChoice(GuiProjectWindow app, GanttView view, String expected) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> expected.equals(view.getCurrentAnnotationFieldId())
			&& expected.equals(view.getGantt().getAnnotationFieldId())
			&& labelSelected(app, LABEL_ACTIONS.get(0), RESOURCE.equals(expected))
			&& labelSelected(app, LABEL_ACTIONS.get(1), TASK.equals(expected))),
			"chart, workspace and ribbon disagreed for label " + expected);
	}

	private static boolean labelSelected(GuiProjectWindow app, String id, boolean selected) {
		var manager = app.manager().getMenuManager();
		var buttons = manager.getToolButtonsFromId(id);
		return Boolean.valueOf(selected).equals(manager.getActionFromId(id).getValue(Action.SELECTED_KEY))
			&& (buttons == null || buttons.stream().filter(AbstractButton.class::isInstance)
				.map(AbstractButton.class::cast).allMatch(button -> button.isSelected() == selected));
	}

	private static void selectTab(GuiProjectWindow app, String key) throws Exception {
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(app.window(), menuText(key));
		WindowAcceptanceAssertions.clickComponent(app.robot(), tab);
		if (!key.equals("FileRibbonTask.title"))
			GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "ribbon tab did not activate: " + key);
	}

	private static void clickRibbon(GuiProjectWindow app, String id) throws Exception {
		WindowAcceptanceAssertions.clickComponent(app.robot(), RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), id));
	}

	private static void clickNamed(GuiProjectWindow app, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(app.window(), name) != null), "File command did not appear: " + name);
		WindowAcceptanceAssertions.clickComponent(app.robot(), onEdt(() -> named(app.window(), name)));
	}

	private static AbstractButton named(Component root, String name) {
		return UiComponentWalker.flatten(root).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> button.isShowing() && button.isEnabled() && name.equals(button.getName()))
			.findFirst().orElse(null);
	}

	private static void close(GuiProjectWindow app, Project project) throws Exception {
		onEdt(() -> { app.manager().closeProject(project); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> app.manager().getFrameForProject(project) == null
			&& !app.manager().getJobQueue().hasExecutingJobs()), "project did not close");
	}

	private static String menuText(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(key);
	}

	private static String label(String key) {
		return key.startsWith("Gantt.Popup.") ? Messages.getString(key) : menuText(key);
	}
}
