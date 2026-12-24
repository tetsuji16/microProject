/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.testsupport.review;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import com.microproject.ui.util.ColorLuminance;

/** The defects of a screen that can be found without a person: see {@code docs/design-review.md}. */
public final class ScreenChecks {
	/** WCAG 2.1, 1.4.3. */
	private static final double LEAST_CONTRAST = 4.5;

	/** One defect; {@code area} is in pixels of the picture. */
	public record Finding(String kind, String text, Rectangle area, String detail) {
	}

	private ScreenChecks() {
	}

	/** Checks what {@code root} has painted; call it on the event dispatch thread. */
	public static List<Finding> check(Component root, ScreenPicture picture) {
		List<Finding> findings = new ArrayList<>();
		Set<String> ownTexts = new HashSet<>();
		collectTexts(root, ownTexts);
		List<ScreenPicture.Text> texts = picture.texts();
		for (int i = 0; i < texts.size(); i++) {
			ScreenPicture.Text text = texts.get(i);
			// A text that is painted twice at the same place is judged by its last painting.
			if (texts.subList(i + 1, texts.size()).stream().noneMatch(later -> later.text().equals(text.text())
				&& later.ink().intersects(text.ink()))) checkText(root, picture, text, ownTexts, findings);
		}
		checkStackedLetters(root, picture, findings);
		if (root instanceof Container container) checkButtons(root, container, picture.scale(), findings);
		return findings;
	}

	private static void checkText(Component root, ScreenPicture picture, ScreenPicture.Text text, Set<String> ownTexts,
			List<Finding> findings) {
		double hidden = hiddenPart(picture.image(), text);
		// Another component was painted over the whole text, as the file screen is over the document.
		if (hidden > 0.9) return;
		Rectangle visible = text.visible();
		int x = (int) (visible.getCenterX() / picture.scale()), y = (int) (visible.getCenterY() / picture.scale());
		Component owner = SwingUtilities.getDeepestComponentAt(root, x, y);
		if (owner == null) owner = root;
		// On paper a column is as wide as the person made it, and the page ends where it ends.
		boolean paper = false;
		for (Component c = owner; c != null; c = c.getParent()) paper |= "officeBackstagePrintPreview".equals(c.getName());
		if (!text.displayable()) findings.add(new Finding("glyph", text.text(), visible, "the font has no glyph for a character"));
		// A thin line across a name, as from a link, still leaves it readable.
		if (hidden > 0.2 && !paper) findings.add(new Finding("covered", text.text(), visible,
			Math.round(hidden * 100) + "% is painted over"));
		boolean explained = paper || toolTip(root, owner, x, y) != null;
		boolean shortened = (text.text().endsWith("…") || text.text().endsWith("...")) && !ownTexts.contains(text.text());
		if (shortened && !explained) findings.add(new Finding("shortened", text.text(), visible, "no tooltip shows the rest"));
		int cut = Math.max(text.ink().width - visible.width, text.ink().height - visible.height);
		if (cut > 2 * picture.scale() && !explained && !scrolledAway(root, owner, text, picture.scale()))
			findings.add(new Finding("cut", text.text(), visible, cut + " pixels are outside the area of the text"));
		if (owner.isEnabled() && text.color() != null) {
			Color background = commonest(text.before());
			double contrast = ColorLuminance.contrast(over(text.color(), background), background);
			// Named by its colors: one wrong color is one defect, however many texts have it.
			// Pixels with more contrast than that color show that the text brought its own color.
			if (contrast < LEAST_CONTRAST && paintedContrast(text, background) < contrast + 1) findings.add(new Finding("contrast", String.format("#%06x on #%06x",
				text.color().getRGB() & 0xFFFFFF, background.getRGB() & 0xFFFFFF), visible,
				String.format(java.util.Locale.ROOT, "%.1f:1 for %s", contrast, text.text())));
		}
	}

	private static double paintedContrast(ScreenPicture.Text text, Color background) {
		double most = 1;
		for (int y = 0; y < text.visible().height; y++) for (int x = 0; x < text.visible().width; x++) {
			int painted = text.after().getRGB(x, y);
			if (painted != text.before().getRGB(x, y)) most = Math.max(most, ColorLuminance.contrast(new Color(painted), background));
		}
		return most;
	}

	/** A label that is too narrow for its words breaks into one letter a line. */
	private static void checkStackedLetters(Component root, ScreenPicture picture, List<Finding> findings) {
		Map<JComponent, Rectangle> letters = new java.util.LinkedHashMap<>();
		Map<JComponent, Integer> lines = new HashMap<>();
		for (ScreenPicture.Text text : picture.texts()) {
			Component owner = SwingUtilities.getDeepestComponentAt(root, (int) (text.visible().getCenterX() / picture.scale()),
				(int) (text.visible().getCenterY() / picture.scale()));
			String words = owner instanceof JLabel label ? label.getText() : owner instanceof AbstractButton button ? button.getText() : null;
			if (words == null || text.text().strip().length() != 1) continue;
			Rectangle before = letters.get((JComponent) owner);
			if (before == null || text.ink().y >= before.y + before.height) lines.merge((JComponent) owner, 1, Integer::sum);
			letters.merge((JComponent) owner, text.ink(), Rectangle::union);
		}
		letters.forEach((owner, area) -> {
			if (lines.get(owner) < 3) return;
			String words = (owner instanceof JLabel label ? label.getText() : ((AbstractButton) owner).getText()).replaceAll("<[^>]*>", "");
			findings.add(new Finding("stacked", words, area, lines.get(owner) + " lines of one letter"));
		});
	}

