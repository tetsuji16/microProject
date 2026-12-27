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
package com.microproject.ui.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

class UiInputArchitectureTest {
	/**
	 * Every owner the inventory must keep naming. Removing one from the document
	 * silently drops that surface from the audit, so the set is pinned here.
	 */
	private static final List<String> DOCUMENTED_INPUT_OWNERS = List.of(
		"input/PopupTriggerController.java",
		"frame/DocumentShortcuts.java",
		"ribbon/ModernRibbonPanel.java",
		"dialog/AbstractDialog.java",
		"util/PopupDialogSupport.java",
		"view/spreadsheet/SpreadSheet.java",
		"view/spreadsheet/common/CommonSpreadSheet.java",
		"view/spreadsheet/common/SpreadSheetRowHeader.java",
		"view/spreadsheet/common/SpreadSheetCorner.java",
		"view/spreadsheet/selection/event/HeaderMouseListener.java",
		"view/spreadsheet/editor/DateEditor.java",
		"view/chart/ChartCorner.java",
		"view/graph/GraphInteractor.java",
		"view/gantt/GanttInteractor.java",
		"view/views/synchro/ScrollPaneSynchronizer.java");

	@Test
	void spreadsheetPackageDoesNotContainAnIndependentKeyboardInputSandbox() throws Exception {
		Path sourceRoot = findProjectRoot().resolve(
			"modules/microproject_ui/src/main/java/com/microproject/ui/view/spreadsheet");
		try (var files = Files.walk(sourceRoot)) {
			assertFalse(files.anyMatch(path -> path.getFileName().toString().equals("SpreadsheetImeSandbox.java")),
				"Production spreadsheet input must use the document shortcut and editor paths, not an isolated sandbox");
		}
	}


	/** #414: shortcuts resolve through the root-pane InputMap; no production KeyListener may dispatch commands. */
	@Test
	void productionUiHasNoKeyListenerInputPath() throws Exception {
		assertEquals(List.of(), sourcesMatching("\\b(addKeyListener|KeyAdapter|implements\\s+KeyListener)\\b"),
			"use InputMap/ActionMap (DocumentShortcuts or editor-local bindings) instead of a KeyListener");
	}

	/** #414: one wheel owner per synchronized view, with symmetric registration in ScrollPaneSynchronizer. */
	@Test
	void mouseWheelListenersAreOwnedOnlyByTheScrollPaneSynchronizer() throws Exception {
		assertEquals(List.of("view/views/synchro/ScrollPaneSynchronizer.java"),
			sourcesMatching("\\baddMouseWheelListener\\s*\\("),
			"a second wheel path would double-handle Ctrl/Shift/plain wheel events");
	}

	/** #414: GlobalPreferences outlive documents and dialogs, so every registration must be undone by its owner. */
	@Test
	void everyGlobalPreferencesListenerRegistrationHasAMatchingRemoval() throws Exception {
		List<String> adds = sourcesMatching(Pattern.quote("getPreferences().addObjectListener("));
		List<String> removes = sourcesMatching(Pattern.quote("getPreferences().removeObjectListener("));
		assertEquals(adds, removes, "a class that registers on GlobalPreferences must also unregister on cleanup/dispose");
	}

	/**
	 * #414 / Windows-Office dialog rule: Enter presses the primary command. AbstractDialog does this centrally;
	 * FlatLafDialog boxes declare a default button. CalendarViewDialogBox has only navigation buttons, so Escape
	 * closes it and Enter is left to the focused control.
	 */
	@Test
	void everyFlatLafDialogBoxDeclaresItsEnterDefaultButton() throws Exception {
		List<String> dialogs = new ArrayList<>(sourcesMatching(Pattern.quote("extends FlatLafDialog")));
		dialogs.remove("dialog/CalendarViewDialogBox.java");
		dialogs.remove("dialog/AbstractDialog.java"); // binds Enter to the focused button or onOk itself
		List<String> withDefault = sourcesMatching(Pattern.quote("getRootPane().setDefaultButton("));
		assertEquals(List.of(), dialogs.stream().filter(path -> !withDefault.contains(path)).toList(),
			"FlatLafDialog boxes without a default button for Enter");
	}

