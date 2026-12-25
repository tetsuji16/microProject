/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.ribbon.backstage.BackstageExportPage;
import com.microproject.ui.ribbon.backstage.BackstageHomePage;

/** Texts and layout of the File screen (issue #3237). */
class BackstageTextsTest {
	@Test
	void noScreenTextOffersXps() {
		for (Locale locale : List.of(Locale.ROOT, Locale.JAPAN)) {
			ResourceBundle menu = bundle(locale);
			for (String key : menu.keySet())
				assertFalse(menu.getString(key).contains("XPS"), locale + " " + key);
		}
	}

	@Test
	void informationPageNamesTheBaselineDates() {
		assertEquals("基準計画", bundle(Locale.JAPAN).getString("FileBackstage.info.baseline"));
		assertEquals("Baseline", bundle(Locale.ROOT).getString("FileBackstage.info.baseline"));
	}

	@Test
	void exportDescriptionUsesTheWidthOfTheButtonBelow() throws Exception {
		for (Locale locale : List.of(Locale.ROOT, Locale.JAPAN)) {
			ResourceBundle menu = bundle(locale);
			SwingUtilities.invokeAndWait(() -> {
				JButton pdf = new JButton();
				pdf.setActionCommand("RibbonPDF");
				BackstageExportPage page = new BackstageExportPage(pdf, null, null,
						key -> menu.containsKey(key) ? menu.getString(key) : key);
				layOut(page, 1100, 600);
				JLabel description = (JLabel) named(page, "officeBackstageExportPdfDescription");
				JLabel oneLine = new JLabel("<html>X</html>");
				oneLine.setBorder(description.getBorder());
				assertEquals(oneLine.getPreferredSize().height, description.getPreferredSize().height,
						locale + ": the description wraps although there is room");
				assertTrue(description.getPreferredSize().width <= pdf.getWidth(),
						locale + ": " + description.getPreferredSize().width + " > " + pdf.getWidth());
			});
		}
	}

	@Test
	void exportDescriptionStaysWholeInANarrowWindow() throws Exception {
		ResourceBundle menu = bundle(Locale.JAPAN);
		SwingUtilities.invokeAndWait(() -> {
			JButton pdf = new JButton();
			pdf.setActionCommand("RibbonPDF");
			BackstageExportPage page = new BackstageExportPage(pdf, null, null,
					key -> menu.containsKey(key) ? menu.getString(key) : key);
			layOut(page, 1100, 600);
			layOut(page, 340, 600);
			JLabel description = (JLabel) named(page, "officeBackstageExportPdfDescription");
			assertTrue(description.getWidth() >= description.getPreferredSize().width,
					"cut off at the right: " + description.getWidth());
			assertTrue(description.getHeight() >= description.getPreferredSize().height,
					"cut off at the bottom: " + description.getHeight());
		});
	}

	@Test
	void emptyRecentListMessageSitsRightUnderTheHeading() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			BackstageHomePage page = new BackstageHomePage(new JButton(), List.of(), entry -> { }, key -> key);
			layOut(page, 900, 700);
			JLabel heading = (JLabel) named(page, "officeBackstageHomeRecentHeading");
			JLabel empty = page.getEmptyMessage();
			var view = new java.awt.Rectangle(empty.getWidth(), empty.getHeight());
			var insets = empty.getInsets();
			view.setBounds(insets.left, insets.top, view.width - insets.left - insets.right,
					view.height - insets.top - insets.bottom);
			var icon = new java.awt.Rectangle();
			var text = new java.awt.Rectangle();
			SwingUtilities.layoutCompoundLabel(empty, empty.getFontMetrics(empty.getFont()), empty.getText(), null,
					empty.getVerticalAlignment(), empty.getHorizontalAlignment(), empty.getVerticalTextPosition(),
					empty.getHorizontalTextPosition(), view, icon, text, 0);
			int gap = empty.getY() + text.y - (heading.getY() + heading.getHeight());
			assertTrue(gap >= 0 && gap <= 16, "gap under the heading: " + gap);
		});
	}

	private static ResourceBundle bundle(Locale locale) {
		return ResourceBundle.getBundle("com.microproject.ui.menu.menu", locale,
				ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT));
	}

	private static void layOut(Container page, int width, int height) {
		page.setSize(width, height);
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		for (int pass = 0; pass < 2; pass++) layOutChildren(page);
		var graphics = image.createGraphics();
		page.paint(graphics);
		graphics.dispose();
	}

	private static void layOutChildren(Container parent) {
		parent.doLayout();
		for (Component child : parent.getComponents())
			if (child instanceof Container container) layOutChildren(container);
	}

	private static Component named(Container parent, String name) {
		List<Component> pending = new ArrayList<>(List.of(parent.getComponents()));
		while (!pending.isEmpty()) {
			Component component = pending.removeFirst();
			if (name.equals(component.getName())) return component;
			if (component instanceof Container container) pending.addAll(List.of(container.getComponents()));
		}
		throw new AssertionError("missing " + name);
	}
}
