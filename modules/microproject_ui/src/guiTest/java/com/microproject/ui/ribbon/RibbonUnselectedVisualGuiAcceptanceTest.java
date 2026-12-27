/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.FlatUiSupport;

/** Optional visual matrix only: real project, disabled-state geometry and manual screenshot review. */
class RibbonUnselectedVisualGuiAcceptanceTest {
	@Test
	void unselectedProjectRibbonIsLegibleAtNormalMaximizedAndNarrowWidths() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		boolean originalDark = FlatUiSupport.isDarkTheme();
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			var configuration = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
			var transform = configuration.getDefaultTransform();
			Rectangle screen = configuration.getBounds();
			assertEquals(1920L, Math.round(screen.width * transform.getScaleX()), "visual matrix requires the measured 1920px physical desktop");
			assertEquals(1080L, Math.round(screen.height * transform.getScaleY()), "visual matrix requires the measured 1080px physical desktop");
			Rectangle work = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			assertTrue(work.width >= 672 && work.height >= 480, "the actual desktop must accommodate the minimum window");
			int width = Math.min(1200, work.width - 16), height = Math.min(700, work.height - 16);
			for (boolean dark : List.of(false, true)) {
				String theme = dark ? "dark" : "light";
				ThemeManager.applyTheme(dark);
				resizeRestored(fixture, work, width, height, theme + "-normal");
				var sheet = fixture.activeSheet();
				fixture.onEdt(() -> { sheet.clearSelection(); return null; });
				GuiAcceptanceSupport.await(() -> sheet.getSelectedRowCount() == 0, "the real project still has a selected task");
				assertTrue(FlatUiSupport.isDarkTheme() == dark);
				AbstractButton normal = fixture.showCommand("RibbonBold");
				assertNotNull(normal, "real project must expose the font control");
				GuiAcceptanceSupport.await(() -> !normal.isEnabled(), "unselected project must disable Bold");
				assertUnselectedProjectGeometry(fixture, work, theme + "-normal", width, false);
				closeVisualPopup(fixture);
				Rectangle normalBounds = fixture.onEdt(fixture.window::getBounds);

				fixture.onEdt(() -> { fixture.window.setExtendedState(Frame.MAXIMIZED_BOTH); return null; });
				awaitWindow(fixture, () -> (fixture.window.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH
					&& fixture.window.getBounds().contains(work), "native maximized geometry was not reached");
				awaitRibbonLayout(fixture, theme + "-maximized");
				assertUnselectedProjectGeometry(fixture, work, theme + "-maximized", -1, true);
				closeVisualPopup(fixture);

				// Windows asynchronously restores the previous native bounds after the state
				// flag changes. Resizing in that same callback can momentarily report 640,
				// then be overwritten by the old restored width while a proxy is clicked.
				fixture.onEdt(() -> { fixture.window.setExtendedState(Frame.NORMAL); return null; });
				awaitWindow(fixture, () -> fixture.window.getExtendedState() == Frame.NORMAL
					&& fixture.window.getBounds().equals(normalBounds), "native restore did not recover the previously observed normal geometry");
				awaitRibbonLayout(fixture, theme + "-restored-before-resize");
				System.out.printf("ribbon visual %s restored-before-resize bounds=%s%n", theme, fixture.onEdt(fixture.window::getBounds));
				resizeRestored(fixture, work, 640, height, theme + "-narrow");
				assertUnselectedProjectGeometry(fixture, work, theme + "-narrow", 640, false);
				closeVisualPopup(fixture);
			}
		} finally {
			ThemeManager.applyTheme(originalDark);
		}
	}

	private static void resizeRestored(RibbonCommandGuiFixture fixture, Rectangle work, int width, int height, String label) throws Exception {
		fixture.onEdt(() -> {
			assertEquals(Frame.NORMAL, fixture.window.getExtendedState(), "resize must follow completed native restore");
			fixture.window.setBounds(work.x + 8, work.y + 8, width, height);
			return null;
		});
		awaitWindow(fixture, () -> fixture.window.getExtendedState() == Frame.NORMAL
			&& fixture.window.getWidth() >= width && fixture.window.getWidth() <= width + 40,
			"restored width was not reached at " + label);
		awaitRibbonLayout(fixture, label);
		assertWindowGeometry(fixture, width, false);
	}

	private static void awaitWindow(RibbonCommandGuiFixture fixture, java.util.concurrent.Callable<Boolean> predicate,
			String message) throws Exception {
		GuiAcceptanceSupport.await(() -> {
			try { return fixture.onEdt(predicate); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, message);
	}

	private static void awaitRibbonLayout(RibbonCommandGuiFixture fixture, String label) throws Exception {
		fixture.robot.waitForIdle();
		GuiAcceptanceSupport.awaitLaidOut(fixture.window, "native ribbon layout not settled at " + label, fixture.window.getRibbonPanel());
	}

	private static Rectangle assertWindowGeometry(RibbonCommandGuiFixture fixture, int expectedWidth, boolean maximized) throws Exception {
		return fixture.onEdt(() -> {
			Rectangle bounds = fixture.window.getBounds();
			int state = fixture.window.getExtendedState();
			if (maximized) assertEquals(Frame.MAXIMIZED_BOTH, state & Frame.MAXIMIZED_BOTH);
			else {
				assertEquals(Frame.NORMAL, state);
				assertTrue(bounds.width >= expectedWidth && bounds.width <= expectedWidth + 40, "unexpected restored width " + bounds);
			}
			return bounds;
		});
	}

	private static void assertUnselectedProjectGeometry(RibbonCommandGuiFixture fixture, Rectangle work,
			String label, int expectedWidth, boolean maximized) throws Exception {
		assertWindowGeometry(fixture, expectedWidth, maximized);
		assertEquals(0, fixture.onEdt(() -> fixture.manager.getCurrentFrame().getActiveSpreadSheet().getSelectedRowCount()));
		AbstractButton disabled = fixture.command("RibbonBold");
		assertNotNull(disabled, "disabled command remains discoverable");
		GuiAcceptanceSupport.await(() -> !disabled.isEnabled(), "disabled command lost its state at " + label);
		assertNotNull(fixture.onEdt(disabled::getDisabledIcon), "disabled command must expose its actual disabled icon");
		Rectangle windowBounds = assertWindowGeometry(fixture, expectedWidth, maximized);
		Rectangle buttonBounds = fixture.onEdt(() -> new Rectangle(disabled.getLocationOnScreen(), disabled.getSize()));
		assertTrue(work.contains(buttonBounds), "the disabled control must remain inside the usable screen: " + buttonBounds);
		assertEquals(disabled.getSize(), fixture.onEdt(() -> disabled.getVisibleRect().getSize()),
			"disabled control must not be clipped");
		// Native maximization can extend invisible frame margins beyond the screen.
		Rectangle visibleWindow = windowBounds.intersection(work);
		// An overflow popup may extend beyond the restored frame. Include the real disabled control in the capture.
		Rectangle captureBounds = visibleWindow.union(buttonBounds).intersection(work);
		assertFalse(visibleWindow.isEmpty());
		System.out.printf("ribbon visual %s window=%s captured=%s work=%s transform=%s locale=%s%n",
			label, windowBounds, captureBounds, work, fixture.window.getGraphicsConfiguration().getDefaultTransform(),
			java.util.Locale.getDefault());
		Path output = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts"),
			"ribbon-unselected-" + label + ".png");
		Files.createDirectories(output.getParent());
		assertTrue(ImageIO.write(fixture.robot.createScreenCapture(captureBounds), "png", output.toFile()),
			"could not write visual ribbon capture " + label);
		// Independent review of the visible disabled ink is deliberately manual: the full icon contract
		// tests separately calibrate generated variants against both surfaces.
		assertTrue(ImageIO.write(fixture.robot.createScreenCapture(buttonBounds), "png",
			output.resolveSibling("ribbon-unselected-" + label + "-disabled-control.png").toFile()),
			"could not write disabled control capture " + label);
	}

	private static void closeVisualPopup(RibbonCommandGuiFixture fixture) throws Exception {
		if (fixture.onEdt(() -> javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length) > 0) {
			fixture.robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			fixture.robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
				"visual inspection popup did not close");
		}
	}

}
