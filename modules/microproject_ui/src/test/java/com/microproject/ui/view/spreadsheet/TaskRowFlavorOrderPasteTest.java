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
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferHandler;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Internal task rows are recognised by their own flavor, wherever it is advertised (#4039). */
class TaskRowFlavorOrderPasteTest {
	@Test
	void textFirstRowsPasteAsRowsAndRepeat() throws Exception {
		Project source = project("Copied"), destination = project("Target");
		NormalTask target = find(destination, "Target");
		Node targetNode = destination.getTaskModel().search(target);
		SwingUtilities.invokeAndWait(() -> {
			Transferable rows = textFirst(copyFirstRow(source));
			SpreadSheet sheet = sheet(destination);
			for (int i = 0; i < 2; i++) {
				selectName(sheet, "Target");
				assertTrue(handler(sheet).importData(sheet, rows));
			}
		});
		assertEquals(List.of("Copied", "Copied", "Target"), names(destination));
		assertSame(target, find(destination, "Target"));
		assertSame(targetNode, destination.getTaskModel().search(target));
	}

	@Test
	void textFirstRowsKeepHierarchyUndoRedoAndReload(@TempDir Path directory) throws Exception {
		Project source = project("Parent", "Child"), destination = project("Target");
		NodeModel sourceModel = source.getTaskModel();
		sourceModel.getHierarchy().indent(new ArrayList<>(List.of(sourceModel.search(find(source, "Child")))), 1,
			sourceModel, NodeModel.NORMAL);
		assertEquals(Map.of("Parent", "", "Child", "Parent"), parents(source));
		destination.getUndoController().clear();
		SwingUtilities.invokeAndWait(() -> {
			Transferable rows = textFirst(copyFirstRow(source));
			SpreadSheet sheet = sheet(destination);
			selectName(sheet, "Target");
			assertTrue(handler(sheet).importData(sheet, rows));
			Map<String, String> pasted = Map.of("Parent", "", "Child", "Parent", "Target", "");
			assertEquals(pasted, parents(destination));
			destination.getUndoController().undo();
			assertEquals(Map.of("Target", ""), parents(destination));
			destination.getUndoController().redo();
			assertEquals(pasted, parents(destination));
		});
		Path file = directory.resolve("rows.mpo");
		try (var out = Files.newOutputStream(file)) {
			assertTrue(new MpoFileImporter().saveProject(destination, out));
		}
		try (var in = Files.newInputStream(file)) {
			assertEquals(Map.of("Parent", "", "Child", "Parent", "Target", ""),
				parents(new MpoFileImporter().loadProject(in)));
		}
	}

	@Test
	void otherJvmLocalFlavorIsNotTaskRows() throws Exception {
		assertPastesText(localFlavor(String.class), "Local");
	}

	@Test
	void foreignVectorFallsBackToText() throws Exception {
		assertPastesText(localFlavor(Vector.class), new Vector<>(List.of("Local")));
	}

	@Test
	void foreignVectorWithoutTextIsRefused() throws Exception {
		Project destination = project("Target");
		destination.getUndoController().clear();
		SwingUtilities.invokeAndWait(() -> {
			Transferable foreign = transferable(Map.of(localFlavor(Vector.class), new Vector<>(List.of("Local"))));
			SpreadSheet sheet = sheet(destination);
			selectName(sheet, "Target");
			assertFalse(handler(sheet).importData(sheet, foreign));
		});
		assertEquals(List.of("Target"), names(destination));
		assertFalse(destination.getUndoController().canUndo());
	}

	@Test
	void insertPasteTreatsForeignVectorAsText() throws Exception {
		Project destination = project("Target");
		SwingUtilities.invokeAndWait(() -> {
			var values = new LinkedHashMap<DataFlavor, Object>();
			values.put(localFlavor(Vector.class), new Vector<>(List.of("Local")));
			values.put(DataFlavor.stringFlavor, "Typed");
			SpreadSheet sheet = sheet(destination);
			selectName(sheet, "Target");
			assertTrue(sheet.pasteInsertedClipboardContents(transferable(values)));
		});
		assertEquals(List.of("Typed", "Target"), names(destination));
	}

	@Test
	void plainTsvStillPastesAsText() throws Exception {
		Project destination = project("Target");
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = sheet(destination);
			selectName(sheet, "Target");
			assertTrue(handler(sheet).importData(sheet, transferable(Map.of(DataFlavor.stringFlavor, "Typed\n"))));
		});
		assertEquals(List.of("Typed"), names(destination));
	}

	@Test
	void emptyTaskNamePasteNeverSilentlyReplacesAnOutlineWithFlatText() throws Exception {
		for (String rich : List.of("<ul><li>Parent<ul><li>Child</li></ul></li></ul>",
				"<ul><li>Parent</li><li>Child</li></ul>", "<ul class='styled'><li>Parent</li></ul>", "<ul><li>Parent")) {
			var destination = project(); destination.markSaved(); var undo = destination.getUndoController(); undo.clear();
			try {
				SwingUtilities.invokeAndWait(() -> {
					var sheet = sheet(destination); selectFirstName(sheet);
					var text = new LinkedHashMap<DataFlavor,Object>();
					text.put(DataFlavor.stringFlavor,"Parent\nChild"); text.put(DataFlavor.fragmentHtmlFlavor,rich);
					var clipboard = transferable(text);
					long revision=destination.getMutationState().revision();
					assertFalse(sheet.pasteClipboardContents(clipboard));
					assertEquals(List.of(), names(destination)); assertFalse(destination.needsSaving());
					assertEquals(revision,destination.getMutationState().revision());
					assertFalse(undo.canUndo()); assertFalse(undo.canRedo());
					// Explicit value-only paste remains available for exactly the same clipboard.
					assertTrue(sheet.pasteClipboardAsValues(clipboard)); assertEquals(List.of("Parent","Child"),names(destination));
					assertEquals(Map.of("Parent","","Child",""),parents(destination));
				});
			} finally { destination.dispose(); }
		}
	}
	@Test
	void ordinaryTableOrLiteralListTextKeepsItsExistingTextRoute() throws Exception {
		for (String html : List.of("<table><tr><td><ul><li>cell</li></ul></td></tr></table>",
				"<p title='<ul>'>&lt;li&gt; is text</p>", "<!-- <li> --><p>normal text</p>", "<table><tr><td>"+"x".repeat((1<<20)+20)+"</td></tr></table>")) {
			var destination = project();
			try {
				SwingUtilities.invokeAndWait(() -> {
					var sheet=sheet(destination);selectFirstName(sheet);
					assertTrue(sheet.pasteClipboardContents(transferable(Map.of(DataFlavor.fragmentHtmlFlavor,html,DataFlavor.stringFlavor,"Cell"))));
					assertEquals(List.of("Cell"),names(destination));
				});
			} finally { destination.dispose(); }
		}
	}
	@Test
	void clipboardRejectionGivesAnExplicitValuesOnlyAlternativeInTheUserLanguage() {
		String before = java.util.Locale.getDefault().getLanguage();
		String expected = switch(before) {
			case "de" -> "Werte einfügen"; case "ja" -> "値の貼り付け"; default -> "Paste Values";
		};
		for (String key : List.of("Message.taskOutlineUnsupported","Message.taskOutlineDurationUnavailable")) {
			String message=com.microproject.i18n.Messages.getString(key);
			assertTrue(message.contains(expected),message);
		}
	}

	private static void selectFirstName(SpreadSheet sheet) {
		var model = (SpreadSheetModel)sheet.getModel();
		for (int col=0;col<sheet.getColumnCount();col++) if ("Field.name".equals(model.getFieldInViewColumn(col).getId())) {
			sheet.changeSelection(0,col,false,false);return;
		}
		fail("missing first Task Name cell");
	}

	private static void assertPastesText(DataFlavor local, Object localData) throws Exception {
		Project destination = project("Target");
		SwingUtilities.invokeAndWait(() -> {
			var values = new LinkedHashMap<DataFlavor, Object>();
			values.put(local, localData);
			values.put(DataFlavor.stringFlavor, "Typed");
			SpreadSheet sheet = sheet(destination);
			selectName(sheet, "Target");
			assertTrue(handler(sheet).importData(sheet, transferable(values)));
		});
		assertEquals(List.of("Typed"), names(destination));
	}

	private static Transferable copyFirstRow(Project source) {
		SpreadSheet sheet = sheet(source);
		sheet.selectRowAndAllColumns(0);
		var clipboard = new Clipboard("flavor-order");
		handler(sheet).exportToClipboard(sheet, clipboard, TransferHandler.COPY);
		return clipboard.getContents(null);
	}

	/** The same payloads, with the internal flavor advertised after the text flavors. */
	private static Transferable textFirst(Transferable original) {
		DataFlavor[] flavors = original.getTransferDataFlavors();
		assertEquals(3, flavors.length);
		DataFlavor[] reordered = { flavors[1], flavors[2], flavors[0] };
		return new Transferable() {
			public DataFlavor[] getTransferDataFlavors() {
				return reordered.clone();
			}
			public boolean isDataFlavorSupported(DataFlavor flavor) {
				return original.isDataFlavorSupported(flavor);
			}
			public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException, IOException {
				return original.getTransferData(flavor);
			}
		};
	}

	private static Transferable transferable(Map<DataFlavor, Object> values) {
		return new Transferable() {
			public DataFlavor[] getTransferDataFlavors() {
				return values.keySet().toArray(DataFlavor[]::new);
			}
			public boolean isDataFlavorSupported(DataFlavor flavor) {
				return Arrays.asList(getTransferDataFlavors()).contains(flavor);
			}
			public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
				if (!values.containsKey(flavor)) throw new UnsupportedFlavorException(flavor);
				return values.get(flavor);
			}
		};
	}

	private static DataFlavor localFlavor(Class<?> type) {
		return new DataFlavor(DataFlavor.javaJVMLocalObjectMimeType + ";class=" + type.getName(), null);
	}

	private static NodeListTransferHandler handler(SpreadSheet sheet) {
		return new NodeListTransferHandler(sheet);
	}

	private static Project project(String... names) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("flavor-order", undo), undo);
		project.initialize(false, false);
		for (String name : names) project.createScriptedTask().setName(name);
		return project;
	}

	private static NormalTask find(Project project, String name) {
		return (NormalTask) project.getTaskList().stream().filter(t -> name.equals(t.getName())).findFirst().orElseThrow();
	}

	private static SpreadSheet sheet(Project project) {
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "flavor-order", null);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry", true);
		return sheet;
	}

	private static void selectName(SpreadSheet sheet, String name) {
		var model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			if (!"Field.name".equals(model.getFieldInViewColumn(column).getId())) continue;
			for (int row = 0; row < sheet.getRowCount(); row++) {
				if (name.equals(sheet.getValueAt(row, column).toString().trim())) {
					sheet.changeSelection(row, column, false, false);
					return;
				}
			}
		}
		fail("no name cell for " + name);
	}

	private static List<String> names(Project project) {
		var result = new ArrayList<String>();
		var children = ((Node) project.getTaskModel().getHierarchy().getRoot()).children();
		while (children.hasMoreElements())
			if (((Node) children.nextElement()).getImpl() instanceof NormalTask task) result.add(task.getName());
		return result;
	}

	/** Task name to parent name ("" at top level), in outline order. */
	private static Map<String, String> parents(Project project) {
		var result = new LinkedHashMap<String, String>();
		collect((Node) project.getTaskModel().getHierarchy().getRoot(), "", result);
		return result;
	}

	private static void collect(Node parent, String parentName, Map<String, String> result) {
		for (Enumeration<?> e = parent.children(); e.hasMoreElements();) {
			Node child = (Node) e.nextElement();
			if (!(child.getImpl() instanceof NormalTask task)) continue;
			result.put(task.getName(), parentName);
			collect(child, task.getName(), result);
		}
	}
}
