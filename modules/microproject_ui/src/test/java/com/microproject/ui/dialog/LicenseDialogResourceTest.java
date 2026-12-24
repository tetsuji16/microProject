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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import javax.swing.text.GlyphView;
import javax.swing.text.View;
import javax.swing.text.html.HTML;

import org.junit.jupiter.api.Test;

class LicenseDialogResourceTest {
	@Test
	void dialogTitleDoesNotRepeatApplicationName() {
		assertEquals("microProject License",
			LicenseDialog.buildDialogTitle("microProject", "License"));
		assertEquals("microProject ライセンス",
			LicenseDialog.buildDialogTitle("microProject", "ライセンス"));
	}

	@Test
	void licenseHtmlUsesTheStandardUiFont() {
		JEditorPane pane = new JEditorPane();

		LicenseDialog.configureReadableHtml(pane);

		assertEquals(Boolean.TRUE, pane.getClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES));
		assertEquals(UIManager.getFont("Label.font"), pane.getFont());
	}

	@Test
	void licenseTextKeepsReadableViewportBeforeAndAfterThePageLoads() throws Exception {
		String html = readResource("license/index.html");
		SwingUtilities.invokeAndWait(() -> {
			JEditorPane license = new JEditorPane();
			license.setContentType("text/html");
			JComponent content = LicenseDialog.createTabbedContent(license, new JEditorPane());
			Dimension packed = content.getPreferredSize();
			Dimension enlarged = new Dimension(packed.width + 200, packed.height + 140);

			assertReadableViewport(content, license, packed, "packed, page not loaded");
			assertReadableViewport(content, license, enlarged, "enlarged, page not loaded");
			license.setText(html);
			assertReadableViewport(content, license, enlarged, "enlarged, page loaded");
			assertReadableViewport(content, license, packed, "packed, page loaded");
		});
	}

	@Test
	void licensePageShrinksToASmallScreenInsteadOfScrollingTwice() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JEditorPane license = new JEditorPane();
			LicenseDialog.configureReadableHtml(license);
			JComponent content = LicenseDialog.createTabbedContent(license, new JEditorPane());
			JScrollPane outer = AbstractDialog.createContentViewport(content);
			outer.setSize(content.getPreferredSize().width, 450);
			layoutTree(outer);
			assertEquals(outer.getViewport().getSize(), content.getSize(), "the dialog content must not need a second scroll bar");
			JViewport page = (JViewport) license.getParent();
			assertEquals(page.getHeight(), page.getVisibleRect().height, "the end of the page viewport is cut off");
		});
	}

	private static void assertReadableViewport(JComponent content, JEditorPane license, Dimension size, String state) {
		content.setSize(size);
		layoutTree(content);
		JViewport viewport = (JViewport) license.getParent();
		assertTrue(viewport.getHeight() >= size.height - 100,
			state + ": viewport=" + viewport.getSize() + " content=" + size + " view=" + license.getSize());
	}

	private static void layoutTree(Container container) {
		container.doLayout();
		for (Component child : container.getComponents())
			if (child instanceof Container nested) layoutTree(nested);
	}

	@Test
	void openSourceNoticesTakeTheirTextColorFromTheTheme() throws Exception {
		URL url = getClass().getClassLoader().getResource("license/third-party/index.html");
		SwingUtilities.invokeAndWait(() -> {
			Object foreground = UIManager.get("Label.foreground");
			Object background = UIManager.get("Panel.background");
			try {
				// A dark theme: any color written into the page would stay dark on the dark surface.
				UIManager.put("Label.foreground", new ColorUIResource(0xEEEEEE));
				UIManager.put("Panel.background", new ColorUIResource(0x303030));
				JEditorPane pane = LicenseDialog.createEditorPane(url);
				pane.setForeground(new Color(0xEEEEEE));
				View root = pane.getUI().getRootView(pane);
				root.setSize(690, 2000); // lays the text out into glyph runs
				List<String> dark = new ArrayList<>();
				int runs = collectDarkText(root, dark);
				assertTrue(runs > 100, "text runs checked: " + runs);
				assertEquals(List.of(), dark);
			} finally {
				UIManager.put("Label.foreground", foreground);
				UIManager.put("Panel.background", background);
			}
		});
	}

	private static int collectDarkText(View view, List<String> dark) {
		int runs = 0;
		if (view instanceof GlyphView glyphs && !glyphs.getElement().getAttributes().isDefined(HTML.Tag.A)) {
			String text = glyphs.getText(glyphs.getStartOffset(), glyphs.getEndOffset()).toString().strip();
			Color color = glyphs.getForeground();
			runs++;
			if (!text.isEmpty() && color.getRed() + color.getGreen() + color.getBlue() < 3 * 0x90)
				dark.add(text);
		}
		for (int i = 0; i < view.getViewCount(); i++)
			runs += collectDarkText(view.getView(i), dark);
		return runs;
	}

	@Test
	void licenseDialogResourcesLoad() throws Exception {
		assertEditorPaneCanLoad("license/index.html");
		assertEditorPaneCanLoad("license/third-party/index.html");
		assertInstallerLicenseCopyIsReadable();
		assertCurrentOpenSourceNotices();
		assertAboutCopyrightUsesMitNotice();
	}

	private void assertInstallerLicenseCopyIsReadable() throws Exception {
		String license = readResource("license/license.txt");
		assertTrue(license.startsWith("MICROPROJECT LICENSE"));
		assertTrue(license.contains("Copyright (c) 2026 microProject"));
		assertNoRemovedLicenseText(license);

		String licenseHtml = readResource("license/index.html");
		assertFalse(licenseHtml.contains("FONT SIZE=2"));
		assertTrue(licenseHtml.contains("microProject License"));
		assertTrue(licenseHtml.contains("Copyright (c) 2026 microProject"));
		assertNoRemovedLicenseText(licenseHtml);
	}

	private void assertNoRemovedLicenseText(String text) {
		assertFalse(text.contains("Common Public Attribution"));
		assertFalse(text.contains("CPAL"));
		assertFalse(text.toLowerCase(java.util.Locale.ROOT).contains("projectlibre"));
		assertFalse(text.toLowerCase(java.util.Locale.ROOT).contains("openproj"));
	}

	private void assertCurrentOpenSourceNotices() throws Exception {
		String notices = readResource("license/third-party/index.html");
		assertTrue(notices.contains("Open Source Software Notices"));
		assertTrue(notices.contains("FlatLaf"));
		assertTrue(notices.contains("Jackson"));
		assertTrue(notices.contains("MPXJ"));
		assertTrue(notices.contains("LGoodDatePicker"));
		assertFalse(notices.contains("Apache ANT"));
		assertFalse(notices.contains("JUnit"));
	}

	private void assertAboutCopyrightUsesMitNotice() throws Exception {
		for (String bundle : new String[] {"client", "client_ja", "client_de", "client_fr", "client_zh_CN", "client_sv"}) {
			Properties strings = new Properties();
			strings.load(new StringReader(readResource("com/microproject/i18n/" + bundle + ".properties")));
			String notice = strings.getProperty("AboutDialog.copyright");
			assertTrue(notice.startsWith("Copyright (c) 2026 microProject. "), bundle);
			assertTrue(notice.contains("MIT"), bundle);
			assertFalse(notice.contains("\n"), bundle + " must not append a translator credit");
			assertEquals(bundle.equals("client"), notice.contains("Licensed under the MIT License."), bundle);
		}
	}

	private String readResource(String resourceName) throws Exception {
		URL resource = LicenseDialog.class.getClassLoader().getResource(resourceName);
		assertNotNull(resource, resourceName + " must be packaged with microproject_ui.jar");
		try (InputStream stream = resource.openStream()) {
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private void assertEditorPaneCanLoad(String resourceName) throws Exception {
		URL resource = LicenseDialog.class.getClassLoader().getResource(resourceName);
		assertNotNull(resource, resourceName + " must be packaged with microproject_ui.jar");
		assertNotNull(new JEditorPane(resource).getDocument());
	}

	@Test
	void licensePagesAreCompleteWhenTheyAreFirstShown() throws Exception {
		for (URL page : new URL[] {
				LicenseDialog.class.getClassLoader().getResource("license/index.html"),
				LicenseDialog.resolveThirdPartyLicenseUrl()}) {
			SwingUtilities.invokeAndWait(() -> {
				JEditorPane pane = LicenseDialog.createEditorPane(page);
				String expected = readBody(page);
				String shown = documentText(pane);
				assertEquals(expected.substring(expected.length() - 40), shown.substring(Math.max(0, shown.length() - 40)),
					"the page must be loaded to its last line before the pane is used: " + page);
			});
		}
	}

	private static String documentText(JEditorPane pane) {
		try {
			return pane.getDocument().getText(0, pane.getDocument().getLength()).replace('\u00a0', ' ').replaceAll("\\s+", "");
		} catch (javax.swing.text.BadLocationException invalid) {
			throw new AssertionError(invalid);
		}
	}

	private static String readBody(URL page) {
		try (var in = page.openStream()) {
			String html = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			return html.substring(html.toLowerCase(java.util.Locale.ROOT).indexOf("<body")).replaceAll("<[^>]*>", "")
				.replace("&copy;", "©").replace("&amp;", "&").replace("&nbsp;", " ").replaceAll("\\s+", "");
		} catch (java.io.IOException unreadable) {
			throw new java.io.UncheckedIOException(unreadable);
		}
	}
}
