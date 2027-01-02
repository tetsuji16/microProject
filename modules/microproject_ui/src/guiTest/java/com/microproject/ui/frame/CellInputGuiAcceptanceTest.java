/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.GuiTimeoutDiagnostics;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/** What a user has typed in a cell or a dialog is what gets saved, and the keys that end an entry move on. */
class CellInputGuiAcceptanceTest {

	@Test
	void savingDuringACellEditWritesTheShownEntry(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Path file = folder.resolve("cell-input.mpo");
		Project project = project();
		project.setFileName(file.toString());
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			int name = column(sheet, "Field.name");
			editCell(robot, sheet, 1, name);
			type(robot, KeyEvent.VK_B);
			type(robot, KeyEvent.VK_ENTER);
			editCell(robot, sheet, 0, name);
			type(robot, KeyEvent.VK_A);
			chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_S);
			awaitSaved(app, project, file);

			assertEquals("a", firstTask(project).getName(), "the shown entry was not committed by the save");
			try (var in = Files.newInputStream(file)) {
				var names = new MpoFileImporter().loadProject(in).getTasks().stream()
					.map(task -> ((Task) task).getName()).toList();
				assertEquals(true, names.containsAll(java.util.List.of("a", "b")), "the saved file has " + names);
			}
			editCell(robot, sheet, 0, name);
			inputMethod(focusedText(), "\u4fdd\u5b58", 2);
			chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_S);
			GuiAcceptanceSupport.await(() -> "\u4fdd\u5b58".equals(firstTask(project).getName()),
				"Ctrl+S did not commit the Japanese entry");
			awaitSaved(app, project, file);
			try (var in = Files.newInputStream(file)) {
				var names = new MpoFileImporter().loadProject(in).getTasks().stream()
					.map(task -> ((Task) task).getName()).toList();
				assertEquals(true, names.containsAll(java.util.List.of("\u4fdd\u5b58", "b")), "the saved file has " + names);
			}
		}
	}

	@Test
	void theSaveButtonWritesConfirmedInputMethodTextAndWaitsForUnconfirmedText(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Path file = folder.resolve("cell-input-ime.mpo");
		Project project = project();
		project.setFileName(file.toString());
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			// Begin with an actual clean saved document. The open editor, not an unrelated
			// dirty flag, must enable the Save command.
			assertTrue(onEdt(() -> { project.setDirty(true); return app.manager().saveLocalProject(false); }));
			awaitSaved(app, project, file);
			byte[] originalBytes = Files.readAllBytes(file);
			boolean couldUndo = onEdt(() -> project.getUndoController().canUndo());
			boolean couldRedo = onEdt(() -> project.getUndoController().canRedo());
			assertFalse(onEdt(() -> saveButton(app).isEnabled()), "clean document unexpectedly offers Save");
			int name = column(sheet, "Field.name");
			editCell(robot, sheet, 0, name);
			JTextComponent editor = onEdt(() -> (JTextComponent) java.awt.KeyboardFocusManager
				.getCurrentKeyboardFocusManager().getFocusOwner());
			inputMethod(editor, "\u307b\u305e\u3093", 0);
			clickSaveButton(app);
			awaitSaveIdle(app);
			assertArrayEquals(originalBytes, Files.readAllBytes(file), "unconfirmed input changed the saved file");
			assertEquals("Original", firstTask(project).getName(), "unconfirmed input reached the model");
			assertFalse(onEdt(project::needsSaving), "unconfirmed input marked the model dirty");
			assertEquals(couldUndo, onEdt(() -> project.getUndoController().canUndo()), "preedit created an Undo change");
			assertEquals(couldRedo, onEdt(() -> project.getUndoController().canRedo()), "preedit changed Redo history");
			awaitEditing(sheet, 0, name, "the composing editor was closed");

			inputMethod(editor, "\u4fdd\u5b58", 2);
			clickSaveButton(app);
			awaitSaved(app, project, file);
			assertEquals("\u4fdd\u5b58", firstTask(project).getName());
			assertFalse(onEdt(sheet::isEditing), "successful save left the entry open");
			try (var in = Files.newInputStream(file)) {
				assertEquals("\u4fdd\u5b58", firstTask(new MpoFileImporter().loadProject(in)).getName());
			}
			assertTrue(onEdt(() -> project.getUndoController().canUndo()), "save lost the entry's Undo");
			onEdt(() -> { project.getUndoController().undo(); return null; });
			assertEquals("Original", firstTask(project).getName());
			onEdt(() -> { project.getUndoController().redo(); return null; });
			assertEquals("\u4fdd\u5b58", firstTask(project).getName());
		}
	}

	@Test
	void tabAndShiftTabCommitTheEntryAndEditTheNeighbouringCell() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			int name = column(sheet, "Field.name");
			editCell(robot, sheet, 0, name);
			type(robot, KeyEvent.VK_A);
			type(robot, KeyEvent.VK_TAB);
			int next = nextEditable(sheet, 0, name, 1);
			awaitEditing(sheet, 0, next, "Tab did not edit the next cell");
			assertEquals("a", firstTask(project).getName(), "Tab did not commit the entry");

			chord(robot, KeyEvent.VK_SHIFT, KeyEvent.VK_TAB);
			awaitEditing(sheet, 0, name, "Shift+Tab did not edit the previous cell");
			assertEquals("a", firstTask(project).getName(), "moving on without typing must keep the value");
			type(robot, KeyEvent.VK_ESCAPE);
		}
	}

	@Test
	void taskInformationKeepsUnconfirmedInputMethodTextOutOfTheTask(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		Path file = folder.resolve("cell-input-dialog.mpo");
		project.setFileName(file.toString());
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			assertTrue(onEdt(() -> { project.setDirty(true); return app.manager().saveLocalProject(false); }));
			awaitSaved(app, project, file);
			onEdt(() -> { project.getUndoController().discardAllEdits(); return null; });
			long revision = onEdt(() -> project.getMutationState().revision());
			SpreadSheet sheet = sheet(app);
			Dialog dialog = openInformation(app, sheet, column(sheet, "Field.name"));
			JTextComponent name = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast)
				.filter(text -> text.isShowing() && "Original".equals(text.getText())).findFirst().orElseThrow());
			click(robot, name);
			inputMethod(name, "\u307b\u305e\u3093", 0);
			assertEquals("\u307b\u305e\u3093", onEdt(name::getText));
			// Deliver ordinary production refresh and selection events during composition.
			// The original owner remains the only target of the eventual confirmation.
			var fields = (com.microproject.ui.dialog.FieldDialog) dialog;
			onEdt(() -> {
				var event = com.microproject.document.ObjectEvent.getInstance(this, firstTask(project),
					com.microproject.document.ObjectEvent.UPDATE, null);
				fields.objectChanged(event);
				var model = (SpreadSheetModel) sheet.getModel();
				var second = java.util.stream.IntStream.range(0, sheet.getRowCount())
					.mapToObj(model::getNodeForDisplayRow)
					.filter(node -> node != null && node.getImpl() instanceof Task task && "Second".equals(task.getName()))
					.findFirst().orElseThrow();
				fields.selectionChanged(new com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent(
					sheet, 0, java.util.List.of(second), second, sheet.getSpreadSheetCategory()));
				return null;
			});
			assertEquals("\u307b\u305e\u3093", onEdt(name::getText), "refresh/selection discarded the composing draft");
			assertTrue(onEdt(fields::hasUnconfirmedInput));
			type(robot, KeyEvent.VK_TAB);
			assertEquals("Original", firstTask(project).getName(), "Tab applied unconfirmed text");
			assertEquals(name, focusedText(), "Tab left the composing field");
			JTextComponent other = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast)
				.filter(text -> text != name && text.isShowing() && text.isEditable() && text.isEnabled())
				.findFirst().orElseThrow());
			click(robot, other);
			assertEquals("Original", firstTask(project).getName(), "a click applied unconfirmed text");
			assertEquals(name, focusedText(), "a click left the composing field");
			// A cancelled composition leaves nothing behind.
			continueInputMethod(name, "", 0);
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> "Original".equals(name.getText())), "cancel did not restore the prior text");
			type(robot, KeyEvent.VK_TAB);
			assertTrue(onEdt(() -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() != name),
				"Tab must work after cancellation");
			assertEquals("Original", firstTask(project).getName());
			assertFalse(onEdt(project::needsSaving), "cancel marked the project dirty");
			assertFalse(onEdt(fields::hasUnconfirmedInput), "cancel left pending dialog input");
			assertFalse(onEdt(() -> project.getUndoController().canUndo()), "cancel added history");
			assertEquals(revision, onEdt(() -> project.getMutationState().revision()));
			click(robot, name);
			inputMethod(name, "\u307b\u305e\u3093", 0);
			clickButton(robot, dialog, "ButtonText.OK");
			assertEquals("Original", firstTask(project).getName(), "OK applied unconfirmed text");
			assertEquals(true, onEdt(dialog::isShowing), "OK closed the dialog over unconfirmed text");

			assertFalse(onEdt(project::needsSaving), "unconfirmed OK marked the project dirty");
			assertFalse(onEdt(() -> project.getUndoController().canUndo()), "unconfirmed OK added history");
			assertEquals(revision, onEdt(() -> project.getMutationState().revision()));
			continueInputMethod(name, "\u4fdd\u5b58", 2);
			clickButton(robot, dialog, "ButtonText.OK");
			GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "OK did not close the dialog");
			assertEquals("\u4fdd\u5b58", firstTask(project).getName(), "the confirmed text was not applied");
			assertTrue(project.getTasks().stream().anyMatch(task -> "Second".equals(task.getName())),
				"selection refresh wrote the other task");
			assertEquals(true, project.needsSaving(), "the confirmed text did not make the project dirty");
			assertEquals(true, onEdt(() -> app.manager().saveLocalProject(false)), "the save was refused");
			awaitSaved(app, project, file);
			try (var in = Files.newInputStream(file)) {
				assertEquals("\u4fdd\u5b58", firstTask(new MpoFileImporter().loadProject(in)).getName());
			}
			onEdt(() -> { project.getUndoController().undo(); return null; });
			assertEquals("Original", firstTask(project).getName(), "Undo did not restore the name");
			onEdt(() -> { project.getUndoController().redo(); return null; });
			assertEquals("\u4fdd\u5b58", firstTask(project).getName(), "Redo did not restore the name");
		}
	}

	/**
	 * Genuine Windows Japanese IME input. Native focus transitions may themselves confirm or
	 * cancel a composition; only a delivered committed-character event can authorize a model edit.
	 * The synthetic-event dialog test above has a separate, deliberately fixed preedit oracle.
	 */
	@Test
	void nativeJapaneseImeTaskInformationCommitsOnlyConfirmedInput(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name", "").startsWith("Windows")
			&& java.util.Locale.JAPANESE.getLanguage().equals(java.util.Locale.getDefault().getLanguage()),
			"The native Windows Japanese IME job owns this journey.");
		Path evidence = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"),
			"ime-task-information.txt");
		Files.createDirectories(evidence.getParent());
		Files.writeString(evidence, "");
		Path observations = evidence.resolveSibling("ime-task-information-observations.txt");
		Files.writeString(observations, "");
		for (String route : java.util.List.of("tab", "mouse", "ok", "cancel", "escape", "commit")) {
			Project project = project();
			Path file = folder.resolve("native-dialog-" + route + ".mpo");
			project.setFileName(file.toString());
			try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
				Robot robot = app.robot();
				assertTrue(onEdt(() -> { project.setDirty(true); return app.manager().saveLocalProject(false); }));
				awaitSaved(app, project, file);
				onEdt(() -> { project.getUndoController().discardAllEdits(); return null; });
				Task task = onEdt(() -> firstTask(project));
				Task otherTask = onEdt(() -> project.getTasks().stream().filter(t -> "Second".equals(t.getName())).findFirst().orElseThrow());
				SpreadSheet sheet = sheet(app);
				Dialog dialog = openInformation(app, sheet, column(sheet, "Field.name"));
				assertTrue(dialog instanceof com.microproject.ui.dialog.TaskInformationDialog);
				var fields = (com.microproject.ui.dialog.TaskInformationDialog) dialog;
				JTextComponent name = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
					.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast)
					.filter(text -> text.isShowing() && "Original".equals(text.getText())).findFirst().orElseThrow());
				JTextComponent other = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
					.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast)
					.filter(text -> text != name && text.isShowing() && text.isEditable() && text.isEnabled())
					.findFirst().orElseThrow());
				long revision = onEdt(() -> project.getMutationState().revision());
				var trace = new NativeDialogImeTrace();
				DocumentFrame ownerFrame = onEdt(app.manager()::getCurrentFrame);
				var objectReader = com.microproject.ui.dialog.FieldDialog.class.getDeclaredMethod("getObject");
				objectReader.setAccessible(true);
				JButton ok = dialogButton(dialog, "ButtonText.OK");
				JButton cancel = dialogButton(dialog, "ButtonText.Cancel");
				java.awt.event.ActionListener okReceipt = event -> {
					trace.okActions++;
					if (isNativeComposing(name)) trace.okPendingActions++;
				};
				java.awt.event.ActionListener cancelReceipt = event -> trace.cancelActions++;
				java.awt.event.AWTEventListener nativeReceipt = event -> {
					if (event instanceof InputMethodEvent input && input.getSource() == name
							&& input.getID() == InputMethodEvent.INPUT_METHOD_TEXT_CHANGED) {
						trace.inputMethodTextChanged(input);
					} else if (event instanceof java.awt.event.MouseEvent mouse
							&& mouse.getID() == java.awt.event.MouseEvent.MOUSE_PRESSED
							&& mouse.getSource() instanceof Component target) {
						if (target == other || SwingUtilities.isDescendingFrom(target, other)) trace.otherMouse++;
						if (target == ok || SwingUtilities.isDescendingFrom(target, ok)) trace.okMouse++;
						if (target == cancel || SwingUtilities.isDescendingFrom(target, cancel)) trace.cancelMouse++;
					}
				};
				java.awt.KeyEventDispatcher tabReceipt = key -> {
					if (key.getID() == KeyEvent.KEY_PRESSED && key.getKeyCode() == KeyEvent.VK_TAB
							&& key.getSource() instanceof Component source && SwingUtilities.isDescendingFrom(source, dialog))
						trace.tabKeys++;
					return false;
				};
				com.microproject.document.ObjectEvent.Listener observer = event -> {
					if (event.getObject() == task && !"Original".equals(task.getName()))
						trace.modelWrites.add(new NativeImeModelWrite(task.getName(), trace.committed.toString()));
				};
				onEdt(() -> {
					java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(nativeReceipt,
						java.awt.AWTEvent.INPUT_METHOD_EVENT_MASK | java.awt.AWTEvent.MOUSE_EVENT_MASK);
					java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(tabReceipt);
					ok.addActionListener(okReceipt);
					cancel.addActionListener(cancelReceipt);
					project.addObjectListener(observer);
					return null;
				});
				java.awt.im.InputContext context = onEdt(name::getInputContext);
				boolean[] wasOpen = {false};
				boolean[] selected = {false};
				try {
					click(robot, name);
					GuiAcceptanceSupport.await(() -> onEdtUnchecked(name::isFocusOwner), route + ": Name did not receive focus");
					GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> context.selectInputMethod(java.util.Locale.JAPANESE)),
						route + ": the dialog could not select the Japanese IME");
					GuiAcceptanceSupport.await(() -> onEdtUnchecked(com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport::isJapaneseImeActive),
						route + ": the dialog did not activate the Windows Japanese IME");
					wasOpen[0] = onEdt(context::isCompositionEnabled);
					selected[0] = true;
					chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
					assertEquals("Original", onEdt(name::getSelectedText));
					onEdt(() -> { context.setCompositionEnabled(true); return null; });
					type(robot, KeyEvent.VK_HIRAGANA);
					type(robot, KeyEvent.VK_A);
					GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> isNativeComposing(name) && trace.preeditCount > 0),
						route + ": physical A key did not start a native Japanese composition");
					type(robot, KeyEvent.VK_F6);
					GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> java.util.Set.of("あ", "ち").contains(name.getText())),
						route + ": the native preedit reading did not reach the Name field");
					assertTrue(onEdt(() -> isNativeComposing(name) && trace.nativePending), "native preedit must be visible to Swing and the pre-dispatch receipt");
					assertEquals(0, (int) onEdt(() -> trace.committed.length()));
					assertPristineNativeDialog(project, task, otherTask, revision);
					assertTrue(onEdt(fields::hasUnconfirmedInput));
					assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
					Component tabTarget = onEdt(() -> {
						var root = name.getFocusCycleRootAncestor();
						assertTrue(root != null && root.getFocusTraversalPolicy() != null, "dialog has no focus traversal policy");
						var next = root.getFocusTraversalPolicy().getComponentAfter(root, name);
						assertTrue(next != null && next != name && SwingUtilities.isDescendingFrom(next, dialog),
							"Name must have an actual next focus target within the dialog");
						return next;
					});
					assertTrue(onEdt(() -> fields.mayShowFor(app.manager().getCurrentFrame(), task)), "the pending dialog must belong to its original task");
					assertFalse(onEdt(() -> fields.mayShowFor(app.manager().getCurrentFrame(), otherTask)), "the pending dialog must not be rebound to the other task");

					NativeGesture before = onEdt(trace::snapshot);
					recordNativeDialogObservation(observations, robot, route, "before", dialog, name, tabTarget, other,
						fields, objectReader, project, task, otherTask, trace, before);
					switch (route) {
						case "tab" -> pressOwnedNativeTab(robot, dialog, name, trace);
						case "mouse" -> click(robot, other);
						case "ok" -> clickButton(robot, dialog, "ButtonText.OK");
						case "cancel" -> clickButton(robot, dialog, "ButtonText.Cancel");
						case "escape" -> finishNativeCancellation(robot, name);
						case "commit" -> {
							type(robot, KeyEvent.VK_ENTER);
							GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> !isNativeComposing(name) && trace.committed.length() > 0),
								"Enter did not deliver a genuine committed Japanese string");
							assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
							assertEquals(onEdt(() -> trace.committed.toString()), onEdt(name::getText));
							clickButton(robot, dialog, "ButtonText.OK");
						}
					}
					robot.waitForIdle();
					NativeGesture first = onEdt(trace::snapshot);
					recordNativeDialogObservation(observations, robot, route, "first", dialog, name, tabTarget, other,
						fields, objectReader, project, task, otherTask, trace, before);
					NativeGesture repeated = first;
					boolean traversed = false;
					boolean showing = onEdt(dialog::isShowing);
					boolean composing = onEdt(() -> isNativeComposing(name));
					if (onEdt(() -> trace.committed.length() == 0))
						assertPristineNativeDialog(project, task, otherTask, revision);
					onEdt(() -> { trace.assertOnlyCommittedWrites(); return null; });

					if ("tab".equals(route) || "mouse".equals(route)) {
						assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
						Component destination = "tab".equals(route) ? tabTarget : other;
						boolean atDestination = onEdt(() -> destination.isFocusOwner());
						int delivered = first.delivered(route) - before.delivered(route);
						int settled = first.settled() - before.settled();
						boolean ownedNativeTab = "tab".equals(route) && onEdt(() -> trace.nativeTabHeld && trace.nativeTabOwnedPending);
						assertTrue(delivered > 0 || settled > 0 || ownedNativeTab,
							route + ": first physical gesture has no Java delivery, native settlement or owned-foreground Tab receipt");
						if (composing) {
							assertTrue(onEdt(name::isFocusOwner), route + ": application left native input still pending");
							assertTrue(delivered > 0 || ownedNativeTab,
								route + ": no Java delivery or verified physical Tab in the still-owned pending native context");
							finishNativeCancellation(robot, name);
							assertTrue(onEdt(() -> trace.settledCount > before.settled()), route + ": no genuine native settlement before traversal");
							atDestination = false;
						} else if (!atDestination) {
							assertTrue(settled > 0, route + ": delivered gesture failed to traverse after settlement");
						}
						if (!atDestination) {
							NativeGesture beforeRepeat = onEdt(trace::snapshot);
							if ("tab".equals(route)) type(robot, KeyEvent.VK_TAB);
							else click(robot, other);
							GuiAcceptanceSupport.await(() -> onEdtUnchecked(destination::isFocusOwner), route + ": settled gesture did not reach its actual destination");
							repeated = onEdt(trace::snapshot);
							assertTrue(repeated.delivered(route) > beforeRepeat.delivered(route), route + ": repeated physical gesture was not delivered");
						}
						assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
						assertTrue(onEdt(destination::isFocusOwner), route + ": incorrect focus destination");
						assertFalse(onEdt(() -> isNativeComposing(name) || trace.nativePending), route + ": focus traversed while native input was pending");
						traversed = true;
					} else if ("ok".equals(route)) {
						int actions = first.okActions() - before.okActions();
						assertTrue(actions <= 1, "one physical OK delivered duplicate actions");
						int blocked = first.okPendingActions() - before.okPendingActions();
						if (actions == 0) {
							assertTrue(showing && first.settled() > before.settled(),
								"first OK was swallowed without observable native settlement or an actual action");
						} else if (blocked > 0) {
							assertTrue(showing, "OK accepted the dialog while its native input was pending");
						} else {
							assertFalse(showing, "OK reached Swing after native settlement but did not close");
						}
						if (showing) {
							assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
							if (composing) finishNativeCancellation(robot, name);
							assertFalse(onEdt(() -> isNativeComposing(name) || trace.nativePending), "native input did not settle before repeating OK");
							assertTrue(onEdt(() -> trace.settledCount > before.settled()), "no genuine settlement before repeating OK");
							NativeGesture beforeRepeat = onEdt(trace::snapshot);
							clickButton(robot, dialog, "ButtonText.OK");
							repeated = onEdt(trace::snapshot);
							assertEquals(beforeRepeat.okActions() + 1, repeated.okActions(), "the second physical OK must deliver exactly one action");
							assertEquals(beforeRepeat.okPendingActions(), repeated.okPendingActions(), "settled OK was still treated as pending");
						}
						assertTrue(repeated.okActions() > before.okActions(), "no physical OK action was delivered");
						GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "OK did not close the settled dialog");
					} else if ("cancel".equals(route)) {
						assertTrue(first.cancelActions() - before.cancelActions() <= 1, "one physical Cancel delivered duplicate actions");
						if (first.cancelActions() > before.cancelActions()) {
							assertFalse(showing, "the first Cancel action reached Swing but did not close the dialog");
						} else {
							assertTrue(showing && first.settled() > before.settled(),
								"first Cancel was swallowed without observed native settlement or an actual action");
							assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
							assertFalse(onEdt(() -> isNativeComposing(name) || trace.nativePending), "native input remained pending after Cancel settlement");
							clickButton(robot, dialog, "ButtonText.Cancel");
							repeated = onEdt(trace::snapshot);
							assertEquals(first.cancelActions() + 1, repeated.cancelActions(), "the second physical Cancel must deliver exactly one action");
						}
						assertTrue(repeated.cancelActions() > before.cancelActions(), "no physical Cancel action was delivered");
						GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "Cancel did not close the dialog");
					} else if ("escape".equals(route)) {
						assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
						assertTrue(first.settled() > before.settled(), "Escape produced no genuine native cancellation receipt");
						assertEquals("", onEdt(() -> trace.committed.toString()), "Escape committed the composition");
						assertEquals("Original", onEdt(name::getText), "Escape did not restore the selected text");
						type(robot, KeyEvent.VK_TAB);
						GuiAcceptanceSupport.await(() -> onEdtUnchecked(tabTarget::isFocusOwner), "Tab must reach the actual next field after cancellation");
						repeated = onEdt(trace::snapshot);
						assertTrue(repeated.tabKeys() > first.tabKeys(), "post-Escape physical Tab was not delivered");
						assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
						assertFalse(onEdt(fields::hasUnconfirmedInput), "cancellation left a dirty dialog draft");
						traversed = true;
					} else {
						assertEquals(before.okActions() + 1, first.okActions(), "confirmed input must have exactly one physical OK action");
						assertEquals(before.okPendingActions(), first.okPendingActions(), "confirmed OK was still treated as pending");
					}
					showing = onEdt(dialog::isShowing);
					String confirmed = onEdt(() -> trace.committed.toString());
					onEdt(() -> { trace.assertOnlyCommittedWrites(); return null; });

					if ("commit".equals(route) || ("ok".equals(route) && !showing && !confirmed.isEmpty())) {
						GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "OK did not accept the confirmed text");
						assertFalse(confirmed.isEmpty(), "a committed dialog edit needs a native committed-character event");
						assertTrue(confirmed.codePoints().anyMatch(CellInputGuiAcceptanceTest::isJapaneseCodePoint), "the native confirmed text is not Japanese");
						assertEquals(confirmed, onEdt(task::getName));
						assertEquals("Second", onEdt(otherTask::getName));
						assertTrue(onEdt(project::needsSaving), "the confirmed edit did not make the project dirty");
						assertTrue(onEdt(() -> project.getUndoController().canUndo()), "the confirmed edit did not create Undo");
						clickSaveButton(app);
						awaitSaved(app, project, file);
						try (var in = Files.newInputStream(file)) {
							Project saved = new MpoFileImporter().loadProject(in);
							assertEquals(confirmed, saved.getTaskList().stream().filter(t -> t.getUniqueId() == task.getUniqueId()).findFirst().orElseThrow().getName());
							assertEquals("Second", saved.getTaskList().stream().filter(t -> t.getUniqueId() == otherTask.getUniqueId()).findFirst().orElseThrow().getName());
						}
						onEdt(() -> { project.getUndoController().undo(); return null; });
						assertEquals("Original", onEdt(task::getName));
						onEdt(() -> { project.getUndoController().redo(); return null; });
						assertEquals(confirmed, onEdt(task::getName));
					} else {
						// Some IMEs consume the first outside gesture to settle their own popup. Only
						// after observing that settlement do we use the dialog's normal Cancel route.
						if (showing) {
							assertNativeDialogOwner(app, dialog, fields, ownerFrame, task, objectReader);
							assertFalse(onEdt(() -> isNativeComposing(name) || trace.nativePending), "cleanup must not substitute for the tested native route");
							int cleanupBefore = onEdt(() -> trace.cancelActions);
							clickButton(robot, dialog, "ButtonText.Cancel");
							assertEquals(cleanupBefore + 1, (int) onEdt(() -> trace.cancelActions), "cleanup Cancel must deliver exactly one action");
						}
						GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), route + ": Cancel did not close the dialog");
						assertEquals("Original", onEdt(task::getName));
						assertEquals("Second", onEdt(otherTask::getName));
						assertFalse(onEdt(() -> project.getUndoController().canUndo()), "cancelled input left Undo");
						assertFalse(onEdt(() -> project.getUndoController().canRedo()), "cancelled input left Redo");
						assertFalse(onEdt(project::needsSaving), "cancelled input marked the document dirty");
						if (onEdt(() -> trace.committed.length() == 0))
							assertPristineNativeDialog(project, task, otherTask, revision);
					}
					onEdt(() -> { trace.assertOnlyCommittedWrites(); return null; });
					NativeGesture lastRoute = repeated;
					boolean routeTraversed = traversed;
					recordNativeDialogObservation(observations, robot, route, "final", dialog, name, tabTarget, other,
						fields, objectReader, project, task, otherTask, trace, first);
					Files.writeString(evidence, onEdt(() -> "PASS " + route + " native-preedit=" + trace.preeditCount
						+ " native-committed=" + trace.committed.length() + " ok-actions=" + trace.okActions
						+ " cancel-actions=" + trace.cancelActions + " traversed=" + (routeTraversed ? 1 : 0)
						+ " native-tab-held=" + (trace.nativeTabHeld ? 1 : 0)
						+ " native-tab-owned-pending=" + (trace.nativeTabOwnedPending ? 1 : 0)
						+ " first=" + first.delta(before) + " after-repeat=" + lastRoute.delta(first)
						+ " confirmed=" + trace.committed + System.lineSeparator()),
						java.nio.file.StandardOpenOption.APPEND);
				} finally {
					if (selected[0] && onEdt(dialog::isShowing))
						onEdt(() -> { context.setCompositionEnabled(wasOpen[0]); return null; });
					onEdt(() -> {
						java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(nativeReceipt);
						java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(tabReceipt);
						ok.removeActionListener(okReceipt);
						cancel.removeActionListener(cancelReceipt);
						project.removeObjectListener(observer);
						if (dialog.isShowing()) dialog.dispose();
						return null;
					});
				}
			}
		}
	}

	/** Record the real live controls before any route assertion can dispose the test window. */
	private static void recordNativeDialogObservation(Path evidence, Robot robot, String route, String phase,
			Dialog dialog, JTextComponent name, Component tabTarget, JTextComponent other,
			com.microproject.ui.dialog.TaskInformationDialog fields, java.lang.reflect.Method objectReader,
			Project project, Task task, Task otherTask, NativeDialogImeTrace trace, NativeGesture before) throws Exception {
		String state = onEdt(() -> "OBS " + route + " " + phase + " showing=" + dialog.isShowing()
			+ " active=" + dialog.isActive() + " nameFocus=" + name.isFocusOwner()
			+ " tabTargetFocus=" + tabTarget.isFocusOwner() + " mouseTargetFocus=" + other.isFocusOwner()
			+ " owner=" + (objectReader.invoke(fields) == task) + " text=" + name.getText()
			+ " composing=" + isNativeComposing(name) + " nativePending=" + trace.nativePending
			+ " committed=" + trace.committed + " task=" + task.getName() + " other=" + otherTask.getName()
			+ " revision=" + project.getMutationState().revision() + " dirty=" + project.needsSaving()
			+ " undo=" + project.getUndoController().canUndo() + " redo=" + project.getUndoController().canRedo()
			+ " gesture=" + trace.snapshot().delta(before) + " native-tab=" + trace.nativeTabObservation + System.lineSeparator());
		Files.writeString(evidence, state, java.nio.file.StandardOpenOption.APPEND);
		Rectangle bounds = onEdt(() -> {
			if (!dialog.isShowing()) return null;
			Point location = dialog.getLocationOnScreen();
			return new Rectangle(location, dialog.getSize()).intersection(dialog.getGraphicsConfiguration().getBounds());
		});
		if (bounds != null && !bounds.isEmpty()) {
			Path picture = evidence.resolveSibling("ime-task-information-" + route + "-" + phase + ".png");
			javax.imageio.ImageIO.write(robot.createScreenCapture(bounds), "png", picture.toFile());
		}
	}

	/**
	 * A Japanese IME can consume Tab without delivering an AWT key or a committed-text event.
	 * Sample only this test's known Robot Tab while it is physically held, in the exact native
	 * focus window of our process. There is no hook, background polling, or other key capture.
	 * This proves the physical key was down in the owned foreground context, not which layer
	 * consumed it. Actual focus traversal must still be proven after native settlement.
	 */
	private static void pressOwnedNativeTab(Robot robot, Dialog dialog, JTextComponent name,
			NativeDialogImeTrace trace) throws Exception {
		assertTrue(onEdt(() -> dialog.isActive() && name.isFocusOwner() && isNativeComposing(name)
			&& trace.nativePending), "native Tab must start in this dialog's composing Name field");
		OwnedTabSample before = NativeTabProbe.sample(true);
		assertTrue(before.ownedFocus() != 0 && before.pid() == (int) ProcessHandle.current().pid() && !before.tabDown(),
			"refusing to press Tab without the owned native foreground and an initially released key");
		// Load the native functions before holding the key; sample once and release immediately.
		OwnedTabSample held;
		robot.keyPress(KeyEvent.VK_TAB);
		try {
			held = NativeTabProbe.sample(false);
		} finally {
			robot.keyRelease(KeyEvent.VK_TAB);
		}
		robot.waitForIdle();
		OwnedTabSample after = NativeTabProbe.sample(true);
		boolean heldInOwner = before.ownedFocus() != 0 && before.ownedFocus() == held.ownedFocus()
			&& before.pid() == held.pid() && !before.tabDown() && held.tabDown();
		boolean ownsPending = heldInOwner && after.ownedFocus() == before.ownedFocus()
			&& after.pid() == before.pid() && !after.tabDown()
			&& onEdt(() -> dialog.isActive() && name.isFocusOwner() && isNativeComposing(name) && trace.nativePending);
		onEdt(() -> {
			trace.nativeTabHeld = heldInOwner;
			trace.nativeTabOwnedPending = ownsPending;
			trace.nativeTabObservation = "before=" + before + "; held=" + held + "; after=" + after
				+ "; same-owned-pending=" + ownsPending + "; consumer=unproven";
			return null;
		});
	}

	private record OwnedTabSample(long ownedFocus, int pid, boolean tabDown, int imeOpen,
			int compositionBytes, int compositionCursor, int candidateLists, int candidateBytes) {}

	/** Windows-only read-only probe scoped to our process and the test's one known virtual key. */
	private static final class NativeTabProbe {
		private static final java.lang.foreign.Linker LINKER = java.lang.foreign.Linker.nativeLinker();
		private static final java.lang.foreign.SymbolLookup USER32 = java.lang.foreign.SymbolLookup.libraryLookup("user32", java.lang.foreign.Arena.global());
		private static final java.lang.foreign.SymbolLookup IMM32 = java.lang.foreign.SymbolLookup.libraryLookup("imm32", java.lang.foreign.Arena.global());
		private static final java.lang.foreign.ValueLayout.OfInt INT = java.lang.foreign.ValueLayout.JAVA_INT;
		private static final java.lang.foreign.ValueLayout.OfLong HANDLE = java.lang.foreign.ValueLayout.JAVA_LONG;
		private static final java.lang.foreign.AddressLayout POINTER = java.lang.foreign.ValueLayout.ADDRESS;
		private static final java.lang.invoke.MethodHandle INFO = LINKER.downcallHandle(USER32.findOrThrow("GetGUIThreadInfo"),
			java.lang.foreign.FunctionDescriptor.of(INT, INT, POINTER));
		private static final java.lang.invoke.MethodHandle PID = LINKER.downcallHandle(USER32.findOrThrow("GetWindowThreadProcessId"),
			java.lang.foreign.FunctionDescriptor.of(INT, HANDLE, POINTER));
		private static final java.lang.invoke.MethodHandle TAB_STATE = LINKER.downcallHandle(USER32.findOrThrow("GetAsyncKeyState"),
			java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_SHORT, INT));
		private static final java.lang.invoke.MethodHandle CONTEXT = LINKER.downcallHandle(IMM32.findOrThrow("ImmGetContext"),
			java.lang.foreign.FunctionDescriptor.of(HANDLE, HANDLE));
		private static final java.lang.invoke.MethodHandle RELEASE = LINKER.downcallHandle(IMM32.findOrThrow("ImmReleaseContext"),
			java.lang.foreign.FunctionDescriptor.of(INT, HANDLE, HANDLE));
		private static final java.lang.invoke.MethodHandle OPEN = LINKER.downcallHandle(IMM32.findOrThrow("ImmGetOpenStatus"),
			java.lang.foreign.FunctionDescriptor.of(INT, HANDLE));
		private static final java.lang.invoke.MethodHandle COMPOSITION = LINKER.downcallHandle(IMM32.findOrThrow("ImmGetCompositionStringW"),
			java.lang.foreign.FunctionDescriptor.of(INT, HANDLE, INT, POINTER, INT));
		private static final java.lang.invoke.MethodHandle CANDIDATES = LINKER.downcallHandle(IMM32.findOrThrow("ImmGetCandidateListCountW"),
			java.lang.foreign.FunctionDescriptor.of(INT, HANDLE, POINTER));

		static OwnedTabSample sample(boolean imeState) {
			try (var arena = java.lang.foreign.Arena.ofConfined()) {
				// The same 64-bit GUITHREADINFO size and hwndFocus offset used by WindowsImeReconversion.
				var info = arena.allocate(72, 8);
				info.set(INT, 0, 72);
				if ((int) INFO.invokeExact(0, info) == 0) return unavailable();
				long focus = info.get(HANDLE, 16);
				if (focus == 0) return unavailable();
				var owner = arena.allocate(INT);
				int thread = (int) PID.invokeExact(focus, owner);
				int pid = owner.get(INT, 0);
				// Never sample the key or IME when some other process owns foreground focus.
				if (thread == 0 || pid != (int) ProcessHandle.current().pid()) return unavailable();
				short state = (short) TAB_STATE.invokeExact(KeyEvent.VK_TAB);
				boolean down = (state & 0x8000) != 0; // Ignore the global, unreliable recently-pressed bit.
				if (!imeState) return new OwnedTabSample(focus, pid, down, -1, -1, -1, -1, -1);
				long context = (long) CONTEXT.invokeExact(focus);
				if (context == 0) return new OwnedTabSample(focus, pid, down, -1, -1, -1, -1, -1);
				try {
					int open = (int) OPEN.invokeExact(context);
					// Numeric sizes/cursor only. Never fetch composition/candidate text.
					int bytes = (int) COMPOSITION.invokeExact(context, 0x0008, java.lang.foreign.MemorySegment.NULL, 0);
					int cursor = (int) COMPOSITION.invokeExact(context, 0x0080, java.lang.foreign.MemorySegment.NULL, 0);
					var lists = arena.allocate(INT);
					int candidateBytes = (int) CANDIDATES.invokeExact(context, lists);
					return new OwnedTabSample(focus, pid, down, open, bytes, cursor, lists.get(INT, 0), candidateBytes);
				} finally {
					int ignored = (int) RELEASE.invokeExact(focus, context);
				}
			} catch (Throwable failure) {
				throw new AssertionError("could not read the test's owned native Tab state", failure);
			}
		}

		private static OwnedTabSample unavailable() {
			return new OwnedTabSample(0, 0, false, -1, -1, -1, -1, -1);
		}
	}

	private static void assertNativeDialogOwner(GuiProjectWindow app, Dialog dialog,
			com.microproject.ui.dialog.TaskInformationDialog fields, DocumentFrame frame, Task task,
			java.lang.reflect.Method objectReader) throws Exception {
		onEdt(() -> {
			assertTrue(dialog.isShowing(), "a physical field gesture must keep the original information dialog open");
			org.junit.jupiter.api.Assertions.assertSame(frame, app.manager().getCurrentFrame(), "the active document changed");
			org.junit.jupiter.api.Assertions.assertSame(task, objectReader.invoke(fields), "the information dialog changed its task owner");
			return null;
		});
	}

	private static JButton dialogButton(Dialog dialog, String key) throws Exception {
		return onEdt(() -> UiComponentWalker.flatten(dialog).stream().filter(JButton.class::isInstance)
			.map(JButton.class::cast).filter(button -> button.isShowing() && Messages.getString(key).equals(button.getText()))
			.findFirst().orElseThrow());
	}

	private static boolean isNativeComposing(JTextComponent field) {
		return com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.isCompositionActive(field);
	}

	private static void finishNativeCancellation(Robot robot, JTextComponent name) throws Exception {
		for (int attempt = 0; attempt < 6 && onEdt(() -> isNativeComposing(name)); attempt++) {
			assertTrue(onEdt(name::isFocusOwner), "the composing field must own Escape");
			type(robot, KeyEvent.VK_ESCAPE);
			robot.delay(400); // Same OS settlement interval as the native reconversion control.
		}
		GuiAcceptanceSupport.await(() -> !onEdtUnchecked(() -> isNativeComposing(name)), "native Escape did not settle composition");
	}

	private static void assertPristineNativeDialog(Project project, Task task, Task other, long revision) throws Exception {
		onEdt(() -> {
			assertEquals("Original", task.getName(), "no native committed characters authorize a model edit");
			assertEquals("Second", other.getName(), "the other task was edited");
			assertEquals(revision, project.getMutationState().revision(), "unconfirmed input changed the model revision");
			assertFalse(project.needsSaving(), "unconfirmed input made the document dirty");
			assertFalse(project.getUndoController().canUndo(), "unconfirmed input created Undo");
			return null;
		});
	}

	private static boolean isJapaneseCodePoint(int value) {
		var script = Character.UnicodeScript.of(value);
		return script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA
			|| script == Character.UnicodeScript.HAN;
	}

	private record NativeImeModelWrite(String value, String delivered) {}

	/** Observes OS-delivered input events without creating, replaying or editing them. */
	private record NativeGesture(int settled, int tabKeys, int otherMouse, int okMouse, int cancelMouse,
			int okActions, int okPendingActions, int cancelActions, int committed) {
		int delivered(String route) {
			return "tab".equals(route) ? tabKeys : otherMouse;
		}
		String delta(NativeGesture before) {
			return "settled:" + (settled - before.settled) + ",tab:" + (tabKeys - before.tabKeys)
				+ ",mouse:" + (otherMouse - before.otherMouse) + ",ok-mouse:" + (okMouse - before.okMouse)
				+ ",cancel-mouse:" + (cancelMouse - before.cancelMouse) + ",ok:" + (okActions - before.okActions)
				+ ",ok-pending:" + (okPendingActions - before.okPendingActions) + ",cancel:" + (cancelActions - before.cancelActions)
				+ ",committed:" + (committed - before.committed);
		}
	}

	private static final class NativeDialogImeTrace {
		private final StringBuffer committed = new StringBuffer();
		private final java.util.List<NativeImeModelWrite> modelWrites = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
		private int preeditCount;
		private int settledCount;
		private int tabKeys;
		private int otherMouse;
		private int okMouse;
		private int cancelMouse;
		private int okActions;
		private int okPendingActions;
		private int cancelActions;
		private boolean nativePending;
		private boolean nativeTabHeld;
		private boolean nativeTabOwnedPending;
		private String nativeTabObservation = "not sampled";

		NativeGesture snapshot() {
			return new NativeGesture(settledCount, tabKeys, otherMouse, okMouse, cancelMouse,
				okActions, okPendingActions, cancelActions, committed.length());
		}

		void inputMethodTextChanged(InputMethodEvent event) {
			var source = event.getText();
			int count = event.getCommittedCharacterCount();
			if (source == null) {
				if (nativePending) settledCount++;
				nativePending = false;
				return;
			}
			var copy = (java.text.AttributedCharacterIterator) source.clone();
			int length = copy.getEndIndex() - copy.getBeginIndex();
			boolean pending = count < length;
			if (nativePending && !pending) settledCount++;
			nativePending = pending;
			if (nativePending) preeditCount++;
			for (int i = 0; i < count; i++)
				committed.append(copy.setIndex(copy.getBeginIndex() + i));
		}


		void assertOnlyCommittedWrites() {
			synchronized (modelWrites) {
				for (NativeImeModelWrite write : modelWrites) {
					assertFalse(write.delivered().isEmpty(), "model was edited before a native committed-character event");
					assertEquals(write.delivered(), write.value(), "model differed from the committed native text at the time of mutation");
				}
			}
		}
	}

	@Test
	void savingKeepsAnInvalidEntryInItsEditorAndWritesNothing(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		for (String[] invalid : new String[][] { { "Field.duration", "abc" }, { "Field.start", "abc" } }) {
			Path file = folder.resolve(invalid[0] + ".mpo");
			Project project = project();
			project.setFileName(file.toString());
			try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
				Robot robot = app.robot();
				SpreadSheet sheet = sheet(app);
				int column = column(sheet, invalid[0]);
				editCell(robot, sheet, 0, column);
				for (char key : invalid[1].toCharArray()) type(robot, KeyEvent.getExtendedKeyCodeForChar(key));
				Boolean[] saved = new Boolean[1];
				// Not invokeAndWait: a rejected value may answer with a modal message.
				SwingUtilities.invokeLater(() -> saved[0] = app.manager().saveLocalProject(false));
				robot.delay(1500);
				dismissMessages();
				robot.delay(500);
				assertEquals(false, Files.exists(file), invalid[0] + ": an invalid entry was saved as done");
				assertEquals(Boolean.FALSE, saved[0], invalid[0] + ": the save was not refused");
				assertEquals(invalid[1], onEdt(() -> sheet.getEditorComponent() == null ? null
					: UiComponentWalker.flatten((Container) sheet.getEditorComponent()).stream()
						.filter(JTextComponent.class::isInstance).map(c -> ((JTextComponent) c).getText())
						.findFirst().orElse(null)), invalid[0] + ": the entry did not stay pending");
				onEdt(() -> { sheet.getCellEditor().cancelCellEditing(); return null; });
			}
		}
	}

	@Test
	void savingDuringAResourceCellEditWritesTheShownEntry(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Path file = folder.resolve("cell-input-resource.mpo");
		Project project = project();
		project.getResourcePool().createScriptedResource().setName("Resource");
		project.setFileName(file.toString());
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			app.activate();
			onEdt(() -> {
				app.manager().getCurrentFrame().activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES);
				return null;
			});
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> app.manager().getCurrentFrame().getActiveTopView() != null
				&& app.manager().getCurrentFrame().getActiveTopView().showsResources()), "no resource sheet");
			robot.delay(500);
			SpreadSheet sheet = sheet(app);
			editCell(robot, sheet, 0, column(sheet, "Field.name"));
			type(robot, KeyEvent.VK_A);
			chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_S);
			awaitSaved(app, project, file);
			try (var in = Files.newInputStream(file)) {
				var names = new MpoFileImporter().loadProject(in).getResourcePool().getResourceList().stream()
					.map(com.microproject.model.resource.Resource::getName).toList();
				assertEquals(true, names.contains("a"), "the saved file has the old resource name: " + names);
			}
		}
	}

	@Test
	void saveAsCloseAndQuitTreatTheOpenEntryAsSaveDoes(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Path file = folder.resolve("cell-input-routes.mpo");
		Project project = project();
		project.setFileName(file.toString());
		// Close removes a document the portfolio knows, as an opened file is.
		com.microproject.model.task.ProjectFactory.getInstance().addProject(project, false, false);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			int name = column(sheet, "Field.name");
			editCell(robot, sheet, 0, name);
			JTextComponent editor = focusedText();
			inputMethod(editor, "\u307b\u305e\u3093", 0);
			assertEquals(false, onEdt(() -> app.manager().saveLocalProject(true)), "Save As took unconfirmed input");
			assertEquals(0, app.chooserFileNameCalls().get(), "Save As asked for a file over unconfirmed input");
			assertEquals(false, onEdt(() -> app.manager().finishDraftsBeforeExit()), "quit took unconfirmed input");
			SwingUtilities.invokeLater(() -> app.manager().documentClose.close(project));
			robot.delay(1000);
			assertEquals(false, anyMessageShown(), "close went on over unconfirmed input");
			assertEquals("Original", firstTask(project).getName(), "unconfirmed input reached the model");
			awaitEditing(sheet, 0, name, "the composing editor was closed");

			// Esc belongs to the composition, so the editor and its text stay.
			inputMethod(editor, "\u4fdd\u5b58", 2);
			assertEquals(true, onEdt(() -> app.manager().finishDraftsBeforeExit()), "quit refused a confirmed entry");
			assertEquals("\u4fdd\u5b58", firstTask(project).getName(), "quit did not take the confirmed entry");
			assertEquals(true, project.needsSaving(), "quit would not ask to save the entry");

			editCell(robot, sheet, 0, name);
			type(robot, KeyEvent.VK_A);
			var asked = new java.util.concurrent.atomic.AtomicBoolean();
			boolean clientSide = com.microproject.util.Environment.isClientSide();
			com.microproject.util.Environment.setClientSide(true);
			com.microproject.util.Alert.setPresenter((com.microproject.util.AlertPresenter) java.lang.reflect.Proxy
				.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { com.microproject.util.AlertPresenter.class },
					(proxy, method, arguments) -> {
						asked.set(true);
						return com.microproject.util.Alert.CANCEL_OPTION;
					}));
			try {
				onEdt(() -> { app.manager().documentClose.close(project); return null; });
				GuiAcceptanceSupport.await(asked::get, "close did not ask to save the entry");
				assertEquals("a", firstTask(project).getName(), "close did not take the confirmed entry");
			} finally {
				com.microproject.util.Alert.setPresenter(new SwingAlertPresenter());
				com.microproject.util.Environment.setClientSide(clientSide);
			}
		}
	}

	@Test
	void escapeWhileComposingKeepsTheDialogOpen() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			Dialog dialog = openInformation(app, sheet, column(sheet, "Field.name"));
			JTextComponent name = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast)
				.filter(text -> text.isShowing() && "Original".equals(text.getText())).findFirst().orElseThrow());
			click(robot, name);
			inputMethod(name, "\u307b\u305e\u3093", 0);
			type(robot, KeyEvent.VK_ESCAPE);
			robot.delay(500);
			assertEquals(true, onEdt(dialog::isShowing), "Esc closed the dialog while composing");
			continueInputMethod(name, "\u4fdd\u5b58", 2);
			type(robot, KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "Esc did not close the dialog");
			assertEquals("Original", firstTask(project).getName(), "Cancel applied the entry");
		}
	}

	@Test
	void assignmentNotesAreNotWrittenWhileComposing() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		var resource = project.getResourcePool().createScriptedResource();
		var assignment = com.microproject.model.assignment.AssignmentService.getInstance()
			.newAssignment((NormalTask) firstTask(project), resource, 1.0, 0L, null);
		assignment.setNotes("Original");
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			var found = new com.microproject.ui.dialog.AssignmentInformationDialog[1];
			SwingUtilities.invokeLater(() -> {
				found[0] = new com.microproject.ui.dialog.AssignmentInformationDialog(app.window(), assignment);
				found[0].pack();
				found[0].setVisible(true);
			});
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> found[0] != null && found[0].isShowing()), "no dialog");
			robot.delay(500);
			var dialog = found[0];
			JTextComponent notes = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(c -> "assignmentNotes".equals(c.getName())).map(JTextComponent.class::cast).findFirst().orElseThrow());
			click(robot, notes);
			inputMethod(notes, "\u307b\u305e\u3093", 0);
			onEdt(() -> { dialog.onOk(); return null; });
			assertEquals("Original", assignment.getNotes(), "direct OK wrote unconfirmed notes");
			assertTrue(onEdt(dialog::isShowing));
			clickButton(robot, dialog, "ButtonText.OK");
			assertEquals("Original", assignment.getNotes(), "OK wrote unconfirmed notes");
			assertEquals(true, onEdt(dialog::isShowing), "OK closed the dialog over unconfirmed notes");
			continueInputMethod(notes, "\u4fdd\u5b58", 2);
			clickButton(robot, dialog, "ButtonText.OK");
			GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "OK did not close the dialog");
			assertEquals("\u4fdd\u5b58", assignment.getNotes(), "the confirmed notes were not applied");
		}
	}

	private static JTextComponent focusedText() throws Exception {
		return onEdt(() -> (JTextComponent) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
	}

	private static boolean messageShown() {
		for (Window window : Window.getWindows())
			if (window instanceof Dialog dialog && dialog.isShowing() && dialog.isModal()) return true;
		return false;
	}

	private static boolean anyMessageShown() throws Exception {
		return onEdt(CellInputGuiAcceptanceTest::messageShown);
	}

	private static void dismissMessages() throws Exception {
		onEdt(() -> {
			for (Window window : Window.getWindows())
				if (window instanceof Dialog dialog && dialog.isShowing() && dialog.isModal()) dialog.dispose();
			return null;
		});
	}

	private static Dialog openInformation(GuiProjectWindow app, SpreadSheet sheet, int column) throws Exception {
		Robot robot = app.robot();
		Point point = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(0, column, true);
			Point origin = sheet.getLocationOnScreen();
			return new Point(origin.x + cell.x + cell.width / 2, origin.y + cell.y + cell.height / 2);
		});
		// Not a double click with the click that selected the cell a moment ago.
		robot.delay(600);
		click(robot, point);
		SwingUtilities.invokeLater(() -> app.manager().doInformationDialog(false));
		var found = new java.util.concurrent.atomic.AtomicReference<Dialog>();
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			for (Window candidate : Window.getWindows())
				if (candidate instanceof Dialog dialog && dialog.isShowing() && dialog.isActive()) {
					found.set(dialog);
					return true;
				}
			return false;
		}), "the information dialog did not open");
		robot.waitForIdle();
		robot.delay(500);
		return found.get();
	}

	private static void clickButton(Robot robot, Dialog dialog, String textKey) throws Exception {
		click(robot, onEdt(() -> UiComponentWalker.flatten(dialog).stream().filter(JButton.class::isInstance)
			.map(JButton.class::cast)
			.filter(button -> button.isShowing() && Messages.getString(textKey).equals(button.getText()))
			.findFirst().orElseThrow()));
		robot.delay(500);
	}

	private static void click(Robot robot, Component component) throws Exception {
		click(robot, onEdt(() -> {
			Point origin = component.getLocationOnScreen();
			return new Point(origin.x + Math.min(10, component.getWidth() / 2), origin.y + component.getHeight() / 2);
		}));
	}

	private static void click(Robot robot, Point point) {
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static void inputMethod(JTextComponent editor, String text, int committed) throws Exception {
		onEdt(() -> {
			editor.selectAll();
			editor.dispatchEvent(new InputMethodEvent(editor, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
				new java.text.AttributedString(text).getIterator(), committed, null, null));
			return null;
		});
	}

	private static void continueInputMethod(JTextComponent editor, String text, int committed) throws Exception {
		onEdt(() -> {
			editor.dispatchEvent(new InputMethodEvent(editor, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
				new java.text.AttributedString(text).getIterator(), committed, null, null));
			return null;
		});
	}

	private static AbstractButton saveButton(GuiProjectWindow app) {
		var bar = (Container) UiComponentWalker.flatten(app.window()).stream()
			.filter(component -> "officeChromeQuickAccessCommands".equals(component.getName())).findFirst().orElseThrow();
		return java.util.Arrays.stream(bar.getComponents()).filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> "RibbonTopBarSaveProject".equals(button.getName())
				&& button.isShowing()).findFirst().orElseThrow();
	}

	private static void clickSaveButton(GuiProjectWindow app) throws Exception {
		Point point = onEdt(() -> {
			AbstractButton save = saveButton(app);
			assertTrue(save.isEnabled(), "the open cell entry must make Save actionable");
			Point origin = save.getLocationOnScreen();
			return new Point(origin.x + save.getWidth() / 2, origin.y + save.getHeight() / 2);
		});
		app.robot().mouseMove(point.x, point.y);
		app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
		app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		app.robot().waitForIdle();
		app.robot().delay(500);
	}

	/** Wait for the actual writer and its EDT callbacks, not just the dirty flag. */
	private static void awaitSaveIdle(GuiProjectWindow app) throws Exception {
		GuiAcceptanceSupport.await(() -> !app.manager().getJobQueue().hasExecutingJobs()
			&& onEdtUnchecked(() -> !app.manager().getJobQueue().hasExecutingJobs()),
			"save and document callbacks did not finish", () -> GuiTimeoutDiagnostics.describe(app.manager().getJobQueue()));
	}

	private static void awaitSaved(GuiProjectWindow app, Project project, Path file) throws Exception {
		GuiAcceptanceSupport.await(() -> Files.isRegularFile(file) && onEdtUnchecked(() -> !project.needsSaving()),
			"save did not write and confirm the document", () -> GuiTimeoutDiagnostics.describe(app.manager().getJobQueue()));
		awaitSaveIdle(app);
	}

	private static Project project() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("cell input", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Original");
		project.createScriptedTask().setName("Second");
		project.recalculate();
		undo.clear();
		return project;
	}

	private static Task firstTask(Project project) {
		for (var item : project.getTasks())
			if (item instanceof NormalTask task && !"Second".equals(task.getName()) && !"b".equals(task.getName()))
				return task;
		throw new AssertionError("the project has no task");
	}

	private static SpreadSheet sheet(GuiProjectWindow app) throws Exception {
		app.activate();
		return onEdt(() -> (SpreadSheet) app.manager().getCurrentFrame().getActiveSpreadSheet());
	}

	private static int column(SpreadSheet sheet, String fieldId) throws Exception {
		return onEdt(() -> {
			var model = (SpreadSheetModel) sheet.getModel();
			for (int column = 0; column < sheet.getColumnCount(); column++) {
				var field = model.getFieldInViewColumn(column);
				if (field != null && fieldId.equals(field.getId()))
					return column;
			}
			throw new AssertionError("column not shown: " + fieldId);
		});
	}

	private static int nextEditable(SpreadSheet sheet, int row, int column, int step) throws Exception {
		return onEdt(() -> {
			for (int next = column + step; next >= 0 && next < sheet.getColumnCount(); next += step)
				if (sheet.isCellEditable(row, next))
					return next;
			throw new AssertionError("no editable cell beside column " + column);
		});
	}

	/** Selects the cell with the mouse and opens its editor with F2. */
	private static void editCell(Robot robot, SpreadSheet sheet, int row, int column) throws Exception {
		Point point = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, column, true);
			Point origin = sheet.getLocationOnScreen();
			return new Point(origin.x + cell.x + cell.width / 2, origin.y + cell.y + cell.height / 2);
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		type(robot, KeyEvent.VK_F2);
		awaitEditing(sheet, row, column, "F2 did not open the editor");
		chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
	}

	private static void awaitEditing(SpreadSheet sheet, int row, int column, String failure) throws Exception {
		try {
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> sheet.getEditingRow() == row
				&& sheet.getEditingColumn() == column && sheet.getEditorComponent() != null
				&& SwingUtilities.isDescendingFrom(java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
					.getFocusOwner(), sheet.getEditorComponent())), failure);
		} catch (AssertionError wrong) {
			throw new AssertionError(failure + ": editing " + onEdt(sheet::getEditingRow) + ","
				+ onEdt(sheet::getEditingColumn) + " selected " + onEdt(sheet::getSelectedRow) + ","
				+ onEdt(sheet::getSelectedColumn), wrong);
		}
	}

	private static void type(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	private static void chord(Robot robot, int modifier, int key) {
		robot.keyPress(modifier);
		type(robot, key);
		robot.keyRelease(modifier);
		robot.waitForIdle();
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> action) throws Exception {
		var task = new java.util.concurrent.FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	private static boolean onEdtUnchecked(java.util.function.BooleanSupplier value) {
		try {
			return onEdt(value::getAsBoolean);
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}
}