	/** The part of the glyphs that something painted later has changed; 1 when nothing of them can be seen. */
	private static double hiddenPart(BufferedImage finished, ScreenPicture.Text text) {
		Rectangle area = text.visible();
		Color background = commonest(finished.getSubimage(area.x, area.y, area.width, area.height));
		int ink = 0, changed = 0;
		boolean seen = false;
		for (int y = 0; y < area.height; y++) for (int x = 0; x < area.width; x++) {
			int painted = text.after().getRGB(x, y);
			if (painted == text.before().getRGB(x, y)) continue;
			ink++;
			if (finished.getRGB(area.x + x, area.y + y) != painted) changed++;
			// A cover in the color of the glyphs leaves their pixels unchanged, but nobody sees them.
			else seen |= ColorLuminance.contrast(new Color(painted), background) > 1.5;
		}
		return ink == 0 ? 0 : seen ? (double) changed / ink : changed == 0 ? 0 : 1;
	}

	/** A text at the edge of a scroll pane continues when the person scrolls. */
	private static boolean scrolledAway(Component root, Component owner, ScreenPicture.Text text, double scale) {
		for (Container parent = owner instanceof Container own ? own : owner.getParent(); parent != null && parent != root;
				parent = parent.getParent()) {
			if (!(parent instanceof JViewport viewport)) continue;
			Rectangle area = SwingUtilities.convertRectangle(viewport, new Rectangle(viewport.getSize()), root);
			Rectangle inside = new Rectangle((int) (area.x * scale) + 2, (int) (area.y * scale) + 2,
				(int) (area.width * scale) - 4, (int) (area.height * scale) - 4);
			if (!inside.contains(text.ink())) return true;
		}
		return false;
	}

	private static String toolTip(Component root, Component owner, int x, int y) {
		for (Component candidate = owner; candidate != null; candidate = candidate.getParent()) {
			if (candidate instanceof JComponent component) {
				var point = SwingUtilities.convertPoint(root, x, y, component);
				String tip = component.getToolTipText(new MouseEvent(component, MouseEvent.MOUSE_MOVED, 0, 0,
					point.x, point.y, 0, false));
				if (tip != null && !tip.isBlank()) return tip;
			}
			if (candidate == root) break;
		}
		return null;
	}

	private static void collectTexts(Component component, Set<String> texts) {
		if (component instanceof AbstractButton button) texts.add(button.getText());
		if (component instanceof JLabel label) texts.add(label.getText());
		if (component instanceof Container container) for (Component child : container.getComponents()) collectTexts(child, texts);
	}

	/** Buttons side by side share their top and height; fields below each other share their left edge. */
	private static void checkButtons(Component root, Container parent, double scale, List<Finding> findings) {
		List<Component> shown = new ArrayList<>();
		for (Component child : parent.getComponents()) if (child.isVisible() && child.getWidth() > 0 && child.getHeight() > 0) shown.add(child);
		for (int i = 0; i < shown.size(); i++) {
			Component a = shown.get(i);
			for (Component b : shown.subList(i + 1, shown.size())) {
				boolean sameRow = a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight();
				if (isTextButton(a) && isTextButton(b) && sameRow && (a.getY() != b.getY() || a.getHeight() != b.getHeight()))
					findings.add(new Finding("row", ((JButton) a).getText() + " | " + ((JButton) b).getText(), area(root, a, b, scale),
						"y " + a.getY() + " and " + b.getY() + ", height " + a.getHeight() + " and " + b.getHeight()));
				int offset = Math.abs(a.getX() - b.getX());
				if (isField(a) && isField(b) && !sameRow && offset > 0 && offset <= 3)
					findings.add(new Finding("column", a.getClass().getSimpleName() + " | " + b.getClass().getSimpleName(),
						area(root, a, b, scale), "x " + a.getX() + " and " + b.getX()));
			}
			if (a instanceof Container container) checkButtons(root, container, scale, findings);
		}
	}

	private static boolean isTextButton(Component component) {
		return component instanceof JButton button && button.getText() != null && !button.getText().isBlank();
	}

	private static boolean isField(Component component) {
		return component instanceof JTextField || component instanceof JComboBox<?> || component instanceof JSpinner;
	}

	private static Rectangle area(Component root, Component a, Component b, double scale) {
		Rectangle both = SwingUtilities.convertRectangle(a.getParent(), a.getBounds().union(b.getBounds()), root);
		return new Rectangle((int) (both.x * scale), (int) (both.y * scale), (int) (both.width * scale), (int) (both.height * scale));
	}

	private static Color over(Color text, Color background) {
		double alpha = text.getAlpha() / 255.0;
		return new Color((int) (text.getRed() * alpha + background.getRed() * (1 - alpha)),
			(int) (text.getGreen() * alpha + background.getGreen() * (1 - alpha)),
			(int) (text.getBlue() * alpha + background.getBlue() * (1 - alpha)));
	}

	private static Color commonest(BufferedImage image) {
		Map<Integer, Integer> counts = new HashMap<>();
		for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) counts.merge(image.getRGB(x, y), 1, Integer::sum);
		return new Color(counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey());
	}
}
