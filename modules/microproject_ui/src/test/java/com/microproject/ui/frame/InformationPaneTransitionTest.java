/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

	/** #3544: real imported multiline names are not uncommitted input. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void importedMultilineNamesDoNotBecomeDrafts(boolean resources) throws Exception {
		try (var fx = new HeadlessDocumentFixture(ChoosingManager::new, "Host")) {
			var gm = (ChoosingManager) fx.manager;
			var state = new java.util.concurrent.atomic.AtomicReference<MultilinePane>();
			var added = new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
			HeadlessDocumentFixture.onEdt(() -> {
				var imported = importMultilineNames();
				var frame = gm.addProjectFrame(imported);
				gm.setCurrentFrame(frame);
				added.set(frame);
			});
			HeadlessDocumentFixture.onEdt(() -> {
				assertTrue(added.get().activateView(resources ? MenuActionConstants.ACTION_RESOURCES : MenuActionConstants.ACTION_GANTT));
			});
			HeadlessDocumentFixture.onEdt(() -> {
				var frame = added.get();
				var imported = frame.getProject();
				String original = "First\nSecond";
				var model = resources ? imported.getResourceModel() : imported.getTaskModel();
				Object target = resources
					? imported.getResourcePool().getResourceList().stream().filter(r -> original.equals(r.getName())).findFirst().orElseThrow()
					: imported.getTaskList().stream().filter(t -> original.equals(t.getName())).findFirst().orElseThrow();
				Object other = resources
					? imported.getResourcePool().getResourceList().stream().filter(r -> "Other".equals(r.getName())).findFirst().orElseThrow()
					: imported.getTaskList().stream().filter(t -> "Other".equals(t.getName())).findFirst().orElseThrow();
				var node = (com.microproject.node.Node) model.search(target);
				var otherNode = (com.microproject.node.Node) model.search(other);
				var sheet = frame.getTopSpreadSheet();
				int firstRow = sheet.taskNodeToViewRow(node), otherRow = sheet.taskNodeToViewRow(otherNode);
				assertTrue(firstRow >= 0 && otherRow >= 0 && firstRow != otherRow);
				sheet.setRowSelectionInterval(firstRow, firstRow);
				imported.getUndoController().discardAllEdits();
				var dirty = imported.captureDirtyState();
				long revision = imported.getMutationState().revision();
				frame.toggleInformationPane();
				var input = paneInput(frame);
				assertNotNull(input);
				assertEquals("First Second", input.getText(), "JTextField's displayed single-line representation");
				assertFalse(frame.hasInformationDraft(), "opening an imported multiline name is not typing");
				assertFalse(paneButton(frame, "apply").isEnabled());
				assertFalse(paneButton(frame, "discard").isEnabled());
				assertTrue(frame.mayCloseWithDrafts());
				assertEquals(0, gm.prompts, "read-only visit must not ask to settle a draft");
				state.set(new MultilinePane(imported, frame, target, other, firstRow, otherRow, input, dirty, revision));
				sheet.setRowSelectionInterval(otherRow, otherRow);
				assertSame(otherNode, sheet.singleSelectedNode());
			});
			var p = state.get();
			HeadlessDocumentFixture.onEdt(() -> {
				var input = p.input();
				var imported = p.project();
				var frame = p.frame();
				assertEquals("Other", input.getText());
				assertFalse(frame.hasInformationDraft());
				assertEquals("First\nSecond", objectName(p.target()));
				assertEquals(p.dirty(), imported.captureDirtyState());
				assertEquals(p.revision(), imported.getMutationState().revision());
				assertFalse(imported.getUndoController().canUndo());
				assertEquals(0, gm.prompts);

				frame.getTopSpreadSheet().setRowSelectionInterval(p.firstRow(), p.firstRow());
			});
			HeadlessDocumentFixture.onEdt(() -> {
				var frame = p.frame();
				var imported = p.project();
				var input = p.input();
				String original = "First\nSecond";
				assertEquals("First Second", input.getText());
				input.setText("Deliberate rename");
				assertTrue(frame.hasInformationDraft());
				var draft = frame.captureDrafts();
				assertEquals(original, draft.pane().original(), "raw compare-and-write source");
				frame.restoreDrafts(draft);
				assertEquals("Deliberate rename", input.getText());
				assertTrue(frame.hasInformationDraft());
				assertTrue(paneButton(frame, "apply").isEnabled());
				assertTrue(paneButton(frame, "discard").isEnabled());
				input.setText("First Second");
				assertFalse(frame.hasInformationDraft(), "returning to the initial display cancels the edit");
				assertFalse(paneButton(frame, "apply").isEnabled());
				assertFalse(paneButton(frame, "discard").isEnabled());
				assertEquals(original, objectName(p.target()));
				input.setText("Deliberate rename");
				gm.choice = InformationPane.APPLY;
				assertTrue(frame.finishInformationEdit(), "apply must compare with raw model name, not the flattened display");
				assertEquals("Deliberate rename", objectName(p.target()));
				assertEquals("Other", objectName(p.other()));
				assertFalse(frame.hasInformationDraft());
				assertEquals(1, gm.prompts);
				assertTrue(imported.getUndoController().canUndo());
				imported.getUndoController().undo();
			});
			HeadlessDocumentFixture.onEdt(() -> {
				var frame = p.frame();
				var input = p.input();
				var imported = p.project();
				String original = "First\nSecond";
				assertEquals(original, objectName(p.target()));
				assertEquals("First Second", input.getText());
				assertFalse(frame.hasInformationDraft(), "Undo restores the raw newline without creating a draft");

				// A draft restored after an external rename must keep both original baselines.
				input.setText("Concurrent name");
				var saved = frame.captureDrafts();
				if (p.target() instanceof com.microproject.model.task.NormalTask task) task.setName("Concurrent name");
				else ((com.microproject.model.resource.ResourceImpl) p.target()).setName("Concurrent name");
				var afterExternal = imported.captureDirtyState();
				long afterExternalRevision = imported.getMutationState().revision();
				frame.restoreDrafts(saved);
				assertTrue(frame.hasInformationDraft(), "a rebuild must not silently accept a stale edit");
				assertEquals(original, frame.captureDrafts().pane().original());
				assertEquals("Concurrent name", input.getText());
				var target = com.microproject.ui.view.spreadsheet.SheetNameTarget.selected(imported,
					frame.getTopSpreadSheet(), !resources, resources);
				assertNotNull(target);
				assertFalse(target.write(original, "Cannot overwrite concurrent name"));
				gm.choice = InformationPane.DISCARD;
				assertTrue(frame.finishInformationEdit());
				assertFalse(frame.hasInformationDraft());
				assertEquals("Concurrent name", objectName(p.target()));
				assertEquals(afterExternal, imported.captureDirtyState());
				assertEquals(afterExternalRevision, imported.getMutationState().revision());
			});
		}
	}

	private record MultilinePane(Project project, DocumentFrame frame, Object target, Object other,
		int firstRow, int otherRow, JTextField input, Project.DirtyState dirty, long revision) { }

	private static String objectName(Object value) {
		return value instanceof com.microproject.model.task.NormalTask task ? task.getName()
			: ((com.microproject.model.resource.ResourceImpl) value).getName();
	}

	private static Project importMultilineNames() throws Exception {
		String xml = """
			<Project xmlns="http://schemas.microsoft.com/project">
			  <Name>Multiline names</Name><ScheduleFromStart>1</ScheduleFromStart>
			  <StartDate>2030-06-03T08:00:00</StartDate><MinutesPerDay>480</MinutesPerDay>
			  <MinutesPerWeek>2400</MinutesPerWeek><DaysPerMonth>20</DaysPerMonth><DurationFormat>7</DurationFormat>
			  <Tasks>
			    <Task><UID>1</UID><ID>1</ID><Name>First&#10;Second</Name><OutlineLevel>1</OutlineLevel><Duration>PT8H0M0S</Duration></Task>
			    <Task><UID>2</UID><ID>2</ID><Name>Other</Name><OutlineLevel>1</OutlineLevel><Duration>PT8H0M0S</Duration></Task>
			  </Tasks>
			  <Resources>
			    <Resource><UID>1</UID><ID>1</ID><Name>First&#10;Second</Name><Type>1</Type><MaxUnits>1</MaxUnits></Resource>
			    <Resource><UID>2</UID><ID>2</ID><Name>Other</Name><Type>1</Type><MaxUnits>1</MaxUnits></Resource>
			  </Resources>
			</Project>
			""";
		return new com.microproject.exchange.mpx.MspImporter().importProject(
			new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> {});
	}

	private static Project peerProject(String name) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.recalculate();
		return project;
	}

	private static JButton paneButton(Component root, String key) {
		if (root instanceof JButton button && ("informationPane." + key).equals(button.getName())) return button;
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) {
				JButton found = paneButton(child, key);
				if (found != null) return found;
			}
		}
		return null;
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
