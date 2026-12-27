/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.editor;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.im.InputContext;
import java.util.function.Supplier;
import java.util.function.Consumer;
import java.text.AttributedCharacterIterator;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.frame.DocumentFrame;

/** Shared boundary between Swing commands and text-input methods. */
public final class ImeTextInputSupport {
	public static final String COMPOSITION_PROPERTY = "microproject.input.composing";
	private static final String TRACKED_PROPERTY = "microproject.input.compositionTracked";
	private static final String DRAFT_PROPERTY = "microproject.input.compositionDraft";

	/** Text and selection before the first preedit replaces the selected text. */
	private record CompositionDraft(javax.swing.text.Document document, String text, int dot, int mark, boolean committed, boolean settling) {
		String withoutSelection() {
			return text.substring(0, Math.min(dot, mark)) + text.substring(Math.max(dot, mark));
		}
		CompositionDraft withCommit() { return new CompositionDraft(document, text, dot, mark, true, false); }
		CompositionDraft settlingDraft() { return new CompositionDraft(document, text, dot, mark, committed, true); }
	}
	public static final String RECONVERT_ACTION_KEY = "spreadsheet.imeReconvert";
	/**
	 * {@code REQUESTED} means the request was passed on, not that text changed; on
	 * Windows an IME may still decline it, which is reported to the document later.
	 */
	public enum ReconversionResult { REQUESTED, UNSUPPORTED, NOTHING_TO_CONVERT }
	private ImeTextInputSupport() {
	}

	public static boolean isComposing(InputMethodEvent event) {
		AttributedCharacterIterator text = event == null ? null : event.getText();
		return text != null && event.getCommittedCharacterCount() < text.getEndIndex() - text.getBeginIndex();
	}

	public static void updateCompositionState(JComponent component, InputMethodEvent event) {
		if (component != null) {
			component.putClientProperty(COMPOSITION_PROPERTY, Boolean.valueOf(isComposing(event)));
		}
	}

	/**
	 * True for a plain printable KEY_TYPED character that an editable text component
	 * should insert itself: no Ctrl/Alt/Meta, not a control character. Shared by the
	 * text and date editors that must not lose a physical multi-character burst.
	 */
	public static boolean isPlainTypedCharacter(KeyEvent event, JTextComponent field) {
		return event.getID() == KeyEvent.KEY_TYPED && event.getKeyChar() != KeyEvent.CHAR_UNDEFINED
				&& !event.isControlDown() && !event.isAltDown() && !event.isMetaDown()
				&& !Character.isISOControl(event.getKeyChar()) && field.isEditable() && field.isEnabled();
	}

	public static boolean isCompositionActive(JComponent component) {
		return component != null && Boolean.TRUE.equals(component.getClientProperty(COMPOSITION_PROPERTY));
	}

	/** Records the composition state of every text component in the tree, so {@link #hasComposition} sees it. */
	public static void trackComposition(Component root) {
		if (root instanceof JTextComponent text && !Boolean.TRUE.equals(text.getClientProperty(TRACKED_PROPERTY))) {
			text.putClientProperty(TRACKED_PROPERTY, Boolean.TRUE);
			text.addInputMethodListener(new InputMethodListener() {
				@Override public void inputMethodTextChanged(InputMethodEvent event) {
					trackCompositionEvent(text, event);
				}
				@Override public void caretPositionChanged(InputMethodEvent event) { }
			});
		}
		if (root instanceof Container container)
			for (Component child : container.getComponents()) trackComposition(child);
	}

