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

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.session.LocalSession;

class ApplicationBoundaryTest {
	@Test
	void recoveryWritesMpoAndReadsBothGenerationsWithoutBindingTheSnapshot() {
		Path snapshot = Path.of("backup.mpo");
		var save = ProjectDocumentWorkflow.prepareRecoverySave(snapshot);
		assertTrue(save.isLocal());
		assertTrue(save.isSaveAs());
		assertTrue(save.isRecoverySnapshot());
		assertEquals(snapshot.toString(), save.getFileName());
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, save.getImporter());
		var load = ProjectLoadWorkflow.prepareRecoveryLoad(snapshot, "user");
		assertFalse(load.shouldBindOpenedFileIdentity());
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, load.getImporter());
		var legacy = ProjectLoadWorkflow.prepareRecoveryLoad(Path.of("backup.pod"), "user");
		assertFalse(legacy.shouldBindOpenedFileIdentity());
		assertEquals(LocalSession.LOCAL_PROJECT_IMPORTER, legacy.getImporter());
		assertTrue(ProjectLoadWorkflow.prepareLoadOptions("regular.mpo", "user").shouldBindOpenedFileIdentity());
	}

	@Test
	void csvReplacesExistingContentsAndPropagatesWriterFailure(@TempDir Path dir) throws IOException {
		Path target = Files.writeString(dir.resolve("report.csv"), "old data");
		ReportExportWorkflow.exportCsv(target, 65, (value, out) -> out.write(value));
		assertEquals("A", Files.readString(target));
		IOException error = new IOException("write failed");
		assertSame(error, assertThrows(IOException.class, () ->
			ReportExportWorkflow.exportCsv(target, 66, (value, out) -> { throw error; })));
		Files.delete(target);
	}
}
