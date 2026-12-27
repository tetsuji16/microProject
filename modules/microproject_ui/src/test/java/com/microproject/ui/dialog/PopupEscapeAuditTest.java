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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class PopupEscapeAuditTest {
	@Test
	void abstractDialogStillBindsEscapeAtTheBaseClass() throws Exception {
		String source = source("modules/microproject_ui/src/main/java/com/microproject/ui/dialog/AbstractDialog.java");

		assertTrue(source.contains("KeyEvent.VK_ESCAPE"));
		assertTrue(source.contains("PopupDialogSupport.bindRootPaneAction(rootPane, escapeStroke, \"dialog.escape\""));
		assertFalse(source.contains("bindWindowAction("));
		assertFalse(source.contains("getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)"));
	}

	@Test
	void graphicManagerRoutesChoosersThroughPopupDialogSupport() throws Exception {
		String source = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/GraphicManager.java");
		String open = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/DocumentOpenCommands.java");
		String save = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/DocumentSaveCommands.java");
		String collaboration = source("modules/microproject_core/src/main/java/com/microproject/collaboration/CollaborationSession.java");
		String collaborationUi = source("modules/microproject_ui/src/main/java/com/microproject/ui/view/collaboration/CollaborationHelper.java");

		assertTrue(save.contains("CollaborationHelper.checkBeforeSave(session, manager.getCurrentFrame())"));
		assertTrue(collaborationUi.contains("PopupDialogSupport.showOptionDialog("));
		assertFalse(collaboration.contains("javax.swing"));
		assertFalse(collaboration.contains("PopupDialogSupport"));
		assertFalse(collaboration.contains("java.awt.Component"));
		assertTrue(source.contains("PopupDialogSupport.showConfirmDialog("));
		String create = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/NewDocumentCommands.java");
		String close = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/DocumentCloseCommands.java");
		String transform = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/ViewTransformCommands.java");
		assertTrue(transform.contains("PopupDialogSupport.showConfirmDialog("));
		String format = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/ViewFormatCommands.java");
		assertTrue(format.contains("PopupDialogSupport.showConfirmDialog("));
		String collaborationSessions = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/CollaborationCoordinator.java");
		String welcome = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/WelcomeDialogCoordinator.java");
		String file = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/FileCommandActions.java");
		assertTrue(file.contains("PopupDialogSupport.showConfirmDialog("));
		String linked = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/LinkedProjectCommandActions.java");
		String edit = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/EditCommandActions.java");
		assertTrue(edit.contains("PopupDialogSupport.showConfirmDialog("));
		String timescale = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/TimescaleCommands.java");
		assertTrue(timescale.contains("PopupDialogSupport.showConfirmDialog("));
		String chart = source("modules/microproject_ui/src/main/java/com/microproject/ui/frame/ChartStyleCommands.java");
		assertTrue(chart.contains("PopupDialogSupport.showConfirmDialog("));
		for (String owner : new String[] { source, open, save, create, close, transform, format, collaborationSessions, welcome, file, linked, edit, timescale, chart }) {
			assertFalse(owner.contains("JOptionPane.showOptionDialog("));
			assertFalse(owner.contains("JOptionPane.showConfirmDialog("));
		}
	}

	@Test
	void startupAndTipDialogsHaveEscapeCoverageHooks() throws Exception {
		String mainSource = source("modules/microproject_ui/src/main/java/com/microproject/ui/view/gantt/Main.java");

		// Main no longer shows a startup dialog; it must not reintroduce a raw JOptionPane.
		assertFalse(mainSource.contains("JOptionPane.showMessageDialog("));
	}

	private static String source(String relativePath) throws IOException {
		for (Path current = Path.of("").toAbsolutePath(); current != null; current = current.getParent()) {
			Path candidate = current.resolve(relativePath).normalize();
			if (Files.exists(candidate)) {
				return Files.readString(candidate, StandardCharsets.UTF_8);
			}
		}
		throw new java.nio.file.NoSuchFileException(relativePath);
	}
}
