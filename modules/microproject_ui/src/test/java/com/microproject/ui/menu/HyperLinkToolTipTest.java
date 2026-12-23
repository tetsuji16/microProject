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
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Shape;

import javax.swing.JEditorPane;
import javax.swing.JToolTip;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import javax.swing.text.AttributeSet;
import javax.swing.text.GlyphView;
import javax.swing.text.View;
import javax.swing.text.html.HTML;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.microproject.ui.help.HelpUtil;

/**
 * Issue #165: extractTip() threw StringIndexOutOfBoundsException for HTML
 * tooltips shorter than the internal prefix template and for tooltips with no
 * '<' after the prefix.
 */
class HyperLinkToolTipTest {

	@Test
	void extractTipReturnsShortHtmlTipUnchanged() {
		String tip = "<html>Hello</html>";
		assertEquals(tip, HyperLinkToolTip.extractTip(tip));
	}

	@Test
	void extractTipReturnsPlainTextTipUnchanged() {
		String tip = "plain tooltip";
		assertEquals(tip, HyperLinkToolTip.extractTip(tip));
	}

	@Test
	void extractTipStripsTemplateTags() {
		assertEquals("My Tip", HyperLinkToolTip.extractTip(HyperLinkToolTip.helpTipText("My Tip", null, null, null)));
	}

	@Test
	void extractTipReturnsTextOfTipWithHelpLink() {
		String tip = HyperLinkToolTip.helpTipText("保存します (Ctrl+S)", "help", "demo", "doc");
		assertEquals("保存します (Ctrl+S)", HyperLinkToolTip.extractTip(tip));
	}

	@Test
	void extractTipHandlesMissingClosingTag() {
		String tip = HyperLinkToolTip.helpTipText("No closing tag here", null, null, null);
		assertEquals("No closing tag here", HyperLinkToolTip.extractTip(tip.substring(0, tip.indexOf("</"))));
	}

	@Test
	void helpLineIsALinkToTheHelpTopicWithoutAnImage() throws Exception {
		String tip = HyperLinkToolTip.helpTipText("Save", null, null, "Creating_a_Project");
		assertFalse(tip.contains("<img"), tip);
		SwingUtilities.invokeAndWait(() -> {
			GlyphView link = glyphs(linkedTip("Save", "Creating_a_Project")).get(1);
			AttributeSet anchor = (AttributeSet) link.getElement().getAttributes().getAttribute(HTML.Tag.A);
			assertEquals(HelpUtil.getHelpURL("Creating_a_Project"), anchor.getAttribute(HTML.Attribute.HREF));
			assertEquals(rgb(UIManager.getColor("Component.linkColor")), rgb(link.getForeground()));
		});
	}

