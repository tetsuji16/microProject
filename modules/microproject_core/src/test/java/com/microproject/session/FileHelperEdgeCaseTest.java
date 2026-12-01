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
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;

class FileHelperEdgeCaseTest {
	@Test
	void missingFileNameHasNoExtension() {
		assertNull(FileHelper.getFileExtension(null));
	}

	@Test
	void extensionMatchingIsLocaleIndependent() {
		assertEquals(FileHelper.MSP_FILE_TYPE, FileHelper.getFileType("PLAN.XLSX"));
	}

	@Test
	void mpoIsAnAllowedNativeFormat() {
		assertEquals("mpo", FileHelper.DEFAULT_FILE_EXTENSION);
		assertTrue(FileHelper.isMpoFile("plan.MPO"));
		assertTrue(FileHelper.isFileNameAllowed("plan.mpo", true));
		assertEquals(FileHelper.MPO_FILE_TYPE, FileHelper.getFileType("plan.mpo"));
		assertEquals("mpo", FileHelper.getFileExtension(FileHelper.MPO_FILE_TYPE));
	}

	@Test
	void podIsOpenableButImportOnlyAndMigratesToMpoForOrdinarySaves() {
		assertTrue(FileHelper.isFileNameAllowed("source.pod", false));
		assertFalse(FileHelper.isFileNameAllowed("source.pod", true));
		assertTrue(FileHelper.requiresSaveAs("source.pod"));
		assertTrue(FileHelper.isFileNameAllowed("source.mpo", true));
		assertTrue(FileHelper.isFileNameAllowed("source.xml", true));
		assertTrue(FileHelper.isFileNameAllowed("source.xlsx", true));
		assertTrue(FileHelper.requiresSaveAs("source.mpp"));
		assertTrue(FileHelper.requiresSaveAs("source.mpx"));
		assertTrue(FileHelper.requiresSaveAs("source.xlsx"));
		assertFalse(FileHelper.requiresSaveAs("source.xml"));
		assertFalse(FileHelper.requiresSaveAs("source.mpo"));
		assertEquals("source.mpo", FileHelper.defaultNativeSaveAsFileName("source.mpp", false));
		assertEquals("source.mpo", FileHelper.defaultNativeSaveAsFileName("source.pod", true));
		assertEquals("source.mpo", FileHelper.defaultNativeSaveAsFileName("source.pod", false));
		assertEquals("report.mpo", FileHelper.defaultNativeSaveAsFileName("report.xlsx", true));
		assertEquals("plan.mpo", FileHelper.defaultNativeSaveAsFileName("plan.xml", true));
		assertEquals("plan.mpo", FileHelper.defaultNativeSaveAsFileName("plan.mpx", true));
		assertEquals("plan.mpo", FileHelper.defaultNativeSaveAsFileName("plan.mpo", true));
	}

	@Test
	void deprecatedFormatRecoveryGuidanceUsesMpoInsteadOfPod() {
		String message = Messages.getString("Message.ImportOldFormatError").toLowerCase(Locale.ROOT);
		assertTrue(message.contains("mpo"));
		assertFalse(message.contains("pod format"));
	}

	@Test
	void extensionDefaultAppliesWhenNameHasNoUsableExtension() {
		assertEquals("mpp", FileHelper.getFileExtension("a.MPP", "xml"));
		assertEquals("xml", FileHelper.getFileExtension("a", "xml"));
		assertEquals("xml", FileHelper.getFileExtension("a.", "xml"));
		assertEquals("xml", FileHelper.getFileExtension(null, "xml"));
	}

	@Test
	void dotsInFolderNamesAreNotTreatedAsExtensions() {
		assertNull(FileHelper.getFileExtension("C:\\work\\v1.2\\plan"));
		assertNull(FileHelper.getFileExtension("/work/v1.2/plan"));
		assertEquals("C:\\work\\v1.2\\plan.mpo", FileHelper.changeFileExtension("C:\\work\\v1.2\\plan", "mpo"));
		assertEquals("/work/v1.2/plan.mpo", FileHelper.changeFileExtension("/work/v1.2/plan", "mpo"));
		assertEquals("C:\\work\\v1.2\\plan.mpo", FileHelper.changeFileExtension("C:\\work\\v1.2\\plan.pod", "mpo"));
		assertEquals("pod", FileHelper.getFileExtension("C:\\work\\v1.2\\plan.pod"));
	}
}
