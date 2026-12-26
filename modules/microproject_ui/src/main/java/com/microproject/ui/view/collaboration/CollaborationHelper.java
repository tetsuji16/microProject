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
package com.microproject.ui.view.collaboration;

import java.awt.Component;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.CollaborationLockUnavailableException;
import com.microproject.node.Node;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.ui.util.PopupDialogSupport;

public final class CollaborationHelper {
	private static final Logger logger = Logger.getLogger(CollaborationHelper.class.getName());

	private CollaborationHelper() {
	}

	public static Task toTask(Object value) {
		if (value instanceof Task) {
			return (Task) value;
		}
		if (value instanceof Assignment) {
			return ((Assignment) value).getTask();
		}
		if (value instanceof Node) {
			return toTask(((Node) value).getImpl());
		}
		return null;
	}

	public static boolean tryLockObject(Project project, Object value, Component parent, String actionLabel) {
		if (project == null) {
			project = getProject(value);
		}
		if (project == null || project.getCollaborationSession() == null) {
			return true;
		}
		Task task = toTask(value);
		if (task == null) {
			return true;
		}
		return tryAcquireTasks(project.getCollaborationSession(), Collections.singletonList(task), parent, actionLabel);
	}

	public interface EditorReservation extends AutoCloseable {
		void retain();
		@Override void close();
	}

	/** A successful reservation is retained only if the destination editor opens. */
	public static EditorReservation reserveTaskEditor(Object value, Component parent) {
		Task task = toTask(value);
		Project project = getProject(value);
		CollaborationSession session = project == null ? null : project.getCollaborationSession();
		if (session == null || task == null) return new EditorReservation() {
			public void retain() {}
			public void close() {}
		};
		try {
			var reservation = session.reserveTaskEditor(task);
			if (reservation != null) return new EditorReservation() {
				public void retain() { reservation.retain(); }
				public void close() { reservation.close(); }
			};
			String warning = Messages.format("Collaboration.TaskNotChangedLocked", task.getName(), session.describeLockOwner(task));
			SwingUtilities.invokeLater(() -> Alert.warn(warning, parent));
		} catch (CollaborationLockUnavailableException e) {
			SwingUtilities.invokeLater(() -> Alert.warn(Messages.getString("Collaboration.LockBusy"), parent));
		}
		return null;
	}

	/**
	 * Undo and Redo write the tasks of their history step, so they need the same shared-edit locks as the
	 * edit itself. A refusal warns once and leaves the model and the history cursor alone (#2450).
	 * A step that does not name its tasks is not checked here.
	 */
	public static boolean tryLockHistoryStep(Project project, com.microproject.undo.UndoController controller, boolean undo,
			Component parent) {
		if (project == null || controller == null || project.getCollaborationSession() == null)
			return true;
		java.util.Set<Task> tasks = com.microproject.undo.UndoEditTargets.tasksOf(controller.nextEdit(undo));
		if (tasks == null || tasks.isEmpty())
			return true;
		return tryAcquireTasks(project.getCollaborationSession(), tasks, parent, undo ? "undo" : "redo");
	}

	/**
	 * Applies the task sheet's edit rule to a dialog field before it commits: the edited task (or every task of a
	 * multiple selection) must be editable in the shared session. A refusal warns once and changes nothing (#2455).
	 */
	public static boolean tryLockFieldTarget(com.microproject.field.ObjectRef objectRef, Component parent, String actionLabel) {
		if (objectRef == null)
			return true;
		if (objectRef.getCollection() != null)
			return tryLockNodes(null, new ArrayList<>(objectRef.getCollection()), parent, actionLabel);
		Object target = objectRef.getNode() != null ? objectRef.getNode() : objectRef.getObject();
		return tryLockObject(null, target, parent, actionLabel);
	}

	public static Project getProject(Object value) {
		Task task = toTask(value);
		return task == null ? null : task.getProject();
	}

	public static boolean tryLockNodes(Project project, List<?> nodes, Component parent, String actionLabel) {
		if (nodes == null) {
			return true;
		}
		List<Task> tasks = new ArrayList<>();
		for (Object value : nodes) {
			if (project == null) {
				project = getProject(value);
			}
			Task task = toTask(value);
			if (task != null) {
				tasks.add(task);
			}
		}
		if (project == null || project.getCollaborationSession() == null) {
			return true;
		}
		return tryAcquireTasks(project.getCollaborationSession(), tasks, parent, actionLabel);
	}

	private static boolean tryAcquireTasks(CollaborationSession session, Iterable<Task> tasks, Component parent, String actionLabel) {
		Task blockedTask;
		try {
			blockedTask = session.tryAcquireTasks(tasks);
		} catch (CollaborationLockUnavailableException e) {
			logger.log(Level.FINE, "Collaboration lock busy; refused: {0}", actionLabel);
			SwingUtilities.invokeLater(() -> Alert.warn(Messages.getString("Collaboration.LockBusy"), parent));
			return false;
		}
		if (blockedTask == null) {
			return true;
		}
		String warning;
		try {
			String owner = session.describeLockOwner(blockedTask);
			logger.log(Level.FINE, "Task locked by another user; refused: {0}", actionLabel);
			warning = Messages.format("Collaboration.TaskNotChangedLocked", blockedTask.getName(), owner);
		} catch (CollaborationLockUnavailableException e) {
			warning = Messages.getString("Collaboration.LockBusy");
		}
		String finalWarning = warning;
		// Let the command return its semantic REJECTED outcome before the modal
		// warning enters Swing's nested event loop. This keeps diagnostics and
		// callers observable while the user-facing rejection is still open.
		SwingUtilities.invokeLater(() -> Alert.warn(finalWarning, parent));
		return false;
	}

	public static int checkBeforeSave(CollaborationSession session, Component parent) {
		if (!session.requiresSaveConfirmation()) {
			return CollaborationSession.SAVE_PROCEED;
		}
		Object[] options = new Object[] { Messages.getString("Collaboration.SaveCopy"), Messages.getString("ButtonText.Cancel") };
		int result = PopupDialogSupport.showOptionDialog(parent,
			Messages.getString("Collaboration.ExternalChangeMessage"),
			Messages.getString("Collaboration.ExternalChangeTitle"), JOptionPane.DEFAULT_OPTION,
			JOptionPane.WARNING_MESSAGE, null, options, options[0], JOptionPane.CANCEL_OPTION);
		return result == 0 ? CollaborationSession.SAVE_AS_COPY : CollaborationSession.SAVE_CANCEL;
	}
}
