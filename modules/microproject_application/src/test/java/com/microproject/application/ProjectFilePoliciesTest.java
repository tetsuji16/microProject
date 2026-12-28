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
package com.microproject.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.session.LoadOptions;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;

class ProjectFilePoliciesTest {
	@Test
	void resolvesImporterForNativeAndExchangeLoad() {
		assertEquals(LocalSession.LOCAL_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter("plan.pod"));
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter("plan.mpo"));
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter("plan.xml"));
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter("plan.xlsx"));
		assertEquals(LocalSession.LOCAL_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter("plan.POD"));
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter("plan.MPO"));
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter("plan.unknown"));
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter(null));
	}

	@Test
	void resolvesMicrosoftImporterForExternalFiles() {
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, ProjectFilePolicies.resolveLoadImporter("plan.mpp"));
		assertFalse(ProjectFilePolicies.isPodFile("plan.mpp"));
		assertTrue(ProjectFilePolicies.isPodFile("plan.pod"));
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, ProjectFilePolicies.resolveSaveImporter("plan.mpo"));
		assertThrows(IllegalArgumentException.class, () -> ProjectFilePolicies.resolveSaveImporter("plan.pod"));
	}

	@Test
	void importOnlySourcesRequireSaveAsAndDefaultToMpo() {
		assertTrue(ProjectFilePolicies.requiresSaveAs("plan.mpp"));
		assertTrue(ProjectFilePolicies.requiresSaveAs("plan.mpx"));
		assertEquals("plan.mpo", ProjectFilePolicies.defaultSaveAsFileName("plan.mpp"));
		assertEquals("plan.mpo", ProjectFilePolicies.defaultSaveAsFileName("plan.pod"));
		assertEquals("plan.mpo", ProjectFilePolicies.defaultSaveAsFileName("plan.xml"));
		assertEquals("plan.mpo", ProjectFilePolicies.defaultSaveAsFileName("plan.xlsx"));
		assertFalse(ProjectFilePolicies.requiresSaveAs("plan.mpo"));
		assertFalse(ProjectFilePolicies.requiresSaveAs("plan.xml"));
		assertTrue(ProjectFilePolicies.requiresSaveAs("plan.pod"));
		assertTrue(ProjectFilePolicies.requiresSaveAs("plan.xlsx"), "an Excel workbook is an export target, not the document file");
	}

	@Test
	void configuresLoadAndSaveOptions() {
		LoadOptions loadOptions = new LoadOptions();
		ProjectFilePolicies.configureLoadOptions(loadOptions, "plan.pod");
		assertEquals("plan.pod", loadOptions.getFileName());
		assertEquals(LocalSession.LOCAL_PROJECT_IMPORTER, loadOptions.getImporter());

		SaveOptions saveOptions = new SaveOptions();
		ProjectFilePolicies.configureSaveOptions(saveOptions, "plan.mpp");
		assertEquals("plan.mpp", saveOptions.getFileName());
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, saveOptions.getImporter());
		assertTrue(saveOptions.isExportOnly());
		assertThrows(IllegalArgumentException.class,
			() -> ProjectFilePolicies.configureSaveOptions(new SaveOptions(), "plan.pod"));
	}
}