	@Test
	void linkedTipUsesTooltipFont() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (int size : new int[] { 9, 12, 18 }) {
				Font font = new Font(Font.DIALOG, Font.PLAIN, size);
				UIManager.put("ToolTip.font", new FontUIResource(font));
				for (GlyphView glyph : glyphs(linkedTip("Save the project", "doc"))) {
					assertEquals(font.getFamily(), glyph.getFont().getFamily());
					assertEquals(size, glyph.getFont().getSize());
				}
			}
		});
	}

	@Test
	void linkedTipHasSameLineHeightAndPaddingAsOrdinaryTip() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String text = "Save the project to disk, keeping the baseline and every resource assignment (Ctrl+S)";
			for (int size : new int[] { 9, 12, 18 }) {
				UIManager.put("ToolTip.font", new FontUIResource(new Font(Font.DIALOG, Font.PLAIN, size)));
				JToolTip ordinary = new JToolTip();
				ordinary.setTipText(text);
				HyperLinkToolTip linked = linkedTip(text, null);
				assertEquals(ordinary.getPreferredSize().height, linked.getPreferredSize().height);
				assertTrue(Math.abs(ordinary.getPreferredSize().width - linked.getPreferredSize().width) <= 2,
						ordinary.getPreferredSize() + " / " + linked.getPreferredSize());

				HyperLinkToolTip withLink = linkedTip(text, "doc");
				Rectangle line = bounds(withLink, glyphs(withLink).get(0));
				Insets insets = ordinary.getInsets();
				assertEquals(insets.top, line.y);
				assertEquals(ordinary.getFontMetrics(ordinary.getFont()).getHeight(), line.height);
				assertEquals(insets.bottom, withLink.getPreferredSize().height - bottomOfContent(withLink));
			}
		});
	}

	@Test
	void linkedTipFollowsThemeColors() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertThemeColors();
			FlatDarkLaf.setup();
			assertThemeColors();
		});
	}

	private static void assertThemeColors() {
		HyperLinkToolTip tip = linkedTip("Read <a href=\"https://example.invalid/\">more</a>", null);
		assertEquals(UIManager.getColor("ToolTip.background").getRGB(), tip.getBackground().getRGB());
		assertEquals(UIManager.getColor("ToolTip.background").getRGB(), editor(tip).getBackground().getRGB());
		assertTrue(tip.isOpaque());
		java.util.List<GlyphView> glyphs = glyphs(tip);
		assertEquals(rgb(UIManager.getColor("ToolTip.foreground")), rgb(glyphs.get(0).getForeground()));
		assertEquals(rgb(UIManager.getColor("Component.linkColor")), rgb(glyphs.get(1).getForeground()));
	}

	private LookAndFeel previousLookAndFeel;

	@BeforeEach
	void installFlatLaf() {
		previousLookAndFeel = UIManager.getLookAndFeel();
		FlatLightLaf.setup();
	}

	@AfterEach
	void restoreLookAndFeel() throws Exception {
		UIManager.put("ToolTip.font", null);
		UIManager.setLookAndFeel(previousLookAndFeel);
	}

	private static int rgb(Color color) {
		return color.getRGB() & 0xffffff;
	}

	private static HyperLinkToolTip linkedTip(String text, String docLink) {
		HyperLinkToolTip tip = new HyperLinkToolTip();
		tip.setTipText(HyperLinkToolTip.helpTipText(text, null, null, docLink));
		tip.setSize(tip.getPreferredSize());
		tip.doLayout();
		return tip;
	}

	private static JEditorPane editor(HyperLinkToolTip tip) {
		return (JEditorPane) tip.getComponent(0);
	}

	/** The painted text runs, without the line breaks the HTML parser adds. */
	private static java.util.List<GlyphView> glyphs(HyperLinkToolTip tip) {
		java.util.List<GlyphView> result = new java.util.ArrayList<>();
		collect(editor(tip).getUI().getRootView(editor(tip)), result);
		return result;
	}

	private static void collect(View view, java.util.List<GlyphView> result) {
		if (view instanceof GlyphView glyph && !glyph.getText(glyph.getStartOffset(), glyph.getEndOffset()).toString().isBlank())
			result.add(glyph);
		for (int i = 0; i < view.getViewCount(); i++)
			collect(view.getView(i), result);
	}

	/** Bounds of a text run in the coordinates of the tooltip. */
	private static Rectangle bounds(HyperLinkToolTip tip, GlyphView glyph) {
		JEditorPane editor = editor(tip);
		try {
			Shape shape = editor.getUI().getRootView(editor).modelToView(glyph.getStartOffset(),
					javax.swing.text.Position.Bias.Forward, glyph.getEndOffset(),
					javax.swing.text.Position.Bias.Backward, visibleArea(editor));
			Rectangle result = shape.getBounds();
			result.translate(editor.getX(), editor.getY());
			return result;
		} catch (javax.swing.text.BadLocationException e) {
			throw new AssertionError(e);
		}
	}

	private static Rectangle visibleArea(JEditorPane editor) {
		Insets insets = editor.getInsets();
		return new Rectangle(insets.left, insets.top, editor.getWidth() - insets.left - insets.right,
				editor.getHeight() - insets.top - insets.bottom);
	}

	private static int bottomOfContent(HyperLinkToolTip tip) {
		return editor(tip).getY() + editor(tip).getPreferredSize().height - editor(tip).getInsets().bottom;
	}
}
