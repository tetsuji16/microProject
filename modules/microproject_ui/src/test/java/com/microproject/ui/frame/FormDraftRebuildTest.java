/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_DETAILS_FORM;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_FORM;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextField;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.i18n.Messages;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.options.EditOption;
import com.microproject.preference.GlobalPreferences;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.workspace.SavableToWorkspace;

/** Issue #3532: a rebuilt screen shows the input that the forms of the old screen had not confirmed. */
class FormDraftRebuildTest {
	/** No route of a rebuild may ask: every question would answer "keep", and is counted. */
	private static final class CountingManager extends GraphicManager {
		static int questions;
		CountingManager(JPanel host) { super(host); }
		@Override boolean confirmTaskFormDiscard(TaskFormView form) { questions++; return false; }
		@Override int chooseInformationDraft(Component owner) { questions++; return 2; }
	}

	private final ProjectFactory previousFactory = ProjectFactory.getInstance();
	private final boolean previousClientSide = Environment.isClientSide();
	private final JobQueue previousQueue = SessionFactory.getInstance().getJobQueue();
	private final Locale previousLocale = Locale.getDefault();
	private final Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);
	private final Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
	private final List<GraphicManager> rebuilt = new ArrayList<>();
	private Field factoryField;

	@BeforeEach
	void isolatePortfolio() throws Exception {
		factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		factoryField.set(null, ProjectFactory.createInstance());
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		Environment.setClientSide(true);
		CountingManager.questions = 0;
		speak(Locale.US);
	}

	@AfterEach
	void restoreProcessState() throws Exception {
		for (GraphicManager manager : rebuilt)
			HeadlessDocumentFixture.onEdt(manager::cleanUpForWorkspaceRebuild);
		HeadlessDocumentFixture.onEdt(() -> { });
		WorkspaceTransferStore.clear();
		Locale.setDefault(previousLocale);
		Locale.setDefault(Locale.Category.FORMAT, previousFormat);
		Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
		Messages.reset();
		new GlobalPreferences().applyFormatPreferences();
		Environment.setClientSide(previousClientSide);
		UiDispatch.setDispatcher(null);
		SessionFactory.getInstance().setJobQueue(previousQueue);
		factoryField.set(null, previousFactory);
	}

	@Test
	void theFormsOfEveryDocumentKeepTheirInput() throws Exception {
		try (var fx = openDocument("Before", "Other")) {
			var other = new AtomicReference<Project>();
			HeadlessDocumentFixture.onEdt(() -> {
				input(openForm(fx.frame, ACTION_TASK_FORM), "Field.name").setText("Behind");
				other.set(project("Second"));
				fx.manager.addProjectFrame(other.get());
			});
			HeadlessDocumentFixture.onEdt(() -> {
				DocumentFrame front = fx.manager.getFrameForProject(other.get());
				front.activateGanttView();
				front.getTopSpreadSheet().setRowSelectionInterval(0, 0);
				input(openForm(front, ACTION_TASK_DETAILS_FORM), "Field.wbs").setText("A.1");
				front.toggleInformationPane();
				((JTextField) named(front, "informationPane.name")).setText("Pane");
			});

			GraphicManager next = rebuild(rebuild(fx.manager, Locale.GERMANY), Locale.JAPAN);
			HeadlessDocumentFixture.onEdt(() -> {
				DocumentFrame behind = next.getFrameForProject(fx.project);
				DocumentFrame front = next.getFrameForProject(other.get());
				assertNotSame(fx.frame, behind);
				assertEquals("Behind", input(form(behind), "Field.name").getText());
				assertEquals(ACTION_TASK_DETAILS_FORM, form(front).getViewName());
				assertEquals("A.1", input(form(front), "Field.wbs").getText());
				assertEquals("Pane", ((JTextField) named(front, "informationPane.name")).getText());
				assertTrue(front.hasInformationDraft());
				assertTrue(named(front, "informationPane.apply").isEnabled());
				assertTrue(form(behind).hasDraft());
				assertEquals("Before", fx.task(0).getName(), "a rebuild does not confirm the input");
				assertFalse(fx.undo.canUndo());
			});
			assertEquals(0, CountingManager.questions);
		}
	}

	@Test
	void okAfterTheRebuildChangesOnlyTheTypedFieldAsOneStep() throws Exception {
		try (var fx = openDocument("Before", "Other")) {
			HeadlessDocumentFixture.onEdt(() -> {
				// The form follows the lead row of a multiple selection.
				fx.frame.getTopSpreadSheet().addRowSelectionInterval(1, 1);
				fx.frame.getTopSpreadSheet().addRowSelectionInterval(0, 0);
				input(openForm(fx.frame, ACTION_TASK_FORM), "Field.name").setText("After");
			});
			long duration = fx.task(0).getDuration();
			GraphicManager next = rebuild(fx.manager, Locale.JAPAN);
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = form(next.getFrameForProject(fx.project));
				pressOk(form);
				assertEquals("After", fx.task(0).getName());
				assertEquals("Other", fx.task(1).getName());
				assertEquals(duration, fx.task(0).getDuration());
				assertFalse(form.hasDraft());
				fx.undo.undo();
				assertEquals("Before", fx.task(0).getName());
				assertFalse(fx.undo.canUndo(), "the confirmed input is one step");
			});
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "ja-JP", "de-DE" })
	void inputMeansTheSameInTheNewLanguage(String language) throws Exception {
		try (var fx = openDocument("Before")) {
			boolean effortDriven = fx.task(0).isEffortDriven();
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = openForm(fx.frame, ACTION_TASK_DETAILS_FORM);
				input(form, "Field.deadline").setText("12/28/2026");
				input(form, "Field.percentComplete").setText("12.5%");
				input(form, "Field.effortDriven").setText(effortDriven ? "No" : "Yes");
			});
			GraphicManager next = rebuild(fx.manager, Locale.forLanguageTag(language));
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = form(next.getFrameForProject(fx.project));
				assertEquals(Messages.getString(effortDriven ? "Text.No" : "Text.Yes"), input(form, "Field.effortDriven").getText());
				assertNotEquals("12/28/2026", input(form, "Field.deadline").getText(), "this text would now be another day");
				pressOk(form);
				assertFalse(form.hasDraft(), () -> "OK refused " + input(form, "Field.deadline").getText() + ", "
					+ input(form, "Field.percentComplete").getText());
				assertEquals(LocalDate.of(2026, 12, 28),
					LocalDate.ofInstant(Instant.ofEpochMilli(fx.task(0).getDeadline()), ZoneOffset.UTC));
				assertEquals(0.125, ((Number) Configuration.getFieldFromId("Field.percentComplete").getValue(fx.task(0))).doubleValue(), 1e-6);
				assertNotEquals(effortDriven, fx.task(0).isEffortDriven());
			});
		}
	}

	@Test
	void aDurationKeepsItsDecimals() throws Exception {
		try (var fx = openDocument("Before")) {
			HeadlessDocumentFixture.onEdt(() ->
				input(openForm(fx.frame, ACTION_TASK_FORM), "Field.duration").setText("1.0625d"));
			GraphicManager next = rebuild(fx.manager, Locale.GERMANY);
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = form(next.getFrameForProject(fx.project));
				assertEquals("1,0625d", input(form, "Field.duration").getText());
				pressOk(form);
				assertFalse(form.hasDraft());
				assertEquals(8.5 * 3_600_000, com.microproject.datatype.Duration.millis(fx.task(0).getDuration()), 1);
			});
		}
	}

	/** Both are longer than the spelling that the field itself shows. */
	@Test
	void longNumbersKeepTheirDigits() throws Exception {
		try (var fx = openDocument("Before")) {
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = openForm(fx.frame, ACTION_TASK_DETAILS_FORM);
				input(form, "Field.duration").setText("1,234.5625d");
				input(form, "Field.percentComplete").setText("33.3333333%");
			});
			GraphicManager next = rebuild(fx.manager, Locale.GERMANY);
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = form(next.getFrameForProject(fx.project));
				assertEquals("1234,5625d", input(form, "Field.duration").getText());
				assertEquals("33,3333333%", input(form, "Field.percentComplete").getText());
				// French groups digits with a space, and a day is "jour".
				speak(Locale.FRANCE);
				input(form, "Field.duration").setText("1\u202f234,5625j");
			});
			GraphicManager last = rebuild(next, Locale.US);
			HeadlessDocumentFixture.onEdt(() ->
				assertEquals("1234.5625 days", input(form(last.getFrameForProject(fx.project)), "Field.duration").getText()));
			HeadlessDocumentFixture.onEdt(() -> {
				speak(Locale.JAPAN);
				input(form(last.getFrameForProject(fx.project)), "Field.duration").setText("1,234.5625\u65e5");
			});
			GraphicManager english = rebuild(last, Locale.US);
			HeadlessDocumentFixture.onEdt(() ->
				assertEquals("1,234.5625 days", input(form(english.getFrameForProject(fx.project)), "Field.duration").getText()));
		}
	}

	@Test
	void aFormOnAnotherRowThanTheSelectionStaysThere() throws Exception {
		try (var fx = openDocument("Before", "Other")) {
			var drafts = new AtomicReference<FormDrafts>();
			HeadlessDocumentFixture.onEdt(() -> {
				input(openForm(fx.frame, ACTION_TASK_FORM), "Field.name").setText("After");
				drafts.set(FormDrafts.take(fx.manager));
			});
			GraphicManager next = rebuild(fx.manager, Locale.JAPAN);
			HeadlessDocumentFixture.onEdt(() -> {
				DocumentFrame frame = next.getFrameForProject(fx.project);
				// As when the user selected another row and declined to discard the draft for it.
				form(frame).discardDraft();
				frame.getTopSpreadSheet().setRowSelectionInterval(1, 1);
				drafts.get().restore(next);
				TaskFormView form = form(frame);
				assertEquals("After", input(form, "Field.name").getText());
				assertEquals(1, frame.getTopSpreadSheet().getSelectedRow());
				assertFalse(named(form, "TaskForm.button.ok").isEnabled());
				frame.getTopSpreadSheet().setRowSelectionInterval(0, 0);
				assertTrue(named(form, "TaskForm.button.ok").isEnabled());
			});
			assertEquals(0, CountingManager.questions);
		}
	}

	@Test
	void aDateKeepsItsCenturyWhereTheNewLanguageShowsTwoDigits() throws Exception {
		try (var fx = openDocument("Before")) {
			HeadlessDocumentFixture.onEdt(() ->
				input(openForm(fx.frame, ACTION_TASK_DETAILS_FORM), "Field.deadline").setText("12/28/2060"));
			GraphicManager next = rebuild(fx.manager, Locale.GERMANY);
			HeadlessDocumentFixture.onEdt(() ->
				assertEquals("2060/12/28", input(form(next.getFrameForProject(fx.project)), "Field.deadline").getText()));
		}
	}

	@Test
	void unreadableInputStaysAsTyped() throws Exception {
		try (var fx = openDocument("Before")) {
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = openForm(fx.frame, ACTION_TASK_DETAILS_FORM);
				input(form, "Field.deadline").setText("soon");
				input(form, "Field.percentComplete").setText("150%");
			});
			GraphicManager next = rebuild(fx.manager, Locale.JAPAN);
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = form(next.getFrameForProject(fx.project));
				assertEquals("soon", input(form, "Field.deadline").getText());
				assertEquals("150%", input(form, "Field.percentComplete").getText());
				pressOk(form);
				assertTrue(form.hasDraft());
				assertEquals(0L, fx.task(0).getDeadline());
			});
		}
	}

	/** The task can also change after the input was read, while the options are still open. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void okStillRefusesInputTypedBeforeTheTaskChanged(boolean whileTheOptionsAreOpen) throws Exception {
		try (var fx = openDocument("Before")) {
			HeadlessDocumentFixture.onEdt(() -> {
				input(openForm(fx.frame, ACTION_TASK_DETAILS_FORM), "Field.wbs").setText("A.1");
				if (!whileTheOptionsAreOpen) fx.task(0).setName("Changed elsewhere");
			});
			GraphicManager next = rebuild(fx.manager, Locale.JAPAN,
				() -> { if (whileTheOptionsAreOpen) fx.task(0).setName("Changed elsewhere"); });
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = form(next.getFrameForProject(fx.project));
				assertEquals("A.1", input(form, "Field.wbs").getText());
				pressOk(form);
				assertTrue(form.hasDraft(), "the user has to see the changed task before confirming");
				assertNotEquals("A.1", Configuration.getFieldFromId("Field.wbs").getValue(fx.task(0)));
			});
		}
	}

	@Test
	void aNameBeingTypedIntoACellReachesItsTaskFirst() throws Exception {
		try (var fx = openDocument("Before")) {
			HeadlessDocumentFixture.onEdt(() -> {
				var sheet = fx.frame.getTopSpreadSheet();
				int column = 0;
				while (!sheet.isNameFieldColumn(column)) column++;
				assertTrue(sheet.editCellAt(0, column));
				UiComponentWalker.flatten(sheet.getEditorComponent()).stream()
					.filter(javax.swing.text.JTextComponent.class::isInstance).map(javax.swing.text.JTextComponent.class::cast)
					.findFirst().orElseThrow().setText("In the cell");
			});
			rebuild(fx.manager, Locale.JAPAN);
			assertEquals("In the cell", fx.task(0).getName());
		}
	}

	@Test
	void aFormWithoutInputShowsTheSelectedTaskAndTheSavedWorkspaceHoldsNoInput() throws Exception {
		try (var fx = openDocument("Before")) {
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = openForm(fx.frame, ACTION_TASK_FORM);
				input(form, "Field.name").setText("NotConfirmed");
				fx.manager.encodeWorkspace();
				String saved = new String((byte[]) GraphicManager.getLastWorkspace(), StandardCharsets.UTF_8);
				assertTrue(saved.contains(ACTION_TASK_FORM));
				assertFalse(saved.contains("NotConfirmed"), "the workspace is also saved with the document");
				input(form, "Field.name").setText("Before");
			});
			GraphicManager next = rebuild(fx.manager, Locale.JAPAN);
			HeadlessDocumentFixture.onEdt(() -> {
				TaskFormView form = form(next.getFrameForProject(fx.project));
				assertEquals("Before", input(form, "Field.name").getText());
				assertFalse(form.hasDraft());
			});
		}
	}

	/** Issue #3550: a document without column settings still finds the configured columns. */
	@ParameterizedTest
	@CsvSource({ "en-US, ja-JP", "ja-JP, en-US" })
	void sheetsOpenedAfterALanguageChangeHaveTheirColumns(String first, String second) throws Exception {
		speak(Locale.forLanguageTag(first));
		try (var fx = openDocument("Before")) {
			var cold = new AtomicReference<List<Integer>>();
			HeadlessDocumentFixture.onEdt(() -> cold.set(columnCounts(fx.frame)));
			assertTrue(cold.get().stream().allMatch(count -> count > 1), () -> cold.get().toString());
			HeadlessDocumentFixture.onEdt(fx.frame::activateGanttView);
			GraphicManager next = rebuild(fx.manager, Locale.forLanguageTag(second));
			var opened = new AtomicReference<Project>();
			HeadlessDocumentFixture.onEdt(() -> {
				opened.set(project("Second"));
				next.addProjectFrame(opened.get());
			});
			HeadlessDocumentFixture.onEdt(() ->
				assertEquals(cold.get(), columnCounts(next.getFrameForProject(opened.get()))));
		}
	}

	/** Issue #3550: the sheet that is on screen during the change is built again with its columns. */
	@ParameterizedTest
	@CsvSource({ "en-US, ja-JP", "ja-JP, en-US" })
	void aResourceSheetOnScreenKeepsItsColumnsThroughALanguageChange(String first, String second) throws Exception {
		speak(Locale.forLanguageTag(first));
		try (var fx = openDocument("Before")) {
			var cold = new AtomicReference<Integer>();
			HeadlessDocumentFixture.onEdt(() -> {
				fx.frame.activateView(ACTION_RESOURCES);
				cold.set(fx.frame.getTopSpreadSheet().getColumnCount());
			});
			assertTrue(cold.get() > 1);
			GraphicManager next = rebuild(fx.manager, Locale.forLanguageTag(second));
			HeadlessDocumentFixture.onEdt(() -> {
				DocumentFrame restored = next.getFrameForProject(fx.project);
				restored.activateView(ACTION_RESOURCES);
				assertEquals(cold.get(), restored.getTopSpreadSheet().getColumnCount());
			});
		}
	}

	/** Issue #3592: the column headings of the rebuilt screen are in the new language. */
	@ParameterizedTest
	@CsvSource({ "en-US, ja-JP", "ja-JP, en-US" })
	void columnHeadingsFollowTheDisplayLanguage(String first, String second) throws Exception {
		speak(Locale.forLanguageTag(first));
		try (var fx = openDocument("Before")) {
			String before = Messages.getString("Field.name");
			HeadlessDocumentFixture.onEdt(() -> assertTrue(headings(fx.frame).contains(before), headings(fx.frame)::toString));
			GraphicManager next = rebuild(fx.manager, Locale.forLanguageTag(second));
			HeadlessDocumentFixture.onEdt(() -> {
				DocumentFrame restored = next.getFrameForProject(fx.project);
				assertNotEquals(before, Messages.getString("Field.name"));
				assertTrue(headings(restored).contains(Messages.getString("Field.name")), headings(restored)::toString);
			});
		}
	}

	private static List<String> headings(DocumentFrame frame) {
		frame.activateGanttView();
		var sheet = frame.getTopSpreadSheet();
		List<String> names = new ArrayList<>();
		for (int column = 0; column < sheet.getColumnCount(); column++)
			names.add(sheet.getColumnName(column));
		return names;
	}

	/** The Gantt table and the resource sheet of a document. */
	private static List<Integer> columnCounts(DocumentFrame frame) {
		frame.activateGanttView();
		int tasks = frame.getTopSpreadSheet().getColumnCount();
		frame.activateView(ACTION_RESOURCES);
		return List.of(tasks, frame.getTopSpreadSheet().getColumnCount());
	}

    @Test
    void inactiveNetworkFilterSurvivesTwoLanguageRebuildsWithoutChangingGanttFilter() throws Exception {
        try (var fx = openDocument("Done", "Open")) {
            HeadlessDocumentFixture.onEdt(() -> {
                fx.task(0).setPercentComplete(1D);
                fx.frame.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_NETWORK);
                var network = fx.frame.getPertView();
                ((com.microproject.ui.view.model.cache.ViewNodeModelCache)network.getCache()).getViewTransformer()
                    .setUserFilterId("Filter.IncompleteTasks");
                assertEquals(List.of("Open"), visibleTaskNames(network));
                fx.frame.activateGanttView();
                fx.frame.getGanttView().getViewConfiguration().getTransform().setUserFilterId("Filter.CompletedTasks");
                assertEquals(List.of("Done"), visibleTaskNames(fx.frame.getGanttView()));
                fx.undo.discardAllEdits();
                fx.project.setGroupDirty(false);
            });
            GraphicManager next = rebuild(fx.manager, Locale.JAPAN);
            // The Network was inactive and never reopened in this intermediate session.
            GraphicManager last = rebuild(next, Locale.US);
            HeadlessDocumentFixture.onEdt(() -> {
                DocumentFrame document = last.getFrameForProject(fx.project);
                assertSame(fx.project, document.getProject());
                document.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_NETWORK);
                var network = document.getPertView();
                assertEquals("Filter.IncompleteTasks", ((com.microproject.ui.view.model.cache.ViewNodeModelCache)network.getCache())
                    .getViewTransformer().getUserFilterId());
                assertEquals(List.of("Open"), visibleTaskNames(network));
                document.activateGanttView();
                assertEquals("Filter.CompletedTasks", document.getGanttView().getViewConfiguration().getTransform().getUserFilterId());
                assertEquals(List.of("Done"), visibleTaskNames(document.getGanttView()));
                assertFalse(fx.project.isGroupDirty());
                assertFalse(fx.undo.canUndo()); assertFalse(fx.undo.canRedo());
            });
        }
    }

    @Test
    void sameSharedPoolDoesNotMakeDifferentDocumentResourceFiltersInterchangeable() throws Exception {
        try (var fx = openDocument("First task")) {
            HeadlessDocumentFixture.onEdt(() -> {
                DocumentFrame other = openSharedResourceFrame(fx);
                var first = fx.frame.getResourceView();
                var second = other.getResourceView();
                resourceFilter(first).setUserFilterId("Filter.ResourcesWork");
                resourceFilter(second).setUserFilterId("Filter.ResourcesMaterial");
                assertEquals(List.of("Work A"), visibleResourceNames(first));
                assertEquals(List.of("Material B"), visibleResourceNames(second));
                first.setSpreadsheetGridVisible(false);
                second.setSpreadsheetGridVisible(true);
                var foreign = first.createWorkspace(SavableToWorkspace.VIEW);
                fx.undo.discardAllEdits(); fx.project.setGroupDirty(false); other.getProject().setGroupDirty(false);
                second.restoreWorkspace(foreign, SavableToWorkspace.VIEW);
                assertEquals("Filter.ResourcesMaterial", resourceFilter(second).getUserFilterId());
                assertEquals(List.of("Material B"), visibleResourceNames(second));
                assertFalse(second.isSpreadsheetGridVisible(), "legacy layout is still restored");
                assertEquals(List.of("Work A"), visibleResourceNames(first));
                assertFalse(fx.project.isGroupDirty()); assertFalse(other.getProject().isGroupDirty());
                assertFalse(fx.undo.canUndo());
            });
        }
    }

    @Test
    void mismatchedOuterDocumentWorkspaceSuppressesOnlyTheFilter() throws Exception {
        try (var fx = openDocument("First task")) {
            HeadlessDocumentFixture.onEdt(() -> {
                DocumentFrame other = openSharedResourceFrame(fx);
                var sheet = other.getResourceView();
                resourceFilter(sheet).setUserFilterId("Filter.ResourcesMaterial");
                sheet.setSpreadsheetGridVisible(false);
                var wrongOuter = (DocumentFrame.Workspace)other.createWorkspace(SavableToWorkspace.VIEW);
                // The inner sheet snapshot genuinely belongs to this cache. Only the outer
                // workspace owner is wrong, so its filter must be rejected independently.
                wrongOuter.setProjectId(fx.project.getUniqueId());
                resourceFilter(sheet).setUserFilterId("Filter.ResourcesWork");
                sheet.setSpreadsheetGridVisible(true);
                fx.undo.discardAllEdits(); fx.project.setGroupDirty(false); other.getProject().setGroupDirty(false);
                other.restoreWorkspace(wrongOuter, SavableToWorkspace.VIEW);
                assertSame(sheet, other.getResourceView());
                assertEquals("Filter.ResourcesWork", resourceFilter(sheet).getUserFilterId());
                assertEquals(List.of("Work A"), visibleResourceNames(sheet));
                assertFalse(sheet.isSpreadsheetGridVisible(), "legacy layout is still restored");
                assertFalse(fx.project.isGroupDirty()); assertFalse(other.getProject().isGroupDirty());
                assertFalse(fx.undo.canUndo());
                // A matching outer snapshot must still work after the mismatched scope closes.
                wrongOuter.setProjectId(other.getProject().getUniqueId());
                other.restoreWorkspace(wrongOuter, SavableToWorkspace.VIEW);
                assertEquals("Filter.ResourcesMaterial", resourceFilter(sheet).getUserFilterId());
                assertEquals(List.of("Material B"), visibleResourceNames(sheet));
            });
        }
    }

    private static DocumentFrame openSharedResourceFrame(HeadlessDocumentFixture fx) {
        var pool = fx.project.getResourcePool();
        var work = (com.microproject.model.resource.ResourceImpl)pool.createScriptedResource();
        work.setName("Work A"); work.setResourceType(com.microproject.model.resource.ResourceType.WORK);
        var material = (com.microproject.model.resource.ResourceImpl)pool.createScriptedResource();
        material.setName("Material B"); material.setResourceType(com.microproject.model.resource.ResourceType.MATERIAL);
        Project sibling = Project.createProject(pool, fx.undo);
        sibling.setLocal(true); sibling.setName("Shared pool sibling"); sibling.initialize(false, false);
        sibling.createScriptedTask().setName("Sibling task"); sibling.recalculate();
        ProjectFactory.getInstance().addProject(sibling, false, false);
        assertSame(pool, sibling.getResourcePool());
        assertNotEquals(fx.project.getUniqueId(), sibling.getUniqueId());
        assertTrue(pool.getProjects().stream().anyMatch(project -> project == fx.project));
        assertTrue(pool.getProjects().stream().anyMatch(project -> project == sibling));
        DocumentFrame other = fx.manager.addProjectFrame(sibling);
        fx.frame.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES);
        other.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES);
        return other;
    }

    private static com.microproject.node.transform.ViewTransformer resourceFilter(com.microproject.ui.view.views.ResourceView view) {
        return ((com.microproject.ui.view.model.cache.ViewNodeModelCache)view.getCache()).getViewTransformer();
    }

    private static List<String> visibleResourceNames(com.microproject.ui.view.views.ResourceView view) {
        List<String> result = new ArrayList<>();
        for (var node : view.getCache().getVisibleNodes().getProjectionIndex().nodes())
            if (node.getNode().getImpl() instanceof com.microproject.model.resource.Resource resource) result.add(resource.getName());
        return result;
    }

    private static List<String> visibleTaskNames(com.microproject.ui.view.views.BaseView view) {
        List<String> result = new ArrayList<>();
        for (var node : view.getCache().getVisibleNodes().getProjectionIndex().nodes())
            if (node.getNode().getImpl() instanceof NormalTask task) result.add(task.getName());
        return result;
    }

	/** The steps of a language change around the parts that need a native window. */
	private GraphicManager rebuild(GraphicManager old, Locale language) throws Exception {
		return rebuild(old, language, () -> { });
	}

	private GraphicManager rebuild(GraphicManager old, Locale language, Runnable meanwhile) throws Exception {
		var failures = new CopyOnWriteArrayList<Throwable>();
		var previousHandler = Thread.getDefaultUncaughtExceptionHandler();
		// The question of a form about its selection has no seam, and fails without a display.
		Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> failures.add(failure));
		var result = new AtomicReference<GraphicManager>();
		try {
			HeadlessDocumentFixture.onEdt(() -> {
				FormDrafts drafts = FormDrafts.take(old);
				meanwhile.run();
				speak(language);
				old.encodeWorkspace();
				old.cleanUpForWorkspaceRebuild();
				JPanel host = new JPanel();
				GraphicManager next = new CountingManager(host);
				rebuilt.add(next);
				SessionFactory.getInstance().setJobQueue(next.getJobQueue());
				next.setFrameManager(new DefaultFrameManager(host, new JPanel(), next));
				next.restoreWorkspace(next.decodeWorkspace(), SavableToWorkspace.VIEW);
				WorkspaceTransferStore.clear();
				drafts.restore(next);
				result.set(next);
			});
			// Selection and model events that the rebuild queued must not touch the input either.
			HeadlessDocumentFixture.onEdt(() -> { });
			HeadlessDocumentFixture.onEdt(() -> { });
		} finally {
			Thread.setDefaultUncaughtExceptionHandler(previousHandler);
		}
		assertEquals(List.of(), failures);
		return result.get();
	}

	private static void speak(Locale language) {
		Locale.setDefault(language);
		Messages.reset();
		EditOption.getInstance().setDateFormat((SimpleDateFormat) GlobalPreferences.dateDisplayFormat(true, ""));
		EditOption.getInstance().setShortDateFormat(GlobalPreferences.dateDisplayFormat(false, ""));
	}

	/** Documents that the portfolio knows, with the first task selected. */
	private static HeadlessDocumentFixture openDocument(String... tasks) throws Exception {
		var fx = new HeadlessDocumentFixture(CountingManager::new, tasks);
		try {
			SessionFactory.getInstance().setJobQueue(fx.manager.getJobQueue());
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setLocal(true);
				ProjectFactory.getInstance().addProject(fx.project, false, false);
			});
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(fx.undo::discardAllEdits);
			return fx;
		} catch (Exception | Error failure) {
			fx.close();
			throw failure;
		}
	}

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.setLocal(true);
		project.setName(name);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.recalculate();
		ProjectFactory.getInstance().addProject(project, false, false);
		return project;
	}

	private static TaskFormView openForm(DocumentFrame frame, String view) {
		frame.activateView(view);
		return form(frame);
	}

	private static TaskFormView form(DocumentFrame frame) {
		return assertInstanceOf(TaskFormView.class, frame.getActiveBottomView());
	}

	private static JTextField input(TaskFormView form, String id) {
		return (JTextField) named(form, id);
	}

	private static void pressOk(TaskFormView form) {
		var ok = (JButton) named(form, "TaskForm.button.ok");
		assertTrue(ok.isEnabled());
		ok.doClick();
	}

	private static Component named(java.awt.Container root, String name) {
		return UiComponentWalker.flatten(root).stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
	}
}
