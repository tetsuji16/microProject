/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import com.microproject.ui.view.ChangeAwareTextField;
import javax.swing.Action;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.PlainDocument;
import org.junit.jupiter.api.Test;

class FixedSizeFilterTest {
	@Test
	void truncatesInsertionAndReplacementToRemainingCapacity() throws Exception {
		PlainDocument document = new PlainDocument();
		((AbstractDocument) document).setDocumentFilter(new FixedSizeFilter(3));

		document.insertString(0, "abcd", null);
		assertEquals("abc", document.getText(0, document.getLength()));

		document.replace(1, 1, "XYZ", null);
		assertEquals("aXc", document.getText(0, document.getLength()));
	}
	@Test
	void aPasteAtTheTaskNameLimitOnlyInsertsCompleteCharacters() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JTextField field = new JTextField("設".repeat(252));
			((AbstractDocument) field.getDocument()).setDocumentFilter(new FixedSizeFilter(254));
			field.setCaretPosition(field.getText().length());
			field.getTransferHandler().importData(field, new StringSelection("計𠮷次"));
			assertEquals("設".repeat(252) + "計", field.getText());

			field.select(252, 253);
			field.getTransferHandler().importData(field, new StringSelection("𠮷次"));
			assertEquals("設".repeat(252) + "𠮷", field.getText());
		});
	}

	@Test
	void pastingAnUnfittableCharacterKeepsTheSelectedText() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JTextField field = new JTextField("ABC");
			((AbstractDocument) field.getDocument()).setDocumentFilter(new FixedSizeFilter(3));
			field.select(1, 2);
			field.getTransferHandler().importData(field, new StringSelection("𠮷"));
			assertEquals("ABC", field.getText());
		});
	}

	@Test
	void anExistingOversizeValueCanBeShortenedWithoutThrowingOrGrowing() throws Exception {
		PlainDocument doc = new PlainDocument();
		doc.insertString(0, "ABCDE", null);
		doc.setDocumentFilter(new FixedSizeFilter(3));
		doc.insertString(5, "X", null);
		assertEquals("ABCDE", doc.getText(0, doc.getLength()));
		doc.replace(1, 1, null, null);
		assertEquals("ACDE", doc.getText(0, doc.getLength()));
		doc.replace(1, 2, "X", null);
		assertEquals("AXE", doc.getText(0, doc.getLength()));
	}

	@Test
	void refusesPasteIntoAnIncompleteSelectionOrCaretInsideExistingPair() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JTextField field = new JTextField("A𠮷B");
			FixedSizeFilter.install(field, 5);
			field.select(1, 2);
			field.getTransferHandler().importData(field, new StringSelection("Z"));
			assertEquals("A𠮷B", field.getText());
			field.select(2, 3);
			field.getTransferHandler().importData(field, new StringSelection("Z"));
			assertEquals("A𠮷B", field.getText());
			field.setCaretPosition(2);
			field.getTransferHandler().importData(field, new StringSelection("Z"));
			assertEquals("A𠮷B", field.getText());
			field.select(1, 3);
			field.getTransferHandler().importData(field, new StringSelection("Z"));
			assertEquals("AZB", field.getText());
		});
	}

	@Test
	void refusesDeletionOfHalfAnExistingPairButAllowsCompleteDeletion() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JTextField field = new JTextField("A𠮷B");
			FixedSizeFilter.install(field, 5);
			field.select(1, 2);
			field.replaceSelection("");
			assertEquals("A𠮷B", field.getText());
			field.select(2, 3);
			field.replaceSelection("");
			assertEquals("A𠮷B", field.getText());
			field.select(1, 3);
			field.replaceSelection("");
			assertEquals("AB", field.getText());
		});
	}

	@Test
	void directRemoveAndInsertAlsoPreserveCompleteExistingPairs() throws Exception {
		PlainDocument doc = new PlainDocument();
		doc.insertString(0, "A𠮷B", null);
		doc.setDocumentFilter(new FixedSizeFilter(5));
		doc.remove(1, 1);
		assertEquals("A𠮷B", doc.getText(0, doc.getLength()));
		doc.remove(2, 1);
		assertEquals("A𠮷B", doc.getText(0, doc.getLength()));
		doc.insertString(2, "Z", null);
		assertEquals("A𠮷B", doc.getText(0, doc.getLength()));
		doc.remove(1, 2);
		assertEquals("AB", doc.getText(0, doc.getLength()));
	}

	@Test
	void invalidRangesAreRejectedEvenWhenNoInputWouldFit() throws Exception {
		PlainDocument doc = new PlainDocument();
		doc.insertString(0, "ABC", null);
		doc.setDocumentFilter(new FixedSizeFilter(3));
		assertThrows(BadLocationException.class, () -> doc.insertString(4, "X", null));
		assertThrows(BadLocationException.class, () -> doc.replace(-1, 0, "𠮷", null));
		assertThrows(BadLocationException.class, () -> doc.replace(4, 0, "𠮷", null));
		assertThrows(BadLocationException.class, () -> doc.replace(8, 1, "𠮷", null));
		assertThrows(BadLocationException.class, () -> doc.replace(2, 2, "𠮷", null));
		assertThrows(BadLocationException.class, () -> doc.remove(2, 2));
		assertEquals("ABC", doc.getText(0, doc.getLength()));
	}

	private static void typeUnit(JTextField field, char unit) {
		Action type = field.getActionMap().get(DefaultEditorKit.defaultKeyTypedAction);
		type.actionPerformed(new ActionEvent(field, ActionEvent.ACTION_PERFORMED, String.valueOf(unit)));
	}

	@Test
	void supplementaryKeyTypingNeverCommitsHalfACharacter() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String character = "𠮷";
			for (int width : new int[] {2, 3}) {
				JTextField field = new JTextField("A");
				FixedSizeFilter.install(field, width);
				field.setCaretPosition(1);
				typeUnit(field, character.charAt(0));
				assertEquals("A", field.getText());
				typeUnit(field, character.charAt(1));
				assertEquals(width == 3 ? "A" + character : "A", field.getText());
			}
			JTextField selection = new JTextField("ABC");
			FixedSizeFilter.install(selection, 3);
			selection.select(1, 3);
			typeUnit(selection, character.charAt(0));
			assertEquals("ABC", selection.getText());
			typeUnit(selection, character.charAt(1));
			assertEquals("A" + character, selection.getText());
		});
	}

	@Test
	void malformedTextAndStalePendingKeyUnitsCannotBeCommitted() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String character = "𠮷";
			JTextField field = new JTextField("A");
			FixedSizeFilter.install(field, 6);
			field.setCaretPosition(1);
			field.getTransferHandler().importData(field, new StringSelection("Q" + character.charAt(0)));
			assertEquals("A", field.getText());
			typeUnit(field, character.charAt(1));
			assertEquals("A", field.getText());
			typeUnit(field, character.charAt(0));
			typeUnit(field, 'Z');
			typeUnit(field, character.charAt(1));
			assertEquals("AZ", field.getText());
			typeUnit(field, character.charAt(0));
			field.setCaretPosition(0);
			typeUnit(field, character.charAt(1));
			assertEquals("AZ", field.getText());
			field.setCaretPosition(2);
			typeUnit(field, character.charAt(0));
			FixedSizeFilter.showStoredValue(field, "AZ");
			field.setCaretPosition(2);
			typeUnit(field, character.charAt(1));
			assertEquals("AZ", field.getText());
			field.getTransferHandler().importData(field, new StringSelection(character));
			assertEquals("AZ" + character, field.getText());
		});
	}

	@Test
	void typingLifecycleClearsPendingAndRestoresOriginalAction() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String key = DefaultEditorKit.defaultKeyTypedAction;
			String character = "𠮷";
			JTextField field = new JTextField("A");
			Action original = field.getActionMap().get(key);
			field.getActionMap().put(key, original);
			FixedSizeFilter.install(field, 6);
			field.setCaretPosition(1);
			typeUnit(field, character.charAt(0));
			field.getTransferHandler().importData(field, new StringSelection(String.valueOf(character.charAt(0))));
			typeUnit(field, character.charAt(1));
			assertEquals("A", field.getText());
			typeUnit(field, character.charAt(0));
			for (var listener : field.getFocusListeners()) {
				listener.focusLost(new FocusEvent(field, FocusEvent.FOCUS_LOST));
			}
			typeUnit(field, character.charAt(1));
			assertEquals("A", field.getText());
			typeUnit(field, character.charAt(0));
			field.setCaretPosition(0);
			field.setCaretPosition(1);
			typeUnit(field, character.charAt(1));
			assertEquals("A", field.getText());
			typeUnit(field, character.charAt(0));
			FixedSizeFilter.discardPendingTyping(field);
			typeUnit(field, character.charAt(1));
			assertEquals("A", field.getText());
			typeUnit(field, character.charAt(0));
			FixedSizeFilter.install(field, 6);
			typeUnit(field, character.charAt(1));
			assertEquals("A", field.getText());
			typeUnit(field, 'Z');
			assertEquals("AZ", field.getText());
			FixedSizeFilter.install(field, Integer.MAX_VALUE);
			assertSame(original, field.getActionMap().get(key));
			typeUnit(field, 'X');
			assertEquals("AZX", field.getText());
		});
	}

	private static final class ActualTypedField extends ChangeAwareTextField {
		void physicalTypedUnit(char unit) {
			processKeyEvent(new KeyEvent(this, KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, unit));
		}
		boolean dispatchTypedBinding(char unit) {
			KeyEvent event = new KeyEvent(this, KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, unit);
			return processKeyBinding(KeyStroke.getKeyStroke(unit), event, JComponent.WHEN_FOCUSED, false);
		}
	}

	@Test
	void actualSwingTypedKeyBindingAndChangeAwareEventProduceOneCharacter() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String character = "𠮷";
			for (boolean physical : new boolean[] {false, true}) {
				for (int width : new int[] {2, 3}) {
					ActualTypedField field = new ActualTypedField();
					field.setText("A");
					field.resetChange();
					FixedSizeFilter.install(field, width);
					field.setCaretPosition(1);
					if (physical) field.physicalTypedUnit(character.charAt(0));
					else org.junit.jupiter.api.Assertions.assertTrue(field.dispatchTypedBinding(character.charAt(0)));
					assertEquals("A", field.getText());
					if (physical) field.physicalTypedUnit(character.charAt(1));
					else org.junit.jupiter.api.Assertions.assertTrue(field.dispatchTypedBinding(character.charAt(1)));
					assertEquals(width == 3 ? "A" + character : "A", field.getText());
					assertEquals(width == 3, field.hasChanged());
				}
			}
		});
	}
}