	/**
	 * #414: each data surface keeps the mouse-listener count that was reviewed here.
	 * A second registration on the same surface makes dispatch order decide which
	 * handler wins, which is how the task table and Gantt bugs were reintroduced
	 * before. The count is per file, so a surface with two reviewed gesture families
	 * (the column header popup and the column-resize tracker) is recorded as 2.
	 */
	@Test
	void everyDataSurfaceKeepsItsReviewedMouseListenerCount() throws Exception {
		Map<String, String> expected = new LinkedHashMap<>();
		// The sheet body handles press/release/click/drag by overriding
		// processMouseEvent, so the only listeners here are the column-header ones.
		expected.put("view/spreadsheet/SpreadSheet.java", "add=2 motion=0");
		expected.put("view/spreadsheet/common/SpreadSheetRowHeader.java", "add=1 motion=1");
		expected.put("view/spreadsheet/common/SpreadSheetCorner.java", "add=0 motion=0");
		expected.put("view/spreadsheet/common/GradientCorner.java", "add=1 motion=0");
		expected.put("view/chart/ChartCorner.java", "add=0 motion=0");
		expected.put("view/graph/GraphInteractor.java", "add=1 motion=1");
		expected.put("view/gantt/GanttInteractor.java", "add=0 motion=0");
		List<String> actual = new ArrayList<>();
		for (String surface : expected.keySet())
			actual.add(surface + " add=" + countOccurrences(surface, "\\baddMouseListener\\s*\\(")
				+ " motion=" + countOccurrences(surface, "\\baddMouseMotionListener\\s*\\("));
		assertEquals(expected.entrySet().stream().map(entry -> entry.getKey() + " " + entry.getValue()).toList(),
			actual, "a data surface gained or lost a mouse gesture owner; update docs/ui-input-routes.md");
	}

	/**
	 * #414: every spreadsheet popup surface — sheet body, row header, column header and
	 * both corners — detects the popup with the shared PopupTriggerController on press
	 * and release. A press-only right-button test misses release-triggering platforms
	 * and macOS Ctrl+click; a surface that keeps its own test is how the duplicate
	 * route grew back. GanttInteractor/GraphInteractor are the documented exception:
	 * they keep a gesture-start test that selects the bar before the shared dispatch.
	 */
	@Test
	void everyPopupSurfaceUsesTheSharedPopupTriggerController() throws Exception {
		for (String corner : List.of("view/spreadsheet/common/SpreadSheetCorner.java", "view/chart/ChartCorner.java")) {
			String source = readUiSource(corner);
			assertEquals(1, countOccurrences(corner, "\\binstallCornerMouseActions\\s*\\("), corner);
			assertFalse(source.contains("addMouseListener") || source.contains("isRightMouseButton"), corner);
		}
		for (String surface : List.of("view/spreadsheet/SpreadSheet.java",
				"view/spreadsheet/common/SpreadSheetRowHeader.java",
				"view/spreadsheet/selection/event/HeaderMouseListener.java",
				"view/spreadsheet/common/GradientCorner.java")) {
			String source = readUiSource(surface);
			assertTrue(source.contains("new PopupTriggerController()"),
				surface + " must own a shared popup-trigger controller");
			assertTrue(source.contains(".mousePressed(e)"),
				surface + " must ask the shared controller whether the press triggers the popup");
			assertTrue(source.contains(".mouseReleased(e)"),
				surface + " must also ask the shared controller on release");
			assertTrue(source.contains("PopupTriggerController.ReleaseOutcome.SHOW"),
				surface + " must act on the controller's SHOW outcome rather than on its own test");
			assertFalse(source.contains("isRightMouseButton"),
				surface + " must not gate the popup on the right button; that misses Ctrl+click");
		}
	}

	/** #414: the inventory is only useful while every owner it names still exists and is still named. */
	@Test
	void documentedInputRouteOwnersExist() throws Exception {
		Path root = findProjectRoot();
		String doc = Files.readString(root.resolve("docs/ui-input-routes.md"));
		Matcher matcher = Pattern.compile("`([^`]+\\.java)`").matcher(doc);
		Set<String> named = new LinkedHashSet<>();
		List<String> missing = new ArrayList<>();
		while (matcher.find()) {
			named.add(matcher.group(1));
			if (!Files.isRegularFile(uiSourceRoot(root).resolve(matcher.group(1))))
				missing.add(matcher.group(1));
		}
		assertEquals(List.of(), missing, "docs/ui-input-routes.md names a class that no longer exists");
		assertTrue(named.containsAll(DOCUMENTED_INPUT_OWNERS),
			"docs/ui-input-routes.md dropped an owner: " + difference(DOCUMENTED_INPUT_OWNERS, named));
	}