	/**
	 * Swing removes the selected text when preedit starts and does not restore it on
	 * cancellation. Retain the previous draft until at least one character commits.
	 * The listener runs before Swing applies the event, so cancellation settles afterward.
	 */
	private static void trackCompositionEvent(JTextComponent text, InputMethodEvent event) {
		CompositionDraft draft = (CompositionDraft) text.getClientProperty(DRAFT_PROPERTY);
		if (draft != null && draft.settling()) {
			completeCancellation(text, draft);
			draft = null;
		}
		boolean composing = isComposing(event);
		boolean committed = event.getCommittedCharacterCount() > 0;
		if (composing) {
			if (draft == null)
				draft = new CompositionDraft(text.getDocument(), text.getText(), text.getCaret().getDot(), text.getCaret().getMark(), committed, false);
			else if (committed)
				draft = draft.withCommit();
			text.putClientProperty(DRAFT_PROPERTY, draft);
			updateCompositionState(text, event);
		} else if (draft != null && !draft.committed() && !committed) {
			CompositionDraft settling = draft.settlingDraft();
			text.putClientProperty(DRAFT_PROPERTY, settling);
			// The existing composing flag remains true until Swing's cancellation has finished.
			SwingUtilities.invokeLater(() -> completeCancellation(text, settling));
		} else {
			text.putClientProperty(DRAFT_PROPERTY, null);
			updateCompositionState(text, event);
		}
	}

	private static void completeCancellation(JTextComponent text, CompositionDraft draft) {
		if (text.getClientProperty(DRAFT_PROPERTY) != draft) return;
		if (text.getDocument() == draft.document() && text.getText().equals(draft.withoutSelection())) {
			if (!text.getText().equals(draft.text())) text.setText(draft.text());
			text.getCaret().setDot(draft.mark());
			text.getCaret().moveDot(draft.dot());
		}
		// If another edit already changed the text, do not overwrite that newer draft.
		text.putClientProperty(DRAFT_PROPERTY, null);
		text.putClientProperty(COMPOSITION_PROPERTY, Boolean.FALSE);
	}

	/** Whether any still attached text component contains unconfirmed input. Hidden tabs may also be bound on OK. */
	public static boolean hasComposition(Component root) {
		if (root instanceof JTextComponent text && isCompositionActive(text)) return true;
		if (root instanceof Container container)
			for (Component child : container.getComponents())
				if (hasComposition(child)) return true;
		return false;
	}

	/** Retire tracking state only when the containing dialog explicitly cancels and discards its input. */
	public static void clearComposition(Component root) {
		if (root instanceof JTextComponent text) {
			text.putClientProperty(DRAFT_PROPERTY, null);
			text.putClientProperty(COMPOSITION_PROPERTY, Boolean.FALSE);
		}
		if (root instanceof Container container)
			for (Component child : container.getComponents()) clearComposition(child);
	}

	/**
	 * Tells a Convert key whose press the input method consumed from one that was delivered.
	 * A Windows IME handles the Convert press itself (to open) and AWT then delivers only the
	 * release, so the editor binding on the press never runs; the release alone is the request.
	 * A delivered press has already been handled, so its release must do nothing.
	 */
	public static final class ConvertKeyTracker {
		private boolean pressDelivered;

		/** Records that the press was delivered and handled. */
		public void pressDelivered() {
			pressDelivered = true;
		}

		/** True when a release arrives whose press was not delivered; resets the state either way. */
		public boolean releaseWithoutPress() {
			boolean missed = !pressDelivered;
			pressDelivered = false;
			return missed;
		}

		/** Feeds every key event of one component; true when this is a release whose press was not delivered. */
		public boolean releaseWithoutPress(KeyEvent event) {
			if (event == null || event.getKeyCode() != KeyEvent.VK_CONVERT)
				return false;
			if (event.getID() == KeyEvent.KEY_PRESSED) {
				pressDelivered();
				return false;
			}
			if (event.getID() != KeyEvent.KEY_RELEASED)
				return false;
			boolean unmodified = !event.isControlDown() && !event.isAltDown() && !event.isMetaDown();
			boolean missed = releaseWithoutPress();
			return missed && unmodified;
		}
	}

	private static final String CONVERT_TRACKER_KEY = "microproject.input.convertTracker";
	private static boolean convertDispatcherInstalled;

	/**
	 * Swing only runs a key-release binding for a press it saw, so the release of a Convert
	 * press that the IME consumed cannot be bound in an InputMap. One dispatcher, which never
	 * consumes an event, routes that release to the focused editor that installed the Convert action.
	 */
	private static boolean dispatchConvertRelease(KeyEvent event) {
		if (event.getKeyCode() != KeyEvent.VK_CONVERT)
			return false;
		if (!(event.getSource() instanceof JComponent editor)
				|| !(editor.getClientProperty(CONVERT_TRACKER_KEY) instanceof ConvertKeyTracker tracker))
			return false;
		if (tracker.releaseWithoutPress(event) && !isCompositionActive(editor))
			SwingUtilities.invokeLater(() -> requestReconversion(editor));
		return false;
	}

