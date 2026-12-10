/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.model.task.Project;
import com.microproject.util.DateTime;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.gantt.Gantt;

/** Physical dialog journey for the Progress Lines ribbon command. */
class ProgressLinesGuiAcceptanceTest {
	@Test
	@GuiJourney(GuiJourney.InputMechanism.DIALOG)
	void progressLinesDialogAppliesCurrentAndRecurringSettings() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			SwingUtilities.invokeAndWait(() -> {
				var project = fixture.manager.getCurrentFrame().getProject();
				long start = DateTime.midnightToday();
				project.setStartDate(start);
				project.setStatusDate(start + 4L * 86_400_000L);
				project.setCurrentDate(start + 5L * 86_400_000L);
				int index = 0;
				for (var task : project.getTasks()) {
					task.setStart(start + index * 2L * 86_400_000L);
					task.setEnd(start + (index * 2L + 3L) * 86_400_000L);
					task.setPercentComplete(0.5d);
					index++;
				}
			});
			BufferedImage beforeRender = captureGantt(fixture);
			AbstractButton command = fixture.showCommand("RibbonToggleProgressLine");
			assertNotNull(command, "Progress Lines must be available on the contextual Gantt Format tab");
			Set<Window> before = fixture.showingWindows();
			fixture.click(command);
			GuiAcceptanceSupport.await(() -> {
				try { return fixture.newWindow(before) != null; }
				catch (Exception failure) { throw new AssertionError(failure); }
			}, "the physical Progress Lines command did not open its settings dialog");
			Window opened = fixture.newWindow(before);
			assertTrue(opened instanceof Dialog, "Progress Lines must open a dialog");
			Dialog dialog = (Dialog) opened;
			List<JCheckBox> checkboxes = UiComponentWalker.flatten(dialog).stream()
				.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast).toList();
			List<JRadioButton> referenceDates = UiComponentWalker.flatten(dialog).stream()
				.filter(JRadioButton.class::isInstance).map(JRadioButton.class::cast).toList();
			JButton okButton = UiComponentWalker.flatten(dialog).stream()
				.filter(JButton.class::isInstance).map(JButton.class::cast)
				.filter(button -> "progress-lines-ok".equals(button.getName())).findFirst().orElse(null);
			assertEquals(2, checkboxes.size(), "dialog exposes current/reference and recurring-line choices");
			assertEquals(2, referenceDates.size(), "dialog exposes status/current date reference choices");
			assertNotNull(okButton, "dialog exposes an explicit OK button");
			fixture.click(checkboxes.get(0));
			fixture.click(referenceDates.get(1));
			fixture.click(checkboxes.get(1));
			fixture.click(okButton);
			GuiAcceptanceSupport.await(() -> {
				try { return !fixture.isShowing(dialog); }
				catch (Exception failure) { throw new AssertionError(failure); }
			}, "the Progress Lines dialog did not accept the settings");

			var expected = new ProgressLineSettings(true, ProgressLineSettings.ReferenceDate.CURRENT_DATE,
				true, 1, ProgressLineSettings.IntervalUnit.WEEK);
			var project = fixture.manager.getCurrentFrame().getProject();
			assertEquals(expected, project.getProgressLineSettings(), "physical choices update the project display model");
			assertFalse(command.isSelected(), "the dialog-opening ribbon button must not retain toggle selection");
			assertTrue(fixture.manager.getCurrentFrame().getGanttView().getGantt().isProgressLineEnabled(),
				"the Gantt must enable the configured reference/recurring lines");
			BufferedImage afterRender = captureGantt(fixture);
			assertTrue(changedPixelCount(beforeRender, afterRender) > 0,
				"the configured progress lines must change the rendered Gantt image");
			SwingUtilities.invokeAndWait(() -> {
				project.getUndoController().undo();
				assertNullProgressSettings(project.getProgressLineSettings());
				project.getUndoController().redo();
				assertEquals(expected, project.getProgressLineSettings());
			});
			verifyPopupPauseAndResume(fixture, project, expected);
			java.nio.file.Path savedMpo = fixture.reserveSavePath("progress-lines.mpo");
			fixture.routeSaveChooserTo(savedMpo);
			AbstractButton save = fixture.showCommand("RibbonSaveProject");
			assertNotNull(save, "save command must be available for an in-memory project");
			fixture.click(save);
			GuiAcceptanceSupport.await(() -> java.nio.file.Files.exists(savedMpo) && !project.needsSaving(),
				"the Ribbon Save command did not persist the MPO settings");

			DocumentFrame originalFrame = fixture.manager.getCurrentFrame();
			fixture.manager.closeDocumentWindow(originalFrame);
			GuiAcceptanceSupport.await(() -> !fixture.manager.getFrameManager().getDocumentFrames().contains(originalFrame),
				"the saved document frame did not close before reopening");
			// Frame and Gantt construction build Swing components and the view cache, so they must run on the EDT.
			Project[] reopenedHolder = new Project[1];
			DocumentFrame[] reopenedFrameHolder = new DocumentFrame[1];
			SwingUtilities.invokeAndWait(() -> {
				try {
					reopenedHolder[0] = fixture.loadProject(savedMpo);
				} catch (Exception failure) {
					throw new AssertionError(failure);
				}
				reopenedFrameHolder[0] = fixture.manager.addProjectFrame(reopenedHolder[0]);
			});
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(fixture.robot, "reopened Progress Lines document frame");
			Project reopened = reopenedHolder[0];
			boolean[] reopenedProgressLineEnabled = new boolean[1];
			SwingUtilities.invokeAndWait(() ->
				reopenedProgressLineEnabled[0] = reopenedFrameHolder[0].getGanttView().getGantt().isProgressLineEnabled());
			assertEquals(expected, reopened.getProgressLineSettings(), "normal MPO save/reload retains progress-line settings");
			assertTrue(reopenedProgressLineEnabled[0],
				"a new DocumentFrame must derive visible progress lines from the persisted settings");
			assertTrue(changedPixelCount(beforeRender, captureGantt(fixture)) > 0,
				"reopened Gantt must render the persisted progress lines");
			assertFalse(fixture.isShowing(dialog));
		}
	}

	private static void verifyPopupPauseAndResume(RibbonCommandGuiFixture fixture, Project project,
		ProgressLineSettings enabled) throws Exception {
		Gantt chart = fixture.onEdt(() -> fixture.manager.getCurrentFrame().getGanttView().getGantt());
		JRadioButtonMenuItem pause = openProgressPopup(fixture, chart, true);
		ChartPaint before = captureVisibleChart(fixture, chart);
		chooseProgressPopupItem(fixture, chart, pause);
		assertFalse(fixture.onEdt(pause::isSelected), "the applied pause must leave the popup item unchecked");
		var hidden = new ProgressLineSettings(false, enabled.referenceDate(), false, enabled.recurringInterval(),
			enabled.recurringIntervalUnit(), ProgressLineSettings.ResumeMode.BOTH);
		assertEquals(hidden, fixture.onEdt(project::getProgressLineSettings),
			"the physical popup must pause both lines without losing their configuration");
		assertFalse(fixture.onEdt(chart::isProgressLineEnabled), "the chart must honor the paused settings");

		JRadioButtonMenuItem resume = openProgressPopup(fixture, chart, false);
		ChartPaint paused = captureVisibleChart(fixture, chart);
		chooseProgressPopupItem(fixture, chart, resume);
		assertTrue(fixture.onEdt(resume::isSelected), "the applied resume must leave the popup item checked");
		assertEquals(enabled, fixture.onEdt(project::getProgressLineSettings),
			"the physical popup must restore both lines with the original reference and recurrence");
		assertTrue(fixture.onEdt(chart::isProgressLineEnabled), "the chart must honor the restored settings");

		ChartPaint resumed = captureVisibleChart(fixture, chart);
		assertEquals(before.bounds(), paused.bounds(), "the same viewport must be painted when paused");
		assertEquals(before.bounds(), resumed.bounds(), "the same viewport must be painted when resumed");
		assertTrue(changedPixelCount(before.image(), paused.image()) > 12,
			"pausing must remove a visible region of progress-line paint");
		assertEquals(0L, changedPixelCount(before.image(), resumed.image()),
			"resuming must restore the same progress-line rendering on the same viewport");
	}

	private static JRadioButtonMenuItem openProgressPopup(RibbonCommandGuiFixture fixture, Gantt chart,
		boolean selected) throws Exception {
		Point local = fixture.onEdt(() -> {
			Rectangle visible = chart.getVisibleRect();
			assertTrue(chart.isShowing() && visible.width >= 48 && visible.height >= 48,
				"the active Gantt must have a safe interior for the popup gesture: " + visible);
			// Prefer blank chart space below the three fixture tasks, away from the viewport edges.
			return new Point(visible.x + visible.width / 4, visible.y + 3 * visible.height / 4);
		});
		Point screen = fixture.onEdt(() -> {
			Point location = new Point(local);
			SwingUtilities.convertPointToScreen(location, chart);
			return location;
		});
		fixture.robot.mouseMove(screen.x, screen.y);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(fixture.robot, "Gantt popup pointer placement");
		if (!fixture.onEdt(() -> pointerNear(chart, local))) {
			Point scaled = WindowAcceptanceAssertions.robotPointFor(new Rectangle(screen.x, screen.y, 0, 0));
			fixture.robot.mouseMove(scaled.x, scaled.y);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(fixture.robot, "DPI-adjusted Gantt popup pointer placement");
		}
		assertTrue(fixture.onEdt(() -> pointerNear(chart, local)), "the Robot must be above the intended Gantt interior");
		try {
			fixture.robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		} finally {
			fixture.robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		}
		GuiAcceptanceSupport.await(() -> onEdtCondition(fixture, () -> showingPopupFor(chart) != null),
			"the physical right-click must show a popup belonging to this Gantt");
		return fixture.onEdt(() -> {
			JPopupMenu popup = showingPopupFor(chart);
			assertNotNull(popup, "the chart's own Gantt popup must still be showing");
			String label = Messages.getString("Gantt.Popup.showProgressLine");
			for (Component entry : popup.getComponents()) {
				if (entry instanceof JRadioButtonMenuItem item && label.equals(item.getText())) {
					assertTrue(item.isShowing() && item.isEnabled(), "the progress-lines item must be actionable");
					assertEquals(selected, item.isSelected(), "the popup selection must follow the project setting");
					return item;
				}
			}
			throw new AssertionError("the Gantt popup did not expose its progress-lines item");
		});
	}

	private static boolean onEdtCondition(RibbonCommandGuiFixture fixture, BooleanSupplier condition) {
		try { return fixture.onEdt(condition::getAsBoolean); }
		catch (Exception failure) { throw new AssertionError(failure); }
	}

	private static boolean pointerNear(Gantt chart, Point target) {
		Point pointer = chart.getMousePosition();
		return pointer != null && pointer.distanceSq(target) <= 9;
	}

	private static JPopupMenu showingPopupFor(Gantt chart) {
		for (var element : MenuSelectionManager.defaultManager().getSelectedPath()) {
			if (element.getComponent() instanceof JPopupMenu popup && popup.getInvoker() == chart && popup.isShowing())
				return popup;
		}
		return null;
	}

	private static void chooseProgressPopupItem(RibbonCommandGuiFixture fixture, Gantt chart,
		JRadioButtonMenuItem item) throws Exception {
		WindowAcceptanceAssertions.clickComponent(fixture.robot, item);
		GuiAcceptanceSupport.await(() -> onEdtCondition(fixture, () -> showingPopupFor(chart) == null),
			"the physical progress-lines choice must dismiss the chart popup");
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(fixture.robot, "Gantt progress-lines popup choice");
	}

	private static ChartPaint captureVisibleChart(RibbonCommandGuiFixture fixture, Gantt chart) throws Exception {
		return fixture.onEdt(() -> {
			Rectangle bounds = chart.getVisibleRect();
			assertTrue(chart.isShowing() && !bounds.isEmpty(), "the progress-lines comparison needs a visible chart");
			BufferedImage image = new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D graphics = image.createGraphics();
			try {
				graphics.translate(-bounds.x, -bounds.y);
				chart.printAll(graphics);
			} finally {
				graphics.dispose();
			}
			return new ChartPaint(bounds, image);
		});
	}

	private record ChartPaint(Rectangle bounds, BufferedImage image) { }

	private static BufferedImage captureGantt(RibbonCommandGuiFixture fixture) throws Exception {
		BufferedImage[] result = new BufferedImage[1];
		SwingUtilities.invokeAndWait(() -> {
			Component gantt = fixture.manager.getCurrentFrame().getGanttView().getGantt();
			result[0] = new BufferedImage(gantt.getWidth(), gantt.getHeight(), BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D graphics = result[0].createGraphics();
			try { gantt.printAll(graphics); }
			finally { graphics.dispose(); }
		});
		return result[0];
	}

	private static long changedPixelCount(BufferedImage before, BufferedImage after) {
		long changed = 0L;
		for (int y = 0; y < Math.min(before.getHeight(), after.getHeight()); y++)
			for (int x = 0; x < Math.min(before.getWidth(), after.getWidth()); x++)
				if (before.getRGB(x, y) != after.getRGB(x, y)) changed++;
		return changed;
	}

	private static void assertNullProgressSettings(ProgressLineSettings settings) {
		assertTrue(settings == null, "Undo restores the document's legacy unset state");
	}
}