	/**
	 * #414: Escape and F1 are declared once, in AbstractDialog, and routed through
	 * the shared PopupDialogSupport binder rather than bound locally.
	 */
	@Test
	void dialogEscapeAndHelpAreDeclaredOnlyInAbstractDialog() throws Exception {
		assertEquals(List.of("dialog/AbstractDialog.java"), sourcesMatchingUnder("dialog", "VK_ESCAPE|VK_F1"),
			"a dialog that binds Escape or F1 locally would shadow the shared root-pane binding");
		String source = readUiSource("dialog/AbstractDialog.java");
		for (String stroke : List.of("escapeStroke", "enterStroke", "f1Stroke"))
			assertTrue(source.contains("PopupDialogSupport.bindRootPaneAction(rootPane, " + stroke),
				"AbstractDialog must bind " + stroke + " through the shared PopupDialogSupport binder");
	}

	/**
	 * #414: the Gantt press test looks like a redundant right-button check next to the
	 * shared controller, and removing it would regress platforms that trigger the popup
	 * on release: nothing would select the bar before the menu opened. It must keep
	 * selecting on press and must not dispatch the popup itself.
	 */
	@Test
	void ganttPopupGestureSelectsOnPressAndLeavesDispatchToTheSharedController() throws Exception {
		String source = readUiSource("view/gantt/GanttInteractor.java");
		assertTrue(source.contains("SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger()"),
			"GanttInteractor.mousePressed must keep the context-menu gesture test on press");
		assertFalse(source.contains("showPopup("),
			"GanttInteractor must leave the single popup dispatch to GraphInteractor's PopupTriggerController");
		int branch = source.indexOf("SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger()");
		int select = source.indexOf("select(e.getX(), e.getY());", branch);
		int delegate = source.indexOf("super.mousePressed(e);", branch);
		assertTrue(select > branch && delegate > select,
			"the gesture branch must select the bar before delegating the press");
	}

	private static List<String> sourcesMatchingUnder(String relativeDir, String regex) throws Exception {
		Pattern pattern = Pattern.compile(regex);
		Path sourceRoot = uiSourceRoot(findProjectRoot());
		try (var files = Files.walk(sourceRoot.resolve(relativeDir))) {
			List<String> matches = new ArrayList<>();
			for (Path path : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
				if (pattern.matcher(Files.readString(path)).find())
					matches.add(sourceRoot.relativize(path).toString().replace('\\', '/'));
			}
			return matches;
		}
	}

	private static List<String> difference(List<String> required, Set<String> present) {
		return required.stream().filter(owner -> !present.contains(owner)).toList();
	}

	private static int countOccurrences(String relativePath, String regex) throws Exception {
		Matcher matcher = Pattern.compile(regex).matcher(readUiSource(relativePath));
		int count = 0;
		while (matcher.find())
			count++;
		return count;
	}

	private static String readUiSource(String relativePath) throws Exception {
		return Files.readString(uiSourceRoot(findProjectRoot()).resolve(relativePath));
	}

	private static Path uiSourceRoot(Path projectRoot) {
		return projectRoot.resolve("modules/microproject_ui/src/main/java/com/microproject/ui");
	}

	private static List<String> sourcesMatching(String regex) throws Exception {
		Pattern pattern = Pattern.compile(regex);
		Path sourceRoot = findProjectRoot().resolve("modules/microproject_ui/src/main/java/com/microproject/ui");
		try (var files = Files.walk(sourceRoot)) {
			List<String> matches = new ArrayList<>();
			for (Path path : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
				if (pattern.matcher(Files.readString(path)).find())
					matches.add(sourceRoot.relativize(path).toString().replace('\\', '/'));
			}
			return matches;
		}
	}
	private static Path findProjectRoot() throws java.io.IOException {
		for (Path current = Path.of("").toAbsolutePath(); current != null; current = current.getParent()) {
			if (Files.isDirectory(current.resolve("modules/microproject_ui")))
				return current;
		}
		throw new java.io.IOException("Project root was not found");
	}
}
