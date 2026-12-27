/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.OpenProjectFileIdentity;

class InformationPaneTransitionTest {
	private static final class ChoosingManager extends GraphicManager {
		int choice = 2;
		int prompts;
		final java.util.List<Project> buttonOwners = new java.util.ArrayList<>();
		@Override void setButtonState(Object selected, Project project) {
			if (buttonOwners != null && project != null) buttonOwners.add(project);
			super.setButtonState(selected, project);
		}
		ChoosingManager(JPanel host) { super(host); }
		@Override int chooseInformationDraft(Component owner) { prompts++; return choice; }
	}

	@Test void sharedGanttModesResolveDraftBeforePresentationChange() throws Exception {
		try (var fx = new HeadlessDocumentFixture(ChoosingManager::new, "Before", "Other")) {
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(() -> {
				var gm = (ChoosingManager) fx.manager;
				fx.frame.toggleInformationPane();
				var input = paneInput(fx.frame);
				input.setText("Draft");
				var node = fx.frame.getTopSpreadSheet().singleSelectedNode();
				long revision = fx.project.getMutationState().revision();
				assertTrue(fx.frame.hasInformationDraft());
				assertTrue(fx.frame.activateView(MenuActionConstants.ACTION_GANTT));
				assertEquals(0, gm.prompts, "Same presentation is not a transition");
				fx.frame.activateTrackingGanttView();
				assertTrue(fx.frame.isStandardGanttViewActive());
				assertFalse(fx.frame.getGanttView().isTracking());
				fx.frame.activateTaskSheetView();
				assertTrue(fx.frame.isStandardGanttViewActive());
				assertFalse(fx.frame.getGanttView().isTaskSheet());
				assertEquals(2, gm.prompts);
				assertEquals("Draft", input.getText());
				assertEquals("Before", fx.task(0).getName());
				assertEquals(revision, fx.project.getMutationState().revision());
				assertSame(node, fx.frame.getTopSpreadSheet().singleSelectedNode());
				gm.choice = 0;
				fx.frame.activateTrackingGanttView();
				assertTrue(fx.frame.getGanttView().isTracking());
				assertEquals("Draft", fx.task(0).getName());
				assertFalse(fx.frame.hasInformationDraft());
				long appliedRevision = fx.project.getMutationState().revision();
				input.setText("Discard me"); gm.choice = 1;
				fx.frame.activateTaskSheetView();
				assertTrue(fx.frame.getGanttView().isTaskSheet());
				assertEquals("Draft", fx.task(0).getName());
				assertEquals(appliedRevision, fx.project.getMutationState().revision());
				assertFalse(fx.frame.hasInformationDraft());
				assertEquals(4, gm.prompts);
			});
		}
	}

	/** #3521: closing the question gives the focus back to the window that asked, which is not a new request. */
	@Test void theFocusReturnedByTheClosedQuestionDoesNotAskAgain() throws Exception {
		try (var fx = new HeadlessDocumentFixture(ChoosingManager::new, "Before", "Other")) {
			var gm = (ChoosingManager) fx.manager;
			var secondProject = peerProject("Second");
			var thirdProject = peerProject("Third");
			HeadlessDocumentFixture.onEdt(() -> {
				var second = gm.addProjectFrame(secondProject);
				var third = gm.addProjectFrame(thirdProject);
				gm.setCurrentFrame(fx.frame);
				fx.select(fx.task(0));
				fx.frame.toggleInformationPane();
				var input = paneInput(fx.frame);
				input.setText("Draft");
				gm.activateDocumentWindow(second);
				assertEquals(1, gm.prompts);
				gm.activateDocumentWindow(second);
				assertEquals(1, gm.prompts, "the returned focus must not ask again");
				assertSame(fx.frame, gm.getCurrentFrame());
				gm.activateDocumentWindow(fx.frame);
				gm.activateDocumentWindow(second);
				assertEquals(2, gm.prompts, "a later click must ask");
				gm.activateDocumentWindow(third);
				assertEquals(3, gm.prompts, "another document must ask");
				gm.activateDocumentWindow(fx.frame);
				assertEquals("Draft", input.getText());
				gm.choice = 1;
				gm.activateDocumentWindow(third);
				assertEquals(4, gm.prompts);
				assertSame(third, gm.getCurrentFrame());
				assertEquals("Before", fx.task(0).getName());
			});
		}
	}

