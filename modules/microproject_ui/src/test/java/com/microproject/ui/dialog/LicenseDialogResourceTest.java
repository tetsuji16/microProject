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

import java.io.InputStream;
import java.io.StringReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import javax.swing.JEditorPane;
import javax.swing.UIManager;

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
}
