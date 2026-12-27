/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.testsupport.review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;
import javax.swing.JRootPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;

/**
 * The screen review picture must show what the screen shows (#3364). A Robot capture of nothing but the root pane of
 * the window of this test is the independent reference.
 */
class ScreenPictureGuiAcceptanceTest {
	/** The part of the root pane that holds the title, the quick access toolbar and the search field. */
	private static final int TITLE_HEIGHT = 32;
	private static final int FIRST_ROW = 1, LAST_ROW = 3, FIRST_COLUMN = 2, LAST_COLUMN = 3;

	private MainRibbonFrame window;
	private GraphicManager manager;
	private JTable sheet;

	@Test
	@Timeout(value = 3, unit = TimeUnit.MINUTES)
	void thePictureShowsTheSelectionAndTheTitleAsTheScreenDoes() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Robot robot = new Robot();
		boolean newLook = Environment.isNewLook();
		ReviewProject[] data = new ReviewProject[1];
		SwingUtilities.invokeAndWait(() -> data[0] = ReviewProject.create());
		try {
			SwingUtilities.invokeAndWait(() -> open(data[0]));
			List<String> differences = new ArrayList<>();
			for (boolean dark : new boolean[] { false, true }) {
				SwingUtilities.invokeAndWait(() -> {
					ThemeManager.applyTheme(dark);
					window.validate();
					sheet = manager.getCurrentFrame().getTopSpreadSheet();
					sheet.clearSelection();
					sheet.setRowSelectionInterval(FIRST_ROW, LAST_ROW);
					sheet.setColumnSelectionInterval(FIRST_COLUMN, LAST_COLUMN);
					window.toFront();
				});
				compare(robot, dark ? "dark" : "light", differences);
			}
			assertEquals(List.of(), differences, "the picture differs from the screen");
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				ThemeManager.applyTheme(false);
				if (manager != null) manager.cleanUp();
				if (window != null) window.dispose();
			});
			Environment.setNewLook(newLook);
			UiDispatch.setDispatcher(null);
		}
	}

	private void open(ReviewProject data) {
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		Environment.setNewLook(true);
		window = new MainRibbonFrame("microProject", null);
		manager = new GraphicManager(window);
		window.setGraphicManager(manager);
		manager.initView();
		manager.addProjectFrame(data.project());
		window.setSize(1024, 720);
		window.setLocation(0, 0);
		window.setAlwaysOnTop(true);
		window.setVisible(true);
	}

	private void compare(Robot robot, String theme, List<String> differences) throws Exception {
		for (int i = 0; i < 3; i++) {
			robot.waitForIdle();
			Toolkit.getDefaultToolkit().sync();
			robot.delay(300);
		}
		Rectangle[] area = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			JRootPane root = window.getRootPane();
			area[0] = new Rectangle(root.getLocationOnScreen(), root.getSize());
		});
		// Away from the toolbar, so that no tooltip covers the reference.
		robot.mouseMove(area[0].x + area[0].width / 2, area[0].y + area[0].height - 8);
		robot.delay(500);
		List<java.awt.Image> variants = robot.createMultiResolutionScreenCapture(area[0]).getResolutionVariants();
		BufferedImage screen = (BufferedImage) variants.get(variants.size() - 1);
		double scale = screen.getWidth() / (double) area[0].width;
		SwingUtilities.invokeAndWait(() -> {
			BufferedImage picture = ScreenPicture.of(window, scale).image();
			JRootPane root = window.getRootPane();
			Point origin = SwingUtilities.convertPoint(root, 0, 0, window);
			int left = scaled(origin.x, scale), top = scaled(origin.y, scale);
			// At a fractional display scale the screen and the picture can round the window edge to different device
			// pixels, so the two are aligned by the one pixel around it that matches the title area best.
			int height = Math.min(scaled(TITLE_HEIGHT, scale), screen.getHeight());
			Point shift = new Point();
			double share = -1;
			for (int dx = -1; dx <= 1; dx++) {
				for (int dy = -1; dy <= 1; dy++) {
					double found = matching(screen, picture, left + dx, top + dy, height);
					if (found > share) {
						share = found;
						shift.setLocation(left + dx, top + dy);
					}
				}
			}
			save(screen, theme + "-screen");
			save(picture, theme + "-picture");
			for (int row = FIRST_ROW; row <= LAST_ROW; row++) {
				for (int column = FIRST_COLUMN; column <= LAST_COLUMN; column++) {
					assertTrue(sheet.isCellSelected(row, column));
					Rectangle cell = sheet.getCellRect(row, column, false);
					Point inside = SwingUtilities.convertPoint(sheet, cell.x + cell.width - 4, cell.y + 3, root);
					int x = scaled(inside.x, scale), y = scaled(inside.y, scale);
					Color expected = new Color(screen.getRGB(x, y)), actual = new Color(picture.getRGB(x + shift.x, y + shift.y));
					assertNotEquals(sheet.getBackground().getRGB(), expected.getRGB(), "the screen shows the selection");
					if (!close(expected, actual, 2))
						differences.add(theme + " cell " + row + "," + column + " screen " + hex(expected) + " picture " + hex(actual));
				}
			}
			System.out.println("#3364 " + theme + " scale " + scale + ": title area pixels that match " + share);
			if (share < 0.95) differences.add(theme + " title area: only " + share + " of the pixels match");
		});
	}

	/** The share of the title area that looks the same, leaving out the rounded corners and edges of the window. */
	private static double matching(BufferedImage screen, BufferedImage picture, int left, int top, int height) {
		int matching = 0, all = 0;
		for (int y = 2; y < height; y++) {
			for (int x = 2; x < screen.getWidth() - 2; x++) {
				all++;
				if (close(new Color(screen.getRGB(x, y)), new Color(picture.getRGB(x + left, y + top)), 48)) matching++;
			}
		}
		return matching / (double) all;
	}

	private static int scaled(int value, double scale) {
		return (int) Math.round(value * scale);
	}

	private static boolean close(Color first, Color second, int tolerance) {
		return Math.abs(first.getRed() - second.getRed()) <= tolerance && Math.abs(first.getGreen() - second.getGreen()) <= tolerance
			&& Math.abs(first.getBlue() - second.getBlue()) <= tolerance;
	}

	private static String hex(Color color) {
		return String.format("#%06X", color.getRGB() & 0xffffff);
	}

	private static void save(BufferedImage image, String name) {
		try {
			Path directory = Files.createDirectories(Path.of(System.getProperty("microproject.gui.artifacts.dir",
				"build/reports/guiTest-artifacts"), "screen-picture"));
			ImageIO.write(image, "png", new File(directory.toFile(), name + ".png"));
		} catch (java.io.IOException failure) {
			throw new java.io.UncheckedIOException(failure);
		}
	}
}