	@Test void comboNewOpenAndLateFrameRegistrationRespectOriginalDocument(@TempDir Path temp) throws Exception {
		try (var fx = new HeadlessDocumentFixture(ChoosingManager::new, "Before", "Other")) {
			var gm = (ChoosingManager) fx.manager;
			var peer = peerProject("Peer");
			var late = peerProject("Late");
			var existingPath = Files.createFile(temp.resolve("existing.mpo"));
			var unopenedPath = Files.createFile(temp.resolve("unopened.mpo"));
			peer.setFileName(existingPath.toString());
			peer.setOpenedFileIdentity(OpenProjectFileIdentity.capture(existingPath.toString()));
			var callback = new AtomicInteger();
			var secondRef = new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
			var backgroundRef = new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
			HeadlessDocumentFixture.onEdt(() -> {
				var second = gm.addProjectFrame(peer);
				secondRef.set(second);
				gm.setCurrentFrame(fx.frame);
				fx.select(fx.task(0));
				fx.frame.toggleInformationPane();
				var input = paneInput(fx.frame);
				input.setText("Draft");
				long revision = fx.project.getMutationState().revision();
				long generation = gm.documentGeneration.current();
				var combo = (JComboBox<?>) ((DefaultFrameManager) gm.getFrameManager()).getProjectComboPanel().getComponent(0);
				combo.setSelectedItem(second);
				assertSame(fx.frame, gm.getCurrentFrame());
				assertSame(fx.frame, combo.getSelectedItem());
				assertEquals(1, gm.prompts, "Canceled combo must not reenter the prompt");
				assertFalse(gm.loadLocalDocument(existingPath.toString(), false, p -> callback.incrementAndGet(), false,
					OpenProjectFileIdentity.capture(existingPath.toString())));
				assertEquals(2, gm.prompts);
				assertFalse(gm.loadLocalDocument(unopenedPath.toString(), false, p -> callback.incrementAndGet(), false,
					OpenProjectFileIdentity.capture(unopenedPath.toString())));
				assertEquals(3, gm.prompts);
				assertFalse(gm.doNewProjectNoDialog(null));
				assertEquals(4, gm.prompts);
				assertEquals(2, gm.getOpenDocumentFrames().size(), "Rejected Open/New must not create a document");
				assertSame(fx.frame, gm.getCurrentFrame());
				assertSame(fx.frame, combo.getSelectedItem());
				assertEquals("Draft", input.getText());
				assertEquals("Before", fx.task(0).getName());
				assertEquals(revision, fx.project.getMutationState().revision());
				gm.buttonOwners.clear();
				late.setResourcePoolProject(true);
				var background = gm.addProjectFrame(late);
				backgroundRef.set(background);
				assertEquals(5, gm.prompts);
				assertSame(background, gm.getFrameForProject(late));
				assertSame(background, gm.addProjectFrame(late), "Repeated portfolio publication is idempotent");
				assertEquals(5, gm.prompts);
				assertEquals(generation, gm.documentGeneration.current());
				assertEquals(3, gm.getOpenDocumentFrames().size());
				assertSame(fx.frame, gm.getCurrentFrame());
				assertSame(fx.frame, combo.getSelectedItem());
			});
			// Flush the deferred initial view creation of the background document.
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(fx.frame, gm.getCurrentFrame());
				assertFalse(gm.buttonOwners.contains(late), "Inactive late document must not publish shared controls");
				var input = paneInput(fx.frame);
				var combo = (JComboBox<?>) ((DefaultFrameManager) gm.getFrameManager()).getProjectComboPanel().getComponent(0);
				var second = secondRef.get();
				var background = backgroundRef.get();
				gm.choice = 0;
				combo.setSelectedItem(second);
				assertSame(second, gm.getCurrentFrame());
				assertSame(second, combo.getSelectedItem());
				assertEquals("Draft", fx.task(0).getName());
				assertEquals(6, gm.prompts);
				gm.setCurrentFrame(fx.frame);
				input.setText("Discard me"); gm.choice = 1;
				combo.setSelectedItem(background);
				assertSame(background, gm.getCurrentFrame());
				assertSame(background, combo.getSelectedItem());
				assertEquals("Draft", fx.task(0).getName());
				assertEquals(7, gm.prompts);
			});
			HeadlessDocumentFixture.onEdt(() -> assertEquals(0, callback.get(), "Rejected existing/new open must not publish completion"));
		}
	}

	@Test void linkedNavigationRejectsExistingAndUnregisteredTargetsWithoutDoublePrompt() throws Exception {
		try (var fx = new HeadlessDocumentFixture(ChoosingManager::new, "Before")) {
			var gm = (ChoosingManager) fx.manager;
			var peer = peerProject("Peer");
			var absent = peerProject("Absent");
			HeadlessDocumentFixture.onEdt(() -> {
				var second = gm.addProjectFrame(peer);
				gm.setCurrentFrame(fx.frame);
				fx.select(fx.task(0));
				fx.frame.toggleInformationPane();
				var input = paneInput(fx.frame);
				input.setText("Draft");
				var existing = new com.microproject.model.task.DefaultSubProj() {
					private static final long serialVersionUID = 1L;
					@Override public Project getSubproject() { return peer; }
				};
				var missing = new com.microproject.model.task.DefaultSubProj() {
					private static final long serialVersionUID = 1L;
					@Override public Project getSubproject() { return absent; }
				};
				assertFalse(gm.activateSubproject(existing));
				assertSame(fx.frame, gm.getCurrentFrame());
				assertEquals(1, gm.prompts);
				assertFalse(gm.activateSubproject(missing));
				assertEquals(2, gm.prompts);
				assertNull(gm.getFrameForProject(absent));
				assertSame(fx.frame, gm.getCurrentFrame());
				assertEquals("Draft", input.getText());
				assertEquals("Before", fx.task(0).getName());
				gm.choice = 0;
				assertTrue(gm.activateSubproject(existing));
				assertSame(second, gm.getCurrentFrame());
				assertEquals(3, gm.prompts);
				assertEquals("Draft", fx.task(0).getName());
			});
			absent.dispose();
		}
	}

	@Test void aCanceledReportDoesNotEnterRecentHistory() throws Exception {
		try (var fx = new HeadlessDocumentFixture(ChoosingManager::new, "Before")) {
			var gm = (ChoosingManager) fx.manager;
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(() -> {
				var charts = gm.getAction(MenuActionConstants.ACTION_CHARTS);
				charts.actionPerformed(new java.awt.event.ActionEvent(gm, java.awt.event.ActionEvent.ACTION_PERFORMED, "charts"));
				assertEquals(java.util.List.of(MenuActionConstants.ACTION_CHARTS), gm.recentReports.actionIds);
				fx.frame.toggleInformationPane();
				var input = paneInput(fx.frame);
				input.setText("Draft");
				var report = gm.getAction(MenuActionConstants.ACTION_REPORT);
				report.actionPerformed(new java.awt.event.ActionEvent(gm, java.awt.event.ActionEvent.ACTION_PERFORMED, "report"));
				assertEquals(1, gm.prompts);
				assertTrue(fx.frame.isStandardGanttViewActive());
				assertEquals("Draft", input.getText());
				assertEquals("Before", fx.task(0).getName());
				assertEquals(java.util.List.of(MenuActionConstants.ACTION_CHARTS), gm.recentReports.actionIds);
				gm.choice = 1;
				report.actionPerformed(new java.awt.event.ActionEvent(gm, java.awt.event.ActionEvent.ACTION_PERFORMED, "report"));
				assertEquals(2, gm.prompts);
				assertEquals(MenuActionConstants.ACTION_REPORT, fx.frame.getTopViewId());
				assertEquals(java.util.List.of(MenuActionConstants.ACTION_REPORT, MenuActionConstants.ACTION_CHARTS),
					gm.recentReports.actionIds);
				assertFalse(fx.frame.hasInformationDraft());
			});
		}
	}

	private static Project peerProject(String name) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.recalculate();
		return project;
	}

	private static JTextField paneInput(Component root) {
		if (root instanceof JTextField field && "informationPane.name".equals(field.getName())) return field;
		if (root instanceof Container parent) for (var child : parent.getComponents()) {
			var found = paneInput(child);
			if (found != null) return found;
		}
		return null;
	}
}
