/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;

import com.microproject.model.task.Portfolio;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

/**
 * Closes documents: the request, the frame it leaves and the recovery snapshot it no longer needs.
 * Extracted MPO files belong to the window, so {@link GraphicManager} releases those.
 */
final class DocumentCloseCommands {
	private final GraphicManager manager;

	/** What the core close job asks the window before it removes a project. */
	final ProjectFactory.CloseView closeView = new ProjectFactory.CloseView() {
		private boolean answered;

		@Override public boolean hasUncommittedEdit(Project project) {
			// A warm rebuild can replace this editor owner while reusing Project.
			// The old manager may not approve a close for the replacement's UI.
			if (manager.cleanedUp || manager.frameManager == null || !manager.frameManager.isActive()) return true;
			DocumentFrame frame = manager.getFrameForProject(project);
			if (frame != null && (frame.hasDraft() || sheets(frame).anyMatch(SpreadSheet::isEditing))) return true;
			return linkedEditorFrames(project).anyMatch(owner ->
				sheets(owner).anyMatch(sheet -> editingLinkedTask(sheet, project)));
		}
		@Override public WorkspaceSetting captureWorkspace(Project project) {
			DocumentFrame frame = manager.getFrameForProject(project);
			return frame == null ? null : frame.createWorkspace(SavableToWorkspace.VIEW);
		}
		/** A warning can follow the answer, so only the end of all of them gives the focus back for good. */
		@Override public <T> T whileAsking(Project project, Supplier<T> questions) {
			DocumentFrame frame = manager.getFrameForProject(project);
			if (frame == null && displaysLinkedProject(manager.getCurrentFrame(), project))
				frame = manager.getCurrentFrame();
			answered = false;
			manager.focusedWhileAsking = null;
			try {
				return GraphicManager.askingBeforeClose(questions);
			} finally {
				if (answered && frame != null) manager.expectFocusAfterQuestion(frame);
				manager.followWindowFocusedWhileAsking();
			}
		}
		@Override public void questionAnswered(Project project) {
			answered = true;
		}
	};

	/** Opening another file of the same name can replace, and so close, an open document. */
	final Portfolio.ReplacementGuard replacementGuard = new Portfolio.ReplacementGuard() {
		@Override public boolean mayReplace(Project open) {
			DocumentFrame frame = manager.getFrameForProject(open);
			// A file can be dropped while a cell is open, and the questions do not close its editor. Confirm it as
			// leaving the cell does: an editor that stays open keeps the document, and one that rejects its text
			// warns and drops it (a date).
			if (frame != null && !sheets(frame).allMatch(
					sheet -> !sheet.isEditing() || sheet.getCellEditor().stopCellEditing())) return false;
			// A linked child has no frame of its own. Confirm only its active task cell,
			// leaving the master's and other linked children's input untouched.
			if (!GraphicManager.askingBeforeClose(() -> manager.getOpenDocumentFrames().stream()
					.filter(owner -> owner != frame && displaysLinkedProject(owner, open))
					.flatMap(DocumentCloseCommands::sheets)
					.filter(sheet -> editingLinkedTask(sheet, open))
					.allMatch(sheet -> sheet.getNodeAtViewRow(sheet.getEditingRow()) != null
						&& sheet.getCellEditor() != null && sheet.getCellEditor().stopCellEditing())))
				return false;
			return settleInput(frame);
		}
		@Override public ProjectFactory.CloseView closeView(Project open) {
			return manager.getFrameForProject(open) != null || manager.getOpenDocumentFrames().stream()
				.anyMatch(frame -> displaysLinkedProject(frame, open)) ? closeView : null;
		}
	};

	DocumentCloseCommands(GraphicManager manager) {
		this.manager = manager;
	}

	private static Stream<SpreadSheet> sheets(DocumentFrame frame) {
		var lowerView = frame.getActiveBottomView();
		return Stream.of(frame.getTopSpreadSheet(), lowerView == null ? null : lowerView.getSpreadSheet())
			.filter(Objects::nonNull);
	}

	/** A loaded reference in the actual outline can expose the child's own tasks in this frame. */
	private static boolean displaysLinkedProject(DocumentFrame frame, Project child) {
		if (frame == null || frame.getProject() == null || frame.getProject() == child)
			return false;
		for (var tasks = frame.getProject().getTaskOutlineIterator(); tasks.hasNext();) {
			if (tasks.next() instanceof SubProj reference && reference.getSubproject() == child)
				return true;
		}
		return false;
	}

	/** A delayed close must consult every live frame that can still accept input for this child. */
	private static Stream<DocumentFrame> linkedEditorFrames(Project project) {
		return GraphicManager.getGraphicManagers().stream()
			.filter(owner -> !owner.cleanedUp && owner.frameManager != null && owner.frameManager.isActive())
			.flatMap(owner -> owner.getOpenDocumentFrames().stream())
			.filter(frame -> displaysLinkedProject(frame, project));
	}

