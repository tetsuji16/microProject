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

import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.KeyStroke;
import java.awt.event.KeyEvent;
import java.awt.event.ActionEvent;
import javax.swing.text.AbstractDocument;
import javax.swing.text.DefaultEditorKit;
import com.microproject.ui.dialog.util.FixedSizeFilter;

import com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport;

/**
 * Lightweight text field with dirty tracking only.
 */
public class ChangeAwareTextField extends JTextField implements DocumentListener, ChangeAwareComponent {
	private static final long serialVersionUID = -1961714277621662190L;
	protected boolean changed = false;

	public ChangeAwareTextField() {
		super();
		getDocument().addDocumentListener(this);
	}

	public boolean hasChanged() {
		return changed;
	}

	public void resetChange() {
		changed = false;
	}

	@Override
	public void markChanged() {
		changed = true;
	}

	public void changedUpdate(DocumentEvent e) {
		changed = true;
	}

	public void insertUpdate(DocumentEvent e) {
		changed = true;
	}

	public void removeUpdate(DocumentEvent e) {
		changed = true;
	}

	@Override
	protected boolean processKeyBinding(KeyStroke ks, KeyEvent e, int condition, boolean pressed) {
		return super.processKeyBinding(ks, e, condition, pressed);
	}

	@Override
	protected void processKeyEvent(KeyEvent event) {
		String before = getText();
		super.processKeyEvent(event);
		// Some Windows input-method/focus transitions deliver the physical KEY_TYPED
		// event to the editor but skip JTextComponent's default-key-typed action.
		// Preserve normal Swing handling first, then make the lost printable input
		// observable without interfering with IME composition or shortcuts.
		if (ImeTextInputSupport.isPlainTypedCharacter(event, this) && before.equals(getText())) {
			if (Character.isSurrogate(event.getKeyChar())
					&& getDocument() instanceof AbstractDocument doc
					&& doc.getDocumentFilter() instanceof FixedSizeFilter) {
				// The bounded editor's typed action holds the first unit without changing text.
				// Never replay an already handled unit via document insertion.
				if (!event.isConsumed()) {
					var typing = getActionMap().get(DefaultEditorKit.defaultKeyTypedAction);
					if (typing != null) typing.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED,
							String.valueOf(event.getKeyChar()), event.getWhen(), event.getModifiersEx()));
				}
			} else {
				replaceSelection(String.valueOf(event.getKeyChar()));
			}
			event.consume();
		}
	}
}
