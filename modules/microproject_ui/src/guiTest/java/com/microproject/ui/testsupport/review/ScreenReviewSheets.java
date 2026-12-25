/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.review;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import javax.imageio.ImageIO;

/**
 * Prepares the pictures of {@code guiScreenReview} for a person: {@code changed.txt} names the screens that look
 * different from the run before, and {@code sheets} holds the pictures of each group side by side.
 */
public final class ScreenReviewSheets {
	private static final int COLUMNS = 3, CELL_WIDTH = 640, CELL_HEIGHT = 420, ROWS = 3;

	private ScreenReviewSheets() {
	}

	/** Arguments: the {@code screen-review} directory of this run and, if there is one, that of the run before. */
	public static void main(String[] arguments) throws IOException {
		Path review = Path.of(arguments[0]);
		Path before = arguments.length > 1 ? Path.of(arguments[1]) : null;
		List<Path> pictures;
		try (var files = Files.list(review.resolve("review"))) {
			pictures = files.filter(file -> file.toString().endsWith(".png")).sorted().toList();
		}
		List<String> changed = new ArrayList<>();
		TreeMap<String, List<Path>> groups = new TreeMap<>();
		for (Path picture : pictures) {
			String name = picture.getFileName().toString().replace(".png", "");
			groups.computeIfAbsent(name.substring(0, name.indexOf('-')), group -> new ArrayList<>()).add(picture);
			Path old = before == null ? null : before.resolve("review").resolve(picture.getFileName());
			if (old == null || !Files.exists(old)) changed.add(name + "\tnew");
			else {
				double part = difference(ImageIO.read(old.toFile()), ImageIO.read(picture.toFile()));
				if (part > 0.001) changed.add(name + String.format(java.util.Locale.ROOT, "\t%.1f%%", part * 100));
			}
		}
		Files.write(review.resolve("changed.txt"), changed, StandardCharsets.UTF_8);
		Path sheets = Files.createDirectories(review.resolve("sheets"));
		for (var group : groups.entrySet()) {
			int size = COLUMNS * ROWS;
			for (int i = 0; i < group.getValue().size(); i += size)
				ImageIO.write(sheet(group.getValue().subList(i, Math.min(i + size, group.getValue().size()))), "png",
					sheets.resolve(group.getKey() + "-" + (i / size + 1) + ".png").toFile());
		}
		System.out.println(pictures.size() + " screens, " + changed.size() + " changed or new");
	}

	/** The part of the pixels that a person would see as different. */
	static double difference(BufferedImage old, BufferedImage now) {
		if (old.getWidth() != now.getWidth() || old.getHeight() != now.getHeight()) return 1;
		long different = 0;
		for (int y = 0; y < now.getHeight(); y++) for (int x = 0; x < now.getWidth(); x++) {
			int a = old.getRGB(x, y), b = now.getRGB(x, y);
			if (Math.abs((a >> 16 & 255) - (b >> 16 & 255)) > 16 || Math.abs((a >> 8 & 255) - (b >> 8 & 255)) > 16
				|| Math.abs((a & 255) - (b & 255)) > 16) different++;
		}
		return (double) different / ((long) now.getWidth() * now.getHeight());
	}

	private static BufferedImage sheet(List<Path> pictures) throws IOException {
		int rows = (pictures.size() + COLUMNS - 1) / COLUMNS;
		BufferedImage sheet = new BufferedImage(COLUMNS * CELL_WIDTH, rows * CELL_HEIGHT, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = sheet.createGraphics();
		graphics.setColor(Color.GRAY);
		graphics.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
		graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		for (int i = 0; i < pictures.size(); i++) {
			BufferedImage picture = ImageIO.read(pictures.get(i).toFile());
			int x = i % COLUMNS * CELL_WIDTH, y = i / COLUMNS * CELL_HEIGHT;
			double scale = Math.min(1, Math.min((CELL_WIDTH - 10.0) / picture.getWidth(), (CELL_HEIGHT - 30.0) / picture.getHeight()));
			graphics.setColor(Color.WHITE);
			graphics.drawString(pictures.get(i).getFileName().toString(), x + 5, y + 15);
			graphics.drawImage(picture, x + 5, y + 22, (int) (picture.getWidth() * scale), (int) (picture.getHeight() * scale), null);
		}
		graphics.dispose();
		return sheet;
	}
}
