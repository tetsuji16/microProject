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
package com.microproject.ui.view.spreadsheet.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyEvent;
import java.text.AttributedString;
import java.text.SimpleDateFormat;
import java.awt.im.InputContext;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.DefaultCellEditor;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.ChangeAwareTextField;

class EditorSelectionBehaviorTest {
	@Test
	void programmaticClearCanBeCommittedAfterEditorInitialization() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ChangeAwareTextField field = new ChangeAwareTextField();
			field.setText("Existing task");
			field.resetChange();

			// Mirrors the spreadsheet clear path: clear during setup, then reset
			// the initialization dirtiness before marking the explicit edit.
			field.setText("");
			field.resetChange();
			field.markChanged();

			assertTrue(field.hasChanged());
		});
	}

	@Test
	void keyboardFocusSpinnerSelectAllKeepsFullSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			KeyboardFocusSpinner spinner = new KeyboardFocusSpinner(new SpinnerNumberModel(12.0, 0.0, 100.0, 1.0));
			spinner.setEditor(new javax.swing.JSpinner.NumberEditor(spinner, "0"));
			spinner.getTextField().setText("12345");

			spinner.selectAll(true);

			assertEquals("12345", spinner.getTextField().getSelectedText());
		});
	}

	@Test
	void dateFieldMouseSelectionRestoresFullSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DateEditor.ExtDateField field = new DateEditor.ExtDateField(new SimpleDateFormat("yyyy/MM/dd"));
			field.getTextField().setText("2026/06/06");
			field.selectAll(false);

			assertEquals("2026/06/06", field.getTextField().getSelectedText());
		});
	}

	@Test
	void spreadsheetEditorAcceptsImeCompositionAsEditStart() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JTextField field = new JTextField();
			SpreadSheetCellEditorAdapter adapter = new SpreadSheetCellEditorAdapter(new DefaultCellEditor(field));
			InputMethodEvent event = new InputMethodEvent(field, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, new AttributedString("テ").getIterator(), 0, null, null);

			assertTrue(adapter.isCellEditable(event));
		});
	}

	@Test
	void spreadsheetEditorAcceptsConvertKeyForReconversion() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JTextField field = new JTextField();
			SpreadSheetCellEditorAdapter adapter = new SpreadSheetCellEditorAdapter(new DefaultCellEditor(field));
			KeyEvent event = new KeyEvent(field, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_CONVERT, KeyEvent.CHAR_UNDEFINED);

			assertTrue(adapter.isCellEditable(event));
		});
	}

	@Test
	void windowsReconversionWithoutAFocusedWindowReportsFailureAndKeepsTheEditor() throws Exception {
		org.junit.jupiter.api.Assumptions.assumeTrue(WindowsImeReconversion.isWindows());
		SwingUtilities.invokeAndWait(() -> {
			JTextField field = new JTextField("abc");
			field.select(1, 3);
			int listeners = field.getInputMethodListeners().length;
			int[] failures = new int[1];
			WindowsImeReconversion.request(field, field.getText(), 1, 3, () -> failures[0]++);
			assertEquals(1, failures[0]);
			assertEquals("bc", field.getSelectedText());
			assertEquals(listeners, field.getInputMethodListeners().length, "a failed request must not leave its cancel guard behind");
			assertEquals(ImeTextInputSupport.ReconversionResult.NOTHING_TO_CONVERT,
				ImeTextInputSupport.requestReconversion(new JTextField()));
		});
	}

	@Test
	void aDroppedCompositionRestoresTheTextAndReportsTheDecline() throws Exception {
		JTextField[] field = new JTextField[1];
		WindowsImeReconversion.CancelGuard[] guard = new WindowsImeReconversion.CancelGuard[1];
		int[] reconverted = new int[1];
		int[] declined = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			field[0] = new JTextField("abc");
			guard[0] = new WindowsImeReconversion.CancelGuard(field[0], "abc", 1, 3, () -> reconverted[0]++, () -> declined[0]++);
			field[0].addInputMethodListener(guard[0]);
			field[0].select(1, 3);
			field[0].dispatchEvent(imeEvent(field[0], "x", 0));
			assertEquals("ax", field[0].getText(), "the composition replaces the selection");
			assertTrue(guard[0].isComposing(), "an open composition is what the request settles on");
			assertEquals(0, reconverted[0], "an open composition is not a finished reconversion");
			assertEquals(0, declined[0]);
			field[0].dispatchEvent(imeEvent(field[0], null, 0));
		});
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("abc", field[0].getText());
			assertEquals("bc", field[0].getSelectedText());
			assertEquals(0, reconverted[0]);
			assertEquals(1, declined[0], "a composition the IME drops must be reported as a decline");
		});
	}

	@Test
	void committedReconversionKeepsTheCommittedText() throws Exception {
		JTextField[] field = new JTextField[1];
		int[] reconverted = new int[1];
		int[] declined = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			field[0] = new JTextField("abc");
			field[0].addInputMethodListener(new WindowsImeReconversion.CancelGuard(field[0], "abc", 0, 3, () -> reconverted[0]++, () -> declined[0]++));
			field[0].selectAll();
			field[0].dispatchEvent(imeEvent(field[0], "x", 0));
			field[0].dispatchEvent(imeEvent(field[0], "y", 1));
		});
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("y", field[0].getText());
			assertEquals(1, reconverted[0], "a commit that changed the text ends the request as a reconversion");
			assertEquals(0, declined[0]);
		});
	}

	@Test
	void committedOriginalTextIsASilentDecline() throws Exception {
		JTextField[] field = new JTextField[1];
		int[] reconverted = new int[1];
		int[] declined = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			field[0] = new JTextField("abc");
			field[0].addInputMethodListener(new WindowsImeReconversion.CancelGuard(field[0], "abc", 0, 3, () -> reconverted[0]++, () -> declined[0]++));
			field[0].selectAll();
			// An IME that accepts the request and commits the same text back has not
			// reconverted anything; the request must stay armed for the timeout.
			field[0].dispatchEvent(imeEvent(field[0], "abc", 3));
		});
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("abc", field[0].getText());
			assertEquals(0, reconverted[0], "committing the original text is not proof of a reconversion");
			assertEquals(0, declined[0], "the decline is reported by the request timeout, not the guard");
		});
	}

	private static java.awt.event.InputMethodEvent imeEvent(JTextField field, String text, int committed) {
		java.text.AttributedCharacterIterator iterator = text == null ? null : new java.text.AttributedString(text).getIterator();
		return new java.awt.event.InputMethodEvent(field, java.awt.event.InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
			iterator, committed, null, null);
	}

	@Test
	void spreadsheetEditorRoutesConvertKeyToImeWithoutChangingTheSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String unsupported = com.microproject.ui.dialog.UsabilityStrings.text("spreadsheet.imeReconversionUnsupported");
			AtomicReference<InputContext> context = new AtomicReference<>();
			JTextField field = new JTextField("確定済みの文字") {
				private static final long serialVersionUID = 1L;
				@Override public InputContext getInputContext() { return context.get(); }
			};
			SpreadSheetCellEditorAdapter adapter = new SpreadSheetCellEditorAdapter(new DefaultCellEditor(field));
			adapter.prepareEditorComponent(field);
			field.select(2, 5);

			Object actionKey = field.getInputMap(JComponent.WHEN_FOCUSED)
				.get(KeyStroke.getKeyStroke(KeyEvent.VK_CONVERT, 0));
			assertEquals(ImeTextInputSupport.RECONVERT_ACTION_KEY, actionKey);
			Action action = field.getActionMap().get(actionKey);
			assertNotNull(action);
			Runnable convert = () -> action.actionPerformed(new java.awt.event.ActionEvent(field,
				java.awt.event.ActionEvent.ACTION_PERFORMED, "convert"));

			// No input context and the Windows JDK adapter's UnsupportedOperationException
			// (#866) are the same deterministic outcome: report, keep text and selection.
			AtomicReference<String> status = new AtomicReference<>();
			for (InputContext unavailable : new InputContext[] { null, new InputContext() {
				@Override public void reconvert() { throw new UnsupportedOperationException(); }
			} }) {
				context.set(unavailable);
				status.set(null);
				convert.run();
				assertEquals(ImeTextInputSupport.ReconversionResult.UNSUPPORTED,
					ImeTextInputSupport.requestReconversion(field, field::getInputContext, status::set));
				assertEquals(unsupported, status.get());
				assertEquals("確定済みの文字", field.getText());
				assertEquals("済みの", field.getSelectedText());
			}

			int[] requests = new int[1];
			context.set(new InputContext() {
				@Override public void reconvert() { requests[0]++; }
			});
			status.set(null);
			convert.run();
			assertEquals(ImeTextInputSupport.ReconversionResult.REQUESTED,
				ImeTextInputSupport.requestReconversion(field, field::getInputContext, status::set));
			// On Windows the editor binding goes through IMM32 instead of the input context (#991).
			assertEquals(WindowsImeReconversion.isWindows() ? 1 : 2, requests[0], "editor binding and shared route must both reach the input context");
			assertEquals(null, status.get(), "a supported input method must not be reported as unavailable");
			assertEquals("済みの", field.getSelectedText());
		});
	}

	@Test
	void spreadsheetNameCellEditorTracksImeCompositionOnInnerTextField() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheetNameCellEditor adapter = new SpreadSheetNameCellEditor(new SimpleEditor(String.class));
			JTextField textField = new JTextField();

			adapter.prepareEditorComponent(textField);
			assertTrue(hasCompositionListener(textField));
			assertEquals(Boolean.FALSE, textField.getClientProperty(ImeTextInputSupport.COMPOSITION_PROPERTY));

			fireInputMethodState(textField, "テ", 0);
			assertEquals(Boolean.TRUE, textField.getClientProperty(ImeTextInputSupport.COMPOSITION_PROPERTY));
			assertFalse(adapter.stopCellEditing());

			fireInputMethodState(textField, "テ", 1);
			assertEquals(Boolean.FALSE, textField.getClientProperty(ImeTextInputSupport.COMPOSITION_PROPERTY));
			assertTrue(adapter.stopCellEditing());
		});
	}

	@Test
	void spreadsheetNameCellEditorBlocksCommitUntilMultiCharImeCompositionFinishes() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheetNameCellEditor adapter = new SpreadSheetNameCellEditor(new SimpleEditor(String.class));
			JTextField textField = new JTextField();

			adapter.prepareEditorComponent(textField);
			fireInputMethodState(textField, "テスト", 1);
			assertEquals(Boolean.TRUE, textField.getClientProperty(ImeTextInputSupport.COMPOSITION_PROPERTY));
			assertFalse(adapter.stopCellEditing());

			fireInputMethodState(textField, "テスト", 3);
			assertEquals(Boolean.FALSE, textField.getClientProperty(ImeTextInputSupport.COMPOSITION_PROPERTY));
			assertTrue(adapter.stopCellEditing());
			assertEquals(Boolean.FALSE, textField.getClientProperty(ImeTextInputSupport.COMPOSITION_PROPERTY));
		});
	}

	private static void fireInputMethodState(JTextField textField, String text, int committedCharacters) {
		InputMethodEvent event = new InputMethodEvent(textField, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, new AttributedString(text).getIterator(), committedCharacters, null, null);
		for (InputMethodListener listener : textField.getInputMethodListeners()) {
			if (listener.getClass().getName().contains("SpreadSheetCellEditorAdapter")) {
				listener.inputMethodTextChanged(event);
			}
		}
	}

	private static boolean hasCompositionListener(JTextField textField) {
		for (InputMethodListener listener : textField.getInputMethodListeners()) {
			if (listener.getClass().getName().contains("SpreadSheetCellEditorAdapter")) {
				return true;
			}
		}
		return false;
	}
}
