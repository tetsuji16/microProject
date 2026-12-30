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
package com.microproject.ui.dialog.util;

import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.beans.PropertyChangeListener;
import java.lang.ref.WeakReference;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.event.CaretListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.AttributeSet;
import javax.swing.text.JTextComponent;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.DocumentFilter;

// taken from http://www.exampledepot.com/egs/javax.swing.text/LimitText.html with slight modif for null str
public class FixedSizeFilter extends DocumentFilter {
	private final int maxSize;
	private WeakReference<CompleteCharacterTyping> typingAction;

	public FixedSizeFilter(int limit) {
		if (limit < 0) throw new IllegalArgumentException("negative field width");
		maxSize = limit;
	}

	/** Applies the width to future edits; an unlimited field needs no width filter. */
	public static void install(JTextComponent input, int width) {
		AbstractDocument doc = (AbstractDocument) input.getDocument();
		restoreTypedAction(input);
		if (width != Integer.MAX_VALUE) {
			FixedSizeFilter filter = new FixedSizeFilter(width);
			doc.setDocumentFilter(filter);
			ActionMap map = input.getActionMap();
			String key = DefaultEditorKit.defaultKeyTypedAction;
			Action original = map.get(key);
			Object typedKey = input.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke('\uD842'));
			Action actual = typedKey == null ? null : map.get(typedKey);
			if (original != null && actual != null && input.getKeymap() != null
					&& actual == input.getKeymap().getDefaultAction()
					&& original.getClass() == actual.getClass()) {
				CompleteCharacterTyping typing = new CompleteCharacterTyping(input, actual);
				filter.typingAction = new WeakReference<>(typing);
				typing.installBinding(map, key);
				if (!key.equals(typedKey)) typing.installBinding(map, typedKey);
			}
		} else if (doc.getDocumentFilter() instanceof FixedSizeFilter) {
			doc.setDocumentFilter(null);
		}
	}

	/** A saved value or a captured draft is not new input: never truncate it while displaying it. */
	static void showStoredValue(JTextComponent input, String value) {
		if (!(input.getDocument() instanceof AbstractDocument doc)
				|| !(doc.getDocumentFilter() instanceof FixedSizeFilter limit)) {
			input.setText(value);
			return;
		}
		discardPendingTyping(input);
		doc.setDocumentFilter(null);
		try {
			input.setText(value);
		} finally {
			if (doc.getDocumentFilter() == null) doc.setDocumentFilter(limit);
		}
	}

	@Override
	public void insertString(FilterBypass fb, int offset, String text, AttributeSet attrs)
			throws BadLocationException {
		replace(fb, offset, 0, text, attrs);
	}

	@Override
	public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs)
			throws BadLocationException {
		clearPendingTyping();
		Document doc = fb.getDocument();
		int size = doc.getLength();
		if (!hasCompleteCharacterBoundaries(doc, size, offset, length)) return;
		if (text == null || text.isEmpty()) {
			fb.replace(offset, length, text, attrs);
			return;
		}
		if (!isCompleteText(text)) return;
		int capacity = maxSize - (size - length);
		// A pre-existing oversized name can be shortened in steps, but never grown.
		if (size > maxSize) capacity = Math.max(capacity, length - 1);
		int end = Math.min(text.length(), capacity);
		if (end > 0 && end < text.length()
				&& Character.isSurrogatePair(text.charAt(end - 1), text.charAt(end))) end--;
		// If nothing fits, keep the selection's contents rather than deleting them.
		if (end > 0) fb.replace(offset, length, text.substring(0, end), attrs);
	}

	@Override
	public void remove(FilterBypass fb, int offset, int length) throws BadLocationException {
		clearPendingTyping();
		Document doc = fb.getDocument();
		if (hasCompleteCharacterBoundaries(doc, doc.getLength(), offset, length)) {
			fb.remove(offset, length);
		}
	}

	/** Rejects invalid document ranges and edits that would split an existing surrogate pair. */
	private static boolean hasCompleteCharacterBoundaries(Document doc, int size, int offset, int length)
			throws BadLocationException {
		if (offset < 0 || offset > size) throw new BadLocationException("Invalid edit offset", offset);
		if (length < 0 || length > size - offset) throw new BadLocationException("Invalid edit length", offset);
		return !splitsCharacter(doc, size, offset)
				&& (length == 0 || !splitsCharacter(doc, size, offset + length));
	}

	private static boolean splitsCharacter(Document doc, int size, int boundary) throws BadLocationException {
		if (boundary == 0 || boundary == size) return false;
		String adjacent = doc.getText(boundary - 1, 2);
		return Character.isSurrogatePair(adjacent.charAt(0), adjacent.charAt(1));
	}

	private void clearPendingTyping() {
		if (typingAction != null) {
			CompleteCharacterTyping typing = typingAction.get();
			if (typing != null) typing.clearPending();
		}
	}

	/** Ends any uncommitted typed character on editor commit or cancellation. */
	public static void discardPendingTyping(JTextComponent input) {
		if (input.getActionMap().get(DefaultEditorKit.defaultKeyTypedAction)
				instanceof CompleteCharacterTyping typing && typing.input == input) typing.clearPending();
	}

	private static boolean isCompleteText(String text) {
		for (int i = 0; i < text.length(); i++) {
			char unit = text.charAt(i);
			if (Character.isHighSurrogate(unit)) {
				if (++i == text.length() || !Character.isLowSurrogate(text.charAt(i))) return false;
			} else if (Character.isLowSurrogate(unit)) {
				return false;
			}
		}
		return true;
	}

	private static void restoreTypedAction(JTextComponent input) {
		ActionMap map = input.getActionMap();
		String key = DefaultEditorKit.defaultKeyTypedAction;
		if (map.get(key) instanceof CompleteCharacterTyping typing && typing.input == input) {
			typing.clearPending();
			typing.restoreBindings(map);
		}
	}

	/**
	 * Swing's default typed action can arrive once per UTF-16 unit. Keep a high
	 * surrogate outside the document until the matching low unit arrives. Paste
	 * and programmatic document edits never enter this action.
	 */
	private static final class CompleteCharacterTyping extends AbstractAction {
		@java.io.Serial
		private static final long serialVersionUID = 1L;

		private final JTextComponent input;
		private final Action original;
		private record OriginalBinding(Object key, Action action, boolean local) {}
		private final List<OriginalBinding> bindings = new ArrayList<>(2);
		private char pending;
		private Document pendingDocument;
		private int pendingModifiers;
		private final CaretListener caretListener = event -> clearPending();
		private final FocusAdapter focusListener = new FocusAdapter() {
			@Override public void focusLost(FocusEvent event) { clearPending(); }
		};
		private final PropertyChangeListener propertyListener = event -> clearPending();
		private final DocumentListener documentListener = new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent event) { clearPending(); }
			@Override public void removeUpdate(DocumentEvent event) { clearPending(); }
			@Override public void changedUpdate(DocumentEvent event) { clearPending(); }
		};

		CompleteCharacterTyping(JTextComponent input, Action original) {
			this.input = input;
			this.original = original;
		}

		void installBinding(ActionMap map, Object key) {
			boolean local = map.keys() != null && Arrays.asList(map.keys()).contains(key);
			bindings.add(new OriginalBinding(key, map.get(key), local));
			map.put(key, this);
		}

		void restoreBindings(ActionMap map) {
			for (OriginalBinding binding : bindings) {
				if (map.get(binding.key()) != this) continue;
				if (binding.local()) map.put(binding.key(), binding.action());
				else map.remove(binding.key());
			}
			bindings.clear();
		}

		@Override
		public boolean isEnabled() { return original.isEnabled(); }

		@Override
		public void actionPerformed(ActionEvent event) {
			String text = event.getActionCommand();
			char previous = pending;
			boolean matching = pendingDocument == input.getDocument()
					&& pendingModifiers == event.getModifiers();
			clearPending();
			if (event.getSource() != input || !input.isEnabled() || !input.isEditable()
					|| text == null || text.length() != 1) {
				original.actionPerformed(event);
				return;
			}
			char unit = text.charAt(0);
			if (Character.isHighSurrogate(unit)) {
				if (!(input.getDocument() instanceof AbstractDocument doc)
						|| !(doc.getDocumentFilter() instanceof FixedSizeFilter filter)) return;
				int length = input.getSelectionEnd() - input.getSelectionStart();
				int size = doc.getLength();
				int capacity = filter.maxSize - (size - length);
				if (size > filter.maxSize) capacity = Math.max(capacity, length - 1);
				if (capacity < 2) return;
				pending = unit;
				pendingModifiers = event.getModifiers();
				pendingDocument = input.getDocument();
				input.addCaretListener(caretListener);
				input.addFocusListener(focusListener);
				input.addPropertyChangeListener("document", propertyListener);
				input.addPropertyChangeListener("editable", propertyListener);
				input.addPropertyChangeListener("enabled", propertyListener);
				pendingDocument.addDocumentListener(documentListener);
			} else if (Character.isLowSurrogate(unit)) {
				if (matching && Character.isHighSurrogate(previous)) {
					original.actionPerformed(new ActionEvent(input, event.getID(),
							new String(new char[] {previous, unit}), event.getWhen(), event.getModifiers()));
				}
			} else {
				original.actionPerformed(event);
			}
		}

		private void clearPending() {
			if (pendingDocument == null) return;
			Document old = pendingDocument;
			pendingDocument = null;
			pending = 0;
			input.removeCaretListener(caretListener);
			input.removeFocusListener(focusListener);
			input.removePropertyChangeListener("document", propertyListener);
			input.removePropertyChangeListener("editable", propertyListener);
			input.removePropertyChangeListener("enabled", propertyListener);
			old.removeDocumentListener(documentListener);
		}
	}
}
