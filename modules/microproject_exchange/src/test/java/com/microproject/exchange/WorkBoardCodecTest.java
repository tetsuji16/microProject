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
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.WorkBoard;
import com.microproject.model.task.WorkBoard.Item;
import com.microproject.model.task.WorkBoard.Kind;
import com.microproject.testsupport.OpenedProjectContext;

class WorkBoardCodecTest {
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;

	@Test
	void rejectsPartialRecordsAndDuplicateIds() throws IOException {
		var items = Arrays.stream(Kind.values()).map(k -> new Item(k, k.name(), "1", "", "作業")).toList();
		var bytes = WorkBoardCodec.encode(items);
		assertEquals(items, WorkBoardCodec.decode(bytes));
		assertThrows(IOException.class, () -> WorkBoardCodec.decode(Arrays.copyOf(bytes, bytes.length - 1)));
		assertThrows(IOException.class, () -> WorkBoardCodec.decode(Arrays.copyOf(bytes, bytes.length + 1)));
		assertThrows(IllegalArgumentException.class, () -> new WorkBoard().replace(List.of(items.get(0), items.get(0))));
	}

	@Test
	void savesOldFixtureUnderNewNameAndRestoresOrderedBoard() throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(Path.of("testdata", "save-output-3286-input.mpo").toAbsolutePath().toString());
		reader.importFile();
		var project = opened.open(reader.getProject());
		var board = project.getOrCreateTransientDocumentState(WorkBoard.class, WorkBoard::new);
		assertTrue(board.snapshot().isEmpty());
		var expected = List.of(new Item(Kind.COLUMN, "c", "", "", "進行中"),
				new Item(Kind.CARD, "a", "1", "c", ""), new Item(Kind.CHECK, "b", "1", "a", "確認"));
		board.replace(expected);
		var writer = new MpoFileImporter();
		writer.setProject(project);
		Path saved = dir.resolve("別名.mpo");
		writer.setFileName(saved.toString());
		writer.exportFile();
		var next = new MpoFileImporter();
		next.setProjectFactory(ProjectFactory.getInstance());
		next.setFileName(saved.toString());
		next.importFile();
		assertEquals(expected, next.getProject().findTransientDocumentState(WorkBoard.class).snapshot());
	}
}