	private static boolean editingLinkedTask(SpreadSheet sheet, Project project) {
		if (!sheet.isEditing()) return false;
		var node = sheet.getNodeAtViewRow(sheet.getEditingRow());
		// If the view's editing row has lost its identity, the close cannot safely assume
		// that the unconfirmed input belongs to some other task.
		return node == null || node.getImpl() instanceof Task task && task.getOwningProject() == project;
	}

	void close(Project project){
		if (settleInput(manager.getFrameForProject(project))) requestClose(project);
	}

	/** Every close of a document settles the input that is not in the project yet, before the save prompt. */
	private boolean settleInput(DocumentFrame frame) {
		if (frame != null && !GraphicManager.settleDraftsBeforeClose(List.of(frame))) return false;
		manager.finishDrawingTexts();
		return true;
	}

	private void requestClose(Project project) {
		manager.projectFactory.removeProject(project, true, true, true, closeView);
	}

	/** Routes a secondary desktop window close request through normal project close handling. */
	void closeWindow(DocumentFrame frame) {
		if (frame == null || frame.getProject() == null)
			return;
		// A secondary title-bar close can be the first command received by a
		// manager created through an alternate startup path.  Establish the same
		// session/job-queue context used by ribbon and menu commands before the
		// asynchronous project-removal job is built.
		manager.getJobQueue();
		manager.setMeAsLastGraphicManager();
		Project project = frame.getProject();
		if (!settleInput(frame)) return;
		boolean unregisteredClean = !project.needsSaving()
			&& manager.projectFactory.findFromId(project.getUniqueId()) != project;
		requestClose(project);
		// A freshly constructed secondary document may not yet be registered in
		// the portfolio.  In that case removeProject has no delete event to drive
		// the normal frame listener, but a clean document is safe to close now.
		if (unregisteredClean) {
			release(project);
			Runnable removeFrame = () -> manager.getFrameManager().removeFrame(frame);
			if (SwingUtilities.isEventDispatchThread())
				removeFrame.run();
			else
				SwingUtilities.invokeLater(removeFrame);
		}
	}

	void removeFrame(Project project) {
		String tabId = GraphicManager.getTabIdForProject(project);
		DocumentFrame frame = manager.getFrameForProject(project);
		if (frame!=null){
			boolean activeDocumentWasClosed = false;

			if (manager.getCurrentFrame() == frame){
		    	frame.setVisible(false);

				List<DocumentFrame> openFrames = manager.getOpenDocumentFrames();
			    if (openFrames.size()<=1) {
			    	frame.refreshViewButtons(false); // disable old buttons
				    activeDocumentWasClosed = true;
			        manager.setEnabledDocumentMenuActions(false);
			    } else{
			        DocumentFrame current;
			        int index=0;
			        for (Iterator<DocumentFrame> i=openFrames.iterator();i.hasNext();index++){
			            current=i.next();
			            if (tabId.equals(GraphicManager.getTabIdForProject(current.getProject())))
			                break;
			        }
					manager.setCurrentFrame(openFrames.get((index==0)?1:index-1));
			    }
			}
			project.removeProjectListener(frame);
			frame.removeNamedFrameListener(manager); // main frame listens to changes in selection

			manager.getFrameManager().removeFrame(frame);
			if (activeDocumentWasClosed) {
				manager.setTitle(false);
				manager.updateRibbonContext(null);
			}
			frame.onClose();
			manager.forgetFocusAfterQuestion(frame);
		}
		// Detach the retired history listener from every surviving view of this pool,
		// including an inactive document or a different window manager.
		for (DocumentFrame survivor : List.copyOf(manager.getOpenDocumentFrames())) {
			if (survivor != frame && survivor.getProject() != null
					&& survivor.getProject().getResourcePool() == project.getResourcePool())
				survivor.refreshUndoButtonsSafely();
		}
		manager.getMenuManager().setActionEnabled(GraphicManager.ACTION_OPEN_PROJECT,true); // no matter what, you can open a project after closing, since if you closed resource pool you can open after
		manager.getMenuManager().setActionEnabled(GraphicManager.ACTION_RECENT_PROJECTS,true);
	}

	/** The close is certain only here: until the save prompt is answered the document keeps its recovery snapshot and extracted files. */
	void release(Project project) {
		// Recovery retirement uses the exact model, even if its ID has already been reused.
		manager.autoRecoveryManager.discard(project);
		// Subprojects do not always have a DocumentFrame; release their MPOF
		// extraction ownership at the project-removal boundary as well.
		manager.closeProjectArtifacts(project);
	}
}
