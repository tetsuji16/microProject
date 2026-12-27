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
			Rectangle work = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			assertTrue(work.width >= 672 && work.height >= 480, "the actual desktop must accommodate the minimum window");
			int width = Math.min(1200, work.width - 16), height = Math.min(700, work.height - 16);
			for (boolean dark : List.of(false, true)) {
				String theme = dark ? "dark" : "light";
				ThemeManager.applyTheme(dark);
				fixture.onEdt(() -> {
					fixture.window.setExtendedState(Frame.NORMAL);
					fixture.window.setBounds(work.x + 8, work.y + 8, width, height);
					return null;
				});
				fixture.robot.waitForIdle();
				var sheet = fixture.activeSheet();
				fixture.onEdt(() -> { sheet.clearSelection(); return null; });
				GuiAcceptanceSupport.await(() -> sheet.getSelectedRowCount() == 0, "the real project still has a selected task");
				assertTrue(FlatUiSupport.isDarkTheme() == dark);
				AbstractButton normal = fixture.showCommand("RibbonBold");
				assertNotNull(normal, "real project must expose the font control");
				GuiAcceptanceSupport.await(() -> !normal.isEnabled(), "unselected project must disable Bold");
				assertUnselectedProjectGeometry(fixture, work, theme + "-normal", width, false);
				closeVisualPopup(fixture);

				fixture.onEdt(() -> { fixture.window.setExtendedState(Frame.MAXIMIZED_BOTH); return null; });
				GuiAcceptanceSupport.await(() -> (fixture.window.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH,
					"native maximized geometry was not reached");
				fixture.robot.waitForIdle();
				assertUnselectedProjectGeometry(fixture, work, theme + "-maximized", -1, true);
				closeVisualPopup(fixture);

				fixture.onEdt(() -> {
					fixture.window.setExtendedState(Frame.NORMAL);
					fixture.window.setBounds(work.x + 8, work.y + 8, 640, height);
					return null;
				});
				GuiAcceptanceSupport.await(() -> fixture.window.getWidth() >= 640 && fixture.window.getWidth() <= 680
					&& (fixture.window.getExtendedState() & Frame.MAXIMIZED_BOTH) == 0, "minimum restored width was not reached");
				fixture.robot.waitForIdle();
				assertUnselectedProjectGeometry(fixture, work, theme + "-narrow", 640, false);
				closeVisualPopup(fixture);
			}
		} finally {
			ThemeManager.applyTheme(originalDark);
		}
	}

	private static void assertUnselectedProjectGeometry(RibbonCommandGuiFixture fixture, Rectangle work,
			String label, int expectedWidth, boolean maximized) throws Exception {
		assertEquals(0, fixture.onEdt(() -> fixture.manager.getCurrentFrame().getActiveSpreadSheet().getSelectedRowCount()));
		AbstractButton disabled = fixture.command("RibbonBold");
		assertNotNull(disabled, "disabled command remains discoverable");
		GuiAcceptanceSupport.await(() -> !disabled.isEnabled(), "disabled command lost its state at " + label);
		assertNotNull(fixture.onEdt(disabled::getDisabledIcon), "disabled command must expose its actual disabled icon");
		Rectangle windowBounds = fixture.onEdt(fixture.window::getBounds);
		if (maximized) assertEquals(Frame.MAXIMIZED_BOTH, fixture.onEdt(fixture.window::getExtendedState) & Frame.MAXIMIZED_BOTH);
		else {
			assertFalse((fixture.onEdt(fixture.window::getExtendedState) & Frame.MAXIMIZED_BOTH) != 0);
			assertTrue(windowBounds.width >= expectedWidth && windowBounds.width <= expectedWidth + 40, "unexpected restored width " + windowBounds);
		}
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
