/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.AbstractButton;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.RibbonGuiSupport;

/**
 * The Task tab keeps Insert, Link, Task Information and Go to Task direct while the window narrows:
 * no auxiliary command may stay on the ribbon while a primary command has been moved into a group menu.
 * Each width records the label, the real button area and whether the command is direct or in a menu;
 * every command stays reachable. Run with {@code -PguiTestLocale=ja|en -PguiTestUiScale=1|1.25|1.5}.
 */
class RibbonTaskCommandPriorityGuiAcceptanceTest {
	private static final String TASK_TAB = "TaskRibbonTask";
	private static final List<String> PRIMARY = List.of("RibbonInsert", "RibbonLink", "RibbonTaskInformation", "RibbonScrollToTask");
	private static final List<String> AUXILIARY = List.of("RibbonFontName", "RibbonPercentComplete25", "RibbonHideSelectedTasks",
		"RibbonTaskModeManual");
	private static final int[] WIDTHS = { 1440, 1280, 1024, 800 };

	@Test
	void auxiliaryCommandsLeaveTheRibbonBeforeThePrimaryTaskCommandsAtEveryWidth() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		List<String> record = new ArrayList<>();
		List<String> failures = new ArrayList<>();
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			for (int width : widthsOnThisScreen(fixture)) {
				resize(fixture, width);
				assertTrue(fixture.selectTab(TASK_TAB), "the Task tab must be shown at width " + width);
				fixture.robot.waitForIdle();
				List<String> directPrimary = new ArrayList<>();
				List<String> directAuxiliary = new ArrayList<>();
				for (String id : concat(PRIMARY, AUXILIARY)) {
					String state = describe(fixture, id);
					record.add(width + "px " + Locale.getDefault() + " " + id + " " + state);
					boolean direct = state.startsWith("direct");
					if (direct) (PRIMARY.contains(id) ? directPrimary : directAuxiliary).add(id);
				}
				if (!directAuxiliary.isEmpty() && directPrimary.size() < PRIMARY.size()) {
					failures.add(width + "px: auxiliary " + directAuxiliary + " stay direct while only " + directPrimary
						+ " of the primary commands are direct");
				}
				for (String id : concat(PRIMARY, AUXILIARY)) {
					try {
						AbstractButton reached = fixture.command(id);
						assertNotNull(reached, id);
						closePopups(fixture);
					} catch (AssertionError | Exception failure) {
						failures.add(width + "px: " + id + " is not reachable: " + failure.getMessage());
					}
				}
			}
			resize(fixture, widthsOnThisScreen(fixture)[0]);
			assertTrue(fixture.selectTab(TASK_TAB));
			for (String id : PRIMARY) {
				assertTrue(describe(fixture, id).startsWith("direct"), id + " must return to a direct button when the window widens again");
			}
		} finally {
			Path out = Path.of("build", "reports", "ribbon-task-priority-" + Locale.getDefault().getLanguage() + ".txt");
			Files.createDirectories(out.getParent());
			Files.write(out, record, StandardCharsets.UTF_8);
		}
		assertTrue(failures.isEmpty(), "Task ribbon priority failures:\n" + String.join("\n", failures));
	}

	@Test
	void insertBodyArrowAndKeyboardEachRunOnce() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			resize(fixture, 1024);
			assertTrue(fixture.selectTab(TASK_TAB));
			fixture.clickRow(1);
			AtomicInteger runs = new AtomicInteger();

			AbstractButton insert = counted(fixture, runs);
			RibbonGuiSupport.clickSplitPrimary(fixture.robot, insert);
			GuiAcceptanceSupport.await(() -> runs.get() == 1, "the Insert body must run the command");
			fixture.robot.waitForIdle();
			assertEquals(1, runs.get(), "the Insert body ran more than once");

			AbstractButton again = counted(fixture, runs);
			Point arrow = onEdt(() -> {
				Point origin = again.getLocationOnScreen();
				return new Point(origin.x + again.getWidth() - 4, origin.y + again.getHeight() / 2);
			});
			fixture.robot.mouseMove(arrow.x, arrow.y);
			fixture.robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			fixture.robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			fixture.robot.waitForIdle();
			assertEquals(1, runs.get(), "the Insert arrow must open the menu without running Insert");
			closePopups(fixture);

			// The ribbon commands are reached from the keyboard through the sheet's own Insert key,
			// which runs the same canonical Insert action once.
			int rowsBefore = rowCount(fixture);
			// The Insert body above put a blank row above task 2, so task 2 is now row 2. A blank row
			// would be filled in place rather than add a row.
			fixture.clickRow(2);
			fixture.pressKey(KeyEvent.VK_INSERT);
			GuiAcceptanceSupport.await(() -> rowCount(fixture) == rowsBefore + 1, "the Insert key must insert one row");
			fixture.robot.waitForIdle();
			assertEquals(rowsBefore + 1, rowCount(fixture), "the Insert key inserted more than one row");		}
	}

	private static AbstractButton counted(RibbonCommandGuiFixture fixture, AtomicInteger runs) throws Exception {
		fixture.selectTab(TASK_TAB);
		AbstractButton button = fixture.command("RibbonInsert");
		SwingUtilities.invokeAndWait(() -> button.addActionListener(event -> runs.incrementAndGet()));
		return button;
	}

	/** direct (with the real button area and label) or menu (reached through a group menu). */
	private static String describe(RibbonCommandGuiFixture fixture, String id) throws Exception {
		return onEdt(() -> {
			Component found = RibbonGuiSupport.findCommand(fixture.window, id);
			if (!(found instanceof AbstractButton button)) return "absent";
			if (!button.isShowing() || !insideViewport(button)) return "menu label=" + button.getText();
			Rectangle area = new Rectangle(button.getLocationOnScreen(), button.getSize());
			return "direct label=" + button.getText() + " area=" + area.width + "x" + area.height + "@" + area.x + "," + area.y;
		});
	}

	private static boolean insideViewport(Component component) {
		for (Container parent = component.getParent(); parent != null; parent = parent.getParent()) {
			if (parent instanceof JViewport viewport) {
				Rectangle inView = SwingUtilities.convertRectangle(component.getParent(), component.getBounds(), viewport.getView());
				return viewport.getViewRect().contains(inView);
			}
		}
		return true;
	}

	/**
	 * Windows does not make a window wider than the screen, so a wider width is checked at the full
	 * screen width instead. A 1024x768 display therefore checks 1024 and 800.
	 */
	private static int[] widthsOnThisScreen(RibbonCommandGuiFixture fixture) throws Exception {
		int screen = onEdt(() -> fixture.window.getGraphicsConfiguration().getBounds().width);
		return java.util.Arrays.stream(WIDTHS).map(width -> Math.min(width, screen)).distinct().toArray();
	}

	private static void resize(RibbonCommandGuiFixture fixture, int width) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			fixture.window.setExtendedState(java.awt.Frame.NORMAL);
			fixture.window.setSize(width, Math.max(fixture.window.getHeight(), 700));
		});
		fixture.robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> Math.abs(fixture.window.getWidth() - width) <= 16),
			"the window did not reach " + width + " px");
		fixture.robot.waitForIdle();
		Thread.sleep(300);
		fixture.robot.waitForIdle();
	}

	private static void closePopups(RibbonCommandGuiFixture fixture) {
		fixture.pressKey(KeyEvent.VK_ESCAPE);
	}

	private static int rowCount(RibbonCommandGuiFixture fixture) {
		try {
			var sheet = fixture.activeSheet();
			return onEdt(sheet::getRowCount);
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}

	private static List<String> concat(List<String> first, List<String> second) {
		List<String> all = new ArrayList<>(first);
		all.addAll(second);
		return all;
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> work) throws Exception {
		Object[] result = new Object[1];
		Exception[] failure = new Exception[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				result[0] = work.call();
			} catch (Exception ex) {
				failure[0] = ex;
			}
		});
		if (failure[0] != null) throw failure[0];
		@SuppressWarnings("unchecked")
		T value = (T) result[0];
		return value;
	}

	private static <T> T onEdtUnchecked(java.util.concurrent.Callable<T> work) {
		try {
			return onEdt(work);
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}
}
