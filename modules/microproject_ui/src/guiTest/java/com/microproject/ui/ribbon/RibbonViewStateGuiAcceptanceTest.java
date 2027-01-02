/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.AbstractButton;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.view.gantt.Gantt;

import com.microproject.ui.testsupport.GuiAcceptanceSupport;

/**
 * Pressed state of the ribbon: an {@code EXCLUSIVE_VIEW} button stays pressed while its view is
 * active, a second click does not release it and switching views moves the state; a {@code MODE}
 * button (Format Painter) stays pressed until the mode ends. The view commands come from
 * {@code menuInternal.properties}.
 */
class RibbonViewStateGuiAcceptanceTest {
	private static final String FORMAT_PAINTER = "RibbonFormatPainter";

	/** #4166: first visits to other tabs must not move the active document down. */
	@Test
	void firstPhysicalTabSwitchKeepsTheDocumentAndRibbonAtTheSameCoordinates() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		var requestedFamily = System.getProperty("microproject.ribbon.testFontFamily");
		var preferences = new com.microproject.preference.GlobalPreferences();
		String previousFamily = preferences.getFontFamily();
		int previousSize = preferences.getFontSize();
		try {
			if (requestedFamily != null) javax.swing.SwingUtilities.invokeAndWait(() -> {
				// Register the supplied test face before the real application reads its persisted
				// typography setting. A direct UIManager override is discarded at startup.
				RibbonMeasuredPriorityCompactionTest.regressionFont(requestedFamily);
				com.microproject.ui.util.FlatLafSupport.initialize();
				preferences.setFontFamily(requestedFamily);
				preferences.setFontSize(13);
				com.microproject.ui.util.FlatLafSupport.applyUserFontPreference(requestedFamily, 13);
			});
			try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
				fixture.restoreGanttView();
				assertTrue(fixture.selectTab("TaskRibbonTask"));
				fixture.robot.waitForIdle();
				var document = fixture.onEdt(() -> fixture.manager.getCurrentFrame().getMainView());
				var task = fixture.tabButton("TaskRibbonTask");
				var ribbon = fixture.onEdt(() -> (ModernRibbonPanel) javax.swing.SwingUtilities.getAncestorOfClass(ModernRibbonPanel.class, task));
				assertNotNull(ribbon);
				int height = fixture.onEdt(ribbon::getHeight);
				int top = fixture.onEdt(() -> document.getLocationOnScreen().y - fixture.window.getLocationOnScreen().y);
				assertTrue(height > 0 && top > 0);
				recordRibbonGeometry(fixture, ribbon, task, "TaskRibbonTask-initial", requestedFamily, height, top);
				for (String id : List.of("ResourceRibbonTask", "ReportRibbonTask", "ViewRibbonTask", "TaskRibbonTask")) {
					assertTrue(fixture.selectTab(id), "visible tab " + id);
					fixture.robot.waitForIdle();
					assertEquals(height, fixture.onEdt(ribbon::getHeight), id + " changed ribbon height");
					assertEquals(top, fixture.onEdt(() -> document.getLocationOnScreen().y - fixture.window.getLocationOnScreen().y),
						id + " moved the active Gantt document");
					recordRibbonGeometry(fixture, ribbon, fixture.tabButton(id), id, requestedFamily, height, top);
				}
			}
		} finally {
			if (requestedFamily != null) javax.swing.SwingUtilities.invokeAndWait(() -> {
				preferences.setFontFamily(previousFamily);
				preferences.setFontSize(previousSize);
				com.microproject.ui.util.FlatLafSupport.applyUserFontPreference(previousFamily, previousSize);
			});
		}
	}

	private static void recordRibbonGeometry(RibbonCommandGuiFixture fixture, ModernRibbonPanel ribbon,
			AbstractButton tab, String stage, String requestedFamily, int height, int top) throws Exception {
		assertNotNull(tab);
		var font = fixture.onEdt(tab::getFont);
		if (requestedFamily != null) {
			assertEquals(requestedFamily, font.getFamily(), stage + " real tab font");
			assertEquals(13f, font.getSize2D(), stage + " real tab font size");
			var visibleCommand = fixture.onEdt(() -> com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(ribbon).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> button.isShowing() && button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY) == null
					&& button.getActionCommand() != null && button.getActionCommand().startsWith("Ribbon")
					&& button.getText() != null && !button.getText().isBlank())
				.findFirst().orElseThrow(() -> new AssertionError(stage + " no showing text-bearing command")));
			var commandFont = fixture.onEdt(visibleCommand::getFont);
			assertEquals(requestedFamily, commandFont.getFamily(), stage + " real command-font family");
			assertEquals(13f, commandFont.getSize2D(), stage + " real command-font size");
		}
		System.out.println("ribbon4166 physical " + stage + " font=" + font.getFamily() +
			" pt=" + font.getSize2D() + " height=" + height + " documentY=" + top);
		String directory = System.getProperty("microproject.ribbon.testScreenshotDir");
		if (directory != null) {
			var bounds = fixture.onEdt(() -> new java.awt.Rectangle(ribbon.getLocationOnScreen(), ribbon.getSize())
				.intersection(ribbon.getGraphicsConfiguration().getBounds()));
			assertTrue(bounds.width > 0 && bounds.height > 0, "ribbon must be visible to capture");
			javax.imageio.ImageIO.write(fixture.robot.createScreenCapture(bounds), "png",
				new java.io.File(directory, "robot-" + stage + ".png"));
		}
	}

	@Test
	void aViewButtonStaysPressedOnReclickAndTheStateMovesWithTheView() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		List<String> views = RibbonCommandGuiFixture.commandsWithActivation("EXCLUSIVE_VIEW");
		assertFalse(views.isEmpty(), "menuInternal.properties declares no EXCLUSIVE_VIEW command");
		List<String> failures = new ArrayList<>();
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			String previous = null;
			for (String view : views) {
				try {
					AbstractButton button = fixture.showCommand(view);
					if (button == null || !fixture.isEnabled(button)) continue;
					fixture.click(button);
					GuiAcceptanceSupport.await(() -> pressed(fixture, button), view + " is not pressed after its click");
					AbstractButton reopened = fixture.showCommand(view);
					assertTrue(reopened != null && fixture.isSelected(reopened), view + " is not pressed after reopening its group");
					fixture.click(reopened);
					fixture.robot.waitForIdle();
					if (!fixture.isSelected(reopened)) failures.add(view + ": a second click released the button");
					if (previous != null) {
						AbstractButton old = fixture.showCommand(previous);
						if (old != null && fixture.isSelected(old)) {
							failures.add(previous + " stays pressed after switching to " + view);
						}
					}
					previous = view;
				} catch (AssertionError | Exception failure) {
					failures.add(view + ": " + failure.getMessage());
				}
			}
		}
		assertTrue(failures.isEmpty(), "EXCLUSIVE_VIEW buttons that did not behave:\n" + String.join("\n", failures));
	}

	@Test
	void formatPainterStaysPressedUntilTheModeEnds() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			fixture.clickRow(0);
			AbstractButton painter = fixture.showCommand(FORMAT_PAINTER);
			GuiAcceptanceSupport.await(() -> enabled(fixture, painter), "Format Painter is disabled with one task selected");

			fixture.click(painter);
			GuiAcceptanceSupport.await(() -> pressed(fixture, painter), "Format Painter is not pressed after its click");
			fixture.robot.waitForIdle();
			assertTrue(fixture.isSelected(painter), "Format Painter was released before the mode ended");

			fixture.clickRow(1);
			GuiAcceptanceSupport.await(() -> !pressed(fixture, painter), "Format Painter stays pressed after the paste");

			fixture.clickRow(0);
			fixture.click(painter);
			GuiAcceptanceSupport.await(() -> pressed(fixture, painter), "Format Painter did not re-arm");
			fixture.pressKey(KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !pressed(fixture, painter), "Escape did not end the Format Painter mode");
		}
	}

	@Test
	void taskSheetDoesNotOfferScrollingAnInvisibleGanttChart() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			fixture.restoreGanttView();
			assertChartScrolling(fixture, true);
			AbstractButton sheet = fixture.showCommand("RibbonTaskSheet");
			fixture.click(sheet);
			GuiAcceptanceSupport.await(() -> pressed(fixture, sheet), "Task Sheet did not activate");
			assertChartScrolling(fixture, false);
			fixture.restoreGanttView();
			assertChartScrolling(fixture, true);
		}
	}

	/**
	 * Critical Tasks and Slack are check boxes of the Bar Styles group: the check mirrors the Gantt
	 * flag the chart is drawn from, a re-click clears only that item, and neither the schedule nor the
	 * Undo history changes.
	 */
	@Test
	void criticalTasksAndSlackCheckBoxesFollowTheGanttDrawing() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(4)) {
			fixture.restoreGanttView();
			Project project = fixture.onEdt(() -> fixture.manager.getCurrentFrame().getProject());
			Task[] tasks = fixture.onEdt(() -> {
				Task[] all = project.getTasks().toArray(new Task[0]);
				// One critical chain (1 -> 2) and an independent, shorter path (3) with slack.
				DependencyService.getInstance().newDependency(all[0], all[1], DependencyType.FS, 0L, project);
				project.getUndoController().discardAllEdits();
				return all;
			});
			String scheduleBefore = fixture.onEdt(() -> schedule(tasks));
			List<String> namesBefore = fixture.onEdt(() -> java.util.Arrays.stream(tasks).map(Task::getName).toList());
			var undoBefore = fixture.onEdt(() -> project.getUndoController().getUndoNames(10));
			Gantt gantt = fixture.onEdt(() -> fixture.manager.getCurrentFrame().getGanttView().getGantt());

			AbstractButton critical = fixture.showCommand("RibbonCriticalTasks");
			AbstractButton slack = fixture.showCommand("RibbonSlack");
			assertNotNull(critical, "Critical Tasks must be shown on the Format tab");
			assertNotNull(slack, "Slack must be shown on the Format tab");
			assertTrue(fixture.onEdt(() -> critical.getIcon().getClass().getName())
				.contains("CheckBox"), "Critical Tasks is not drawn as a check box");
			assertTrue(fixture.onEdt(() -> slack.getIcon().getClass().getName()).contains("CheckBox"),
				"Slack is not drawn as a check box");
			assertChecks(fixture, gantt, critical, slack, true, false, "initial state");

			// A physical click on the label text (not the box icon) fires the Action exactly once and
			// posts no Undo edit.
			AtomicInteger criticalCommands = new AtomicInteger();
			AtomicInteger slackCommands = new AtomicInteger();
			fixture.onEdt(() -> {
				critical.addActionListener(e -> criticalCommands.incrementAndGet());
				slack.addActionListener(e -> slackCommands.incrementAndGet());
				return null;
			});
			clickLabel(fixture, slack);
			assertChecks(fixture, gantt, critical, slack, true, true, "Slack on");
			assertEquals(0, criticalCommands.get(), "a Slack label click must not fire Critical Tasks");
			assertEquals(1, slackCommands.get(), "one label click must fire the Slack action exactly once");
			clickLabel(fixture, critical);
			assertChecks(fixture, gantt, critical, slack, false, true, "Critical Tasks off");
			assertEquals(1, criticalCommands.get(), "one label click must fire the Critical Tasks action exactly once");
			fixture.click(critical);
			assertChecks(fixture, gantt, critical, slack, true, true, "both on");
			fixture.click(slack);
			assertChecks(fixture, gantt, critical, slack, true, false, "re-click clears only Slack");
			fixture.click(critical);
			assertChecks(fixture, gantt, critical, slack, false, false, "re-click clears only Critical Tasks");
			criticalCommands.set(0);
			slackCommands.set(0);

			// With the input focus back in the sheet, use actual Alt sequences, without a pointer click
			// between the final letter and the observed chart state.
			fixture.clickRow(1);
			formatKeyTip(fixture, KeyEvent.VK_C);
			assertChecks(fixture, gantt, critical, slack, true, false, "keyboard enables critical tasks only");
			formatKeyTip(fixture, KeyEvent.VK_S);
			assertChecks(fixture, gantt, critical, slack, true, true, "keyboard enables slack only");
			formatKeyTip(fixture, KeyEvent.VK_C);
			assertChecks(fixture, gantt, critical, slack, false, true, "keyboard clears critical tasks only");
			formatKeyTip(fixture, KeyEvent.VK_S);
			assertChecks(fixture, gantt, critical, slack, false, false, "keyboard clears slack only");
			assertEquals(2, criticalCommands.get(), "two keyboard activations must fire exactly two actions");
			assertEquals(2, slackCommands.get(), "two keyboard activations must fire exactly two actions");

			// Assistive technology can also invoke the same action without requiring focus.
			fixture.onEdt(() -> slack.getAccessibleContext().getAccessibleAction().doAccessibleAction(0));
			assertChecks(fixture, gantt, critical, slack, false, true, "accessible action on Slack");
			fixture.onEdt(() -> slack.getAccessibleContext().getAccessibleAction().doAccessibleAction(0));
			assertChecks(fixture, gantt, critical, slack, false, false, "second accessible action on Slack");

			// Fit: both check boxes are fully inside the visible window at the current locale and scale.
			// In a narrow window the group is collapsed and its popup has closed by now, so show each one again.
			for (String id : new String[] { "RibbonCriticalTasks", "RibbonSlack" }) {
				AbstractButton box = fixture.showCommand(id);
				String bounds = fixture.onEdt(() -> {
					java.awt.Rectangle onScreen = new java.awt.Rectangle(box.getLocationOnScreen(), box.getSize());
					boolean inside = fixture.window.getBounds().contains(onScreen);
					System.out.println("GUI-EVIDENCE " + box.getName() + " text=" + box.getText() + " bounds=" + onScreen
						+ " preferred=" + box.getPreferredSize() + " locale=" + java.util.Locale.getDefault() + " inside=" + inside);
					return inside + " " + onScreen;
				});
				assertTrue(bounds.startsWith("true"), box.getName() + " does not fit in the window: " + bounds);
				assertTrue(fixture.onEdt(() -> box.getWidth() >= box.getPreferredSize().width),
					box.getName() + " is narrower than its preferred size");
			}
			// A view switch and back keeps the check and the drawing together.
			fixture.click(critical);
			fixture.click(slack);
			AbstractButton sheet = fixture.showCommand("RibbonTaskSheet");
			fixture.click(sheet);
			GuiAcceptanceSupport.await(() -> pressed(fixture, sheet), "Task Sheet did not activate");
			fixture.restoreGanttView();
			AbstractButton criticalAgain = fixture.showCommand("RibbonCriticalTasks");
			AbstractButton slackAgain = fixture.showCommand("RibbonSlack");
			assertChecks(fixture, gantt, criticalAgain, slackAgain, true, true, "after switching views");

			assertEquals(scheduleBefore, fixture.onEdt(() -> schedule(tasks)), "task dates changed");
			assertEquals(namesBefore, fixture.onEdt(() -> java.util.Arrays.stream(tasks).map(Task::getName).toList()),
				"KeyTip characters must not overwrite task names");
			assertEquals(undoBefore, fixture.onEdt(() -> project.getUndoController().getUndoNames(10)),
				"Undo history changed");
		}
	}

	/** Issue #453: CCPM Buffers needs an applied plan, shows it in the chart and changes nothing else. */
	@Test
	void ccpmBuffersFollowTheRibbonAndLeaveTheScheduleAlone() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(4)) {
			fixture.restoreGanttView();
			Project project = fixture.onEdt(() -> fixture.manager.getCurrentFrame().getProject());
			Gantt gantt = fixture.onEdt(() -> fixture.manager.getCurrentFrame().getGanttView().getGantt());
			AbstractButton buffers = fixture.showCommand("RibbonToggleCcpmBuffers");
			assertNotNull(buffers, "CCPM Buffers must be shown on the Format tab");
			GuiAcceptanceSupport.await(() -> !enabled(fixture, buffers), "CCPM Buffers is enabled without a plan");

			Task[] tasks = fixture.onEdt(() -> {
				Task[] all = project.getTasks().toArray(new Task[0]);
				DependencyService.getInstance().newDependency(all[0], all[1], DependencyType.FS, 0L, project);
				var service = new com.microproject.schedule.ccpm.CriticalChainService();
				service.settings(project).setEnabled(true);
				service.apply(project, null);
				project.getUndoController().discardAllEdits();
				return all;
			});
			fixture.clickRow(0);
			String before = fixture.onEdt(() -> schedule(tasks));
			AbstractButton shown = fixture.showCommand("RibbonToggleCcpmBuffers");
			GuiAcceptanceSupport.await(() -> enabled(fixture, shown) && !pressed(fixture, shown),
				"CCPM Buffers must be offered, and off, once a plan is applied");
			java.awt.image.BufferedImage plain = chart(fixture, gantt);
			fixture.click(shown);
			GuiAcceptanceSupport.await(() -> pressed(fixture, shown) && !samePicture(plain, chart(fixture, gantt)),
				"the click did not show the buffers");
			fixture.clickRow(1);
			fixture.robot.waitForIdle();
			assertTrue(pressed(fixture, fixture.showCommand("RibbonToggleCcpmBuffers")), "another selection released the button");
			fixture.clickRow(0);
			formatKeyTip(fixture, KeyEvent.VK_B, KeyEvent.VK_F);
			GuiAcceptanceSupport.await(() -> samePicture(plain, chart(fixture, gantt)), "Alt, G, B, F did not hide the buffers");
			assertEquals(before, fixture.onEdt(() -> schedule(tasks)), "task dates changed");
			assertTrue(fixture.onEdt(() -> project.getUndoController().getUndoNames(10)).isEmpty(), "a display switch is no edit");
		}
	}

	private static java.awt.image.BufferedImage chart(RibbonCommandGuiFixture fixture, Gantt gantt) {
		try {
			return fixture.onEdt(() -> {
				var visible = gantt.getVisibleRect();
				var image = new java.awt.image.BufferedImage(visible.width, visible.height, java.awt.image.BufferedImage.TYPE_INT_RGB);
				var graphics = image.createGraphics();
				graphics.translate(-visible.x, -visible.y);
				graphics.setClip(visible);
				gantt.paint(graphics);
				graphics.dispose();
				return image;
			});
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}

	private static boolean samePicture(java.awt.image.BufferedImage first, java.awt.image.BufferedImage second) {
		int width = first.getWidth(), height = first.getHeight();
		return width == second.getWidth() && height == second.getHeight() && java.util.Arrays.equals(
			first.getRGB(0, 0, width, height, null, 0, width), second.getRGB(0, 0, width, height, null, 0, width));
	}

	private static String schedule(Task[] tasks) {
		StringBuilder text = new StringBuilder();
		for (Task task : tasks) text.append(task.getStart()).append('-').append(task.getEnd()).append(';');
		return text.toString();
	}

	private static void assertChecks(RibbonCommandGuiFixture fixture, Gantt gantt, AbstractButton critical,
			AbstractButton slack, boolean criticalOn, boolean slackOn, String step) throws Exception {
		GuiAcceptanceSupport.await(() -> pressed(fixture, critical) == criticalOn && pressed(fixture, slack) == slackOn
			&& drawn(fixture, gantt, true) == criticalOn && drawn(fixture, gantt, false) == slackOn,
			step + ": checks critical=" + pressed(fixture, critical) + " slack=" + pressed(fixture, slack)
				+ " drawing critical=" + drawn(fixture, gantt, true) + " slack=" + drawn(fixture, gantt, false)
				+ ", expected " + criticalOn + "/" + slackOn);
	}

	/** Click the centre of the label text, away from the box icon, with a physical pointer. */
	private static void clickLabel(RibbonCommandGuiFixture fixture, AbstractButton button) throws Exception {
		java.awt.Point target = fixture.onEdt(() -> {
			java.awt.Rectangle view = new java.awt.Rectangle();
			java.awt.Rectangle icon = new java.awt.Rectangle();
			java.awt.Rectangle text = new java.awt.Rectangle();
			java.awt.Insets in = button.getInsets();
			view.setBounds(in.left, in.top, button.getWidth() - in.left - in.right, button.getHeight() - in.top - in.bottom);
			javax.swing.SwingUtilities.layoutCompoundLabel(button, button.getFontMetrics(button.getFont()),
				button.getText(), button.getIcon(), button.getVerticalAlignment(), button.getHorizontalAlignment(),
				button.getVerticalTextPosition(), button.getHorizontalTextPosition(), view, icon, text,
				button.getIconTextGap());
			java.awt.Point origin = button.getLocationOnScreen();
			return new java.awt.Point(origin.x + text.x + text.width / 2, origin.y + text.y + text.height / 2);
		});
		fixture.robot.mouseMove(target.x, target.y);
		fixture.robot.waitForIdle();
		fixture.robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		fixture.robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		fixture.robot.waitForIdle();
	}

	private static void formatKeyTip(RibbonCommandGuiFixture fixture, int... control) {
		for (int key : java.util.stream.IntStream.concat(java.util.stream.IntStream.of(KeyEvent.VK_ALT, KeyEvent.VK_G),
				java.util.stream.IntStream.of(control)).toArray()) {
			fixture.robot.keyPress(key);
			fixture.robot.keyRelease(key);
			fixture.robot.waitForIdle();
		}
	}

	private static boolean drawn(RibbonCommandGuiFixture fixture, Gantt gantt, boolean critical) {
		try {
			return fixture.onEdt(() -> critical ? gantt.isCriticalTasksVisible() : gantt.isSlackVisible());
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}
	private static void assertChartScrolling(RibbonCommandGuiFixture fixture, boolean visible) throws Exception {
		fixture.clickRow(1);
		AbstractButton task = fixture.showCommand("RibbonScrollToTask");
		AbstractButton today = fixture.showCommand("RibbonScrollToToday");
		GuiAcceptanceSupport.await(() -> enabled(fixture, task) == visible && enabled(fixture, today) == visible,
			"Scroll to Task and Scroll to Today should follow the visible Gantt chart: " + visible);
	}

	private static boolean pressed(RibbonCommandGuiFixture fixture, AbstractButton button) {
		try {
			return fixture.isSelected(button);
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}

	private static boolean enabled(RibbonCommandGuiFixture fixture, AbstractButton button) {
		try {
			return fixture.isEnabled(button);
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}
}