	/** Installs only an editor-local Convert binding; no document-wide key is consumed. */
	public static void installReconversionAction(JComponent editor) {
		if (editor == null) return;
		ConvertKeyTracker tracker = new ConvertKeyTracker();
		editor.putClientProperty(CONVERT_TRACKER_KEY, tracker);
		if (!convertDispatcherInstalled) {
			convertDispatcherInstalled = true;
			java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
				.addKeyEventDispatcher(ImeTextInputSupport::dispatchConvertRelease);
		}
		editor.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_CONVERT, 0), RECONVERT_ACTION_KEY);
		editor.getActionMap().put(RECONVERT_ACTION_KEY, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				tracker.pressDelivered();
				requestReconversion(editor);
			}
		});
	}

	/**
	 * The single Convert-key reconversion route, shared by the editor-local
	 * binding and the spreadsheet's start-editing-for-Convert path.  When the
	 * platform cannot provide reconversion the edited text and selection are
	 * left untouched and the owning document reports that it is unavailable
	 * instead of silently claiming success.
	 * <p>
	 * The JDK's Windows input-method adapter ({@code sun.awt.windows.WInputMethod})
	 * does not override {@code InputMethodAdapter.reconvert()}, so on Windows
	 * {@link InputContext#reconvert()} always throws
	 * {@link UnsupportedOperationException} regardless of the active IME.  Windows
	 * text editors therefore go through {@link WindowsImeReconversion} (#991).
	 */
	public static ReconversionResult requestReconversion(JComponent editor) {
		Consumer<String> report = message -> reportToDocument(editor, message);
		if (WindowsImeReconversion.isWindows() && editor instanceof JTextComponent text)
			return requestWindowsReconversion(text, report);
		return requestReconversion(editor, editor == null ? null : editor::getInputContext, report);
	}

	private static ReconversionResult requestWindowsReconversion(JTextComponent text, Consumer<String> report) {
		if (isCompositionActive(text))
			return ReconversionResult.REQUESTED;
		String value = text.getText();
		if (value.isEmpty())
			return ReconversionResult.NOTHING_TO_CONVERT;
		WindowsImeReconversion.request(text, value, text.getSelectionStart(), text.getSelectionEnd(),
			() -> report.accept(UsabilityStrings.text("spreadsheet.imeReconversionUnsupported")));
		return ReconversionResult.REQUESTED;
	}

	/** Lets a physical acceptance test pick the oracle matching the desktop it runs on. */
	public static boolean isJapaneseImeActive() {
		return WindowsImeReconversion.isJapaneseImeActive();
	}

	static ReconversionResult requestReconversion(JComponent editor, Supplier<InputContext> inputContextSupplier,
			Consumer<String> unsupportedHandler) {
		ReconversionResult result = reconvert(editor, inputContextSupplier);
		if (result == ReconversionResult.UNSUPPORTED && unsupportedHandler != null)
			unsupportedHandler.accept(UsabilityStrings.text("spreadsheet.imeReconversionUnsupported"));
		return result;
	}

	private static ReconversionResult reconvert(JComponent editor, Supplier<InputContext> inputContextSupplier) {
		if (editor == null || inputContextSupplier == null) return ReconversionResult.UNSUPPORTED;
		try {
			InputContext inputContext = inputContextSupplier.get();
			if (inputContext != null) {
				inputContext.reconvert();
				return ReconversionResult.REQUESTED;
			}
		} catch (RuntimeException ignored) {
			// Input methods are optional; keep the selection and editor intact.
		}
		return ReconversionResult.UNSUPPORTED;
	}

	private static void reportToDocument(JComponent editor, String message) {
		if (SwingUtilities.getAncestorOfClass(DocumentFrame.class, editor) instanceof DocumentFrame frame)
			frame.showStatusMessage(message);
	}
}
