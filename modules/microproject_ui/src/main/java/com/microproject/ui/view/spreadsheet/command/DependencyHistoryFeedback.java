/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.command;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import com.microproject.i18n.Messages;
import com.microproject.undo.UndoController;

/** One cross-document history step, shared by desktop and CCPM replay. No peer details reach the UI. */
public final class DependencyHistoryFeedback {
	public enum Result { OTHER, REFUSED, APPLIED }

	// The void controller API is also used for rollback. Only explicit, matching UI requests
	// can publish a refusal. Nested requests have their own result.
	private static final ScopedValue<Request> REQUEST = ScopedValue.newInstance();

	private static final class Request {
		final UndoController owner;
		final boolean undo;
		Result result = Result.OTHER;
		DependencyHistoryFeedback blocked;
		String key;

		Request(UndoController owner, boolean undo) {
			this.owner = owner;
			this.undo = undo;
		}
	}

	DependencyHistoryFeedback() { }

	public static Result replay(UndoController owner, boolean undo, Runnable replay, JLabel label) {
		var request = new Request(owner, undo);
		ScopedValue.where(REQUEST, request).run(replay);
		if (request.blocked != null && label != null)
			request.blocked.show(label, Messages.getString(request.key));
		return request.result;
	}

	private static boolean matches(UndoController owner, boolean undo) {
		return REQUEST.isBound() && REQUEST.get().owner == owner && REQUEST.get().undo == undo;
	}

	void refused(UndoController owner, boolean undo, boolean locked) {
		if (!matches(owner, undo)) return;
		var request = REQUEST.get();
		request.result = Result.REFUSED;
		request.blocked = this;
		request.key = locked ? "Message.dependencyHistoryLocked" : "Message.dependencyHistoryBlocked";
	}

	void applied(UndoController owner, boolean undo) {
		if (matches(owner, undo)) REQUEST.get().result = Result.APPLIED;
		resolve(false);
	}

	void discarded() { resolve(true); }

	// Each live label owns its notice, not vice versa through the undo stack. Replacing a
	// notice invalidates the old receipt even when the replacement has identical wording.
	private Set<Notice> notices;

	private static final class Notice {
		final JLabel label;
		final String message;
		String previous;

		Notice(JLabel label, String message) {
			this.label = label;
			this.message = message;
			previous = showing(label) ? ((Notice) label.getClientProperty(Notice.class)).previous : label.getText();
		}

		void restore() {
			if (label.getClientProperty(Notice.class) != this) return;
			label.putClientProperty(Notice.class, null);
			if (message.equals(label.getText())) label.setText(previous);
		}
	}

	private void show(JLabel label, String message) {
		var notice = new Notice(label, message);
		synchronized (this) {
			if (notices == null) notices = Collections.newSetFromMap(new WeakHashMap<>());
			notices.add(notice);
		}
		label.putClientProperty(Notice.class, notice);
		label.setText(message);
	}

	private void resolve(boolean discarded) {
		Set<Notice> pending;
		synchronized (this) {
			if (notices == null) return;
			pending = notices;
			notices = null;
		}
		// die() may run under the history lock. Detach now, restore on the EDT after release.
		Runnable restore = () -> pending.forEach(Notice::restore);
		if (discarded || !SwingUtilities.isEventDispatchThread()) SwingUtilities.invokeLater(restore);
		else restore.run();
	}

	public static boolean showing(JLabel label) {
		return label.getClientProperty(Notice.class) instanceof Notice notice && notice.message.equals(label.getText());
	}

	public static void setMessage(JLabel label, String message) {
		label.putClientProperty(Notice.class, null);
		label.setText(message);
	}

	/** A withdrawn warning must not reappear after the history notice is resolved. */
	public static void clearMessageIfEquals(JLabel label, String message, String ready) {
		if (message == null) return;
		if (showing(label)) {
			var notice = (Notice) label.getClientProperty(Notice.class);
			if (message.equals(notice.previous)) notice.previous = ready;
		} else if (message.equals(label.getText())) setMessage(label, ready);
	}
}
