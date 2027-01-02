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
package com.microproject.ui.dialog;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Toolkit;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.DocumentSelectedEvent;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.gantt.GanttRenderer;
import com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.association.InvalidAssociationException;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.DurationFormat;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.key.HasId;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskInactivationService;
import com.microproject.ui.view.undo.SwingUndoAdapter;
import com.microproject.undo.UndoController;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.shell.WindowBoundsSupport;
/**
 *
 */
public class TaskInformationDialog extends InformationDialog {
	private static final long serialVersionUID = 1L;

	public static TaskInformationDialog getInstance(Frame owner, Task task, boolean notes) {
		return new TaskInformationDialog(owner, task, notes);
	}

	private TaskInformationDialog(Frame owner, Task task, boolean notes) {
		super(owner, Messages.getString("TaskInformationDialog.TaskInformation")); //$NON-NLS-1$
		setObjectClass(Task.class);
		setObject(task);
		addDocHelp("Task_Information_Dialog");
		}

	private JTabbedPane taskTabbedPane;
	private int notesTabIndex;
	private int resourcesTabIndex;

	@Override
	public void setLocationRelativeTo(Component reference) {
		super.setLocationRelativeTo(reference);
		WindowBoundsSupport.fitWithinUsableScreen(this);
	}

	// Bar color fields shown in the General tab (issue #16)
	private TaskGeneralPanel generalPanel;
	private TaskTextStylePanel textStylePanel;
	private TaskDependencyPanel predecessorsPanel;
	private TaskDependencyPanel successorsPanel;
	private TaskResourcesPanel resourcesPanel;

	private Gantt getGantt() {
		try {
			// The dialog can stay open while another document comes to the front.
			DocumentFrame frame = ownerFrame();
			if (frame == null) {
				GraphicManager manager = GraphicManager.getInstance(this);
				frame = manager == null ? null : manager.getCurrentFrame();
			}
			if (frame == null)
				return null;
			return frame.getGanttView().getGantt();
		} catch (Exception e) {
			return null;
		}
	}

	private BarFormat currentBarFormat(Task task) {
		Gantt gantt = getGantt();
		if (gantt == null || task == null)
			return BarFormat.automatic();
		return gantt.getBarFormat(task);
	}

	private void applyBarFormatFromFields() {
		Task task = (Task) getObject();
		if (generalPanel != null)
			generalPanel.apply(task, getGantt());
	}

	/** The colours are not fields, so they reach the task only when OK binds them. */
	@Override
	public boolean hasUnconfirmedInput() {
		if (super.hasUnconfirmedInput()) return true;
		return isVisible() && getObject() instanceof Task task && !task.isReadOnly()
			&& (generalPanel != null && getGantt() != null && !generalPanel.barFormat(currentBarFormat(task)).equals(currentBarFormat(task))
				|| textStylePanel != null && !java.util.Objects.equals(textStylePanel.fontColor(), task.getFontColor()));
	}

	private void refreshBarColorFields() {
		Task task = (Task) getObject();
		if (task == null || generalPanel == null)
			return;
		generalPanel.refresh(currentBarFormat(task), task.isReadOnly(), task.isInactiveTask());
	}

	public void setObject(Object object) {
		super.setObject(object);
		object = getObject(); // a modeless dialog with pending edits can decline the selection change
		String title = Messages.getString("TaskInformationDialog.TaskInformation");
		if (object != null)
			title += " - " + ((HasId)object).getId();
		this.setTitle(title);
	}
	public JComponent createContentPanel() {	
	    	
		// Keep the dialog within a normal desktop viewport.  Every tab receives a
		// real scroll viewport, so locale/DPI-specific preferred heights do not
		// overlap controls or push the dialog beyond the screen.
		FormLayout layout = new FormLayout("max(430dlu;pref):grow", "fill:pref:grow"); //$NON-NLS-1$ //$NON-NLS-2$
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();
		
		taskTabbedPane= new JTabbedPane();
		FlatUiSupport.styleTabbedPane(taskTabbedPane);
		taskTabbedPane.addTab(Messages.getString("TaskInformationDialog.General"),scrollableTab(createGeneralPanel())); //$NON-NLS-1$
		taskTabbedPane.addTab(Messages.getString("TaskInformationDialog.TextStyle"),scrollableTab(createTextStylePanel())); //$NON-NLS-1$
		taskTabbedPane.addTab(Messages.getString("TaskInformationDialog.Predecessors"),scrollableTab(createPredecessorsPanel())); //$NON-NLS-1$
		taskTabbedPane.addTab(Messages.getString("TaskInformationDialog.Successors"),scrollableTab(createSuccessorsPanel())); //$NON-NLS-1$
		String resources = Messages.getString("TaskInformationDialog.Resources"); //$NON-NLS-1$
		taskTabbedPane.addTab(resources,scrollableTab(createResourcesPanel()));
		resourcesTabIndex = taskTabbedPane.indexOfTab(resources);

		taskTabbedPane.addTab(Messages.getString("TaskInformationDialog.Advanced"),scrollableTab(createAdvancedPanel())); //$NON-NLS-1$
		taskTabbedPane.addTab(Messages.getString("TaskInformationDialog.Diagnostics"), scrollableTab(createDiagnosticsPanel())); //$NON-NLS-1$
		
		String notes = Messages.getString("TaskInformationDialog.Notes"); //$NON-NLS-1$
		taskTabbedPane.addTab(notes,scrollableTab(createNotesPanel()));
		notesTabIndex = taskTabbedPane.indexOfTab(notes);
		builder.add(taskTabbedPane);
		mainComponent = taskTabbedPane;

		return builder.getPanel();
	}

	private JComponent scrollableTab(JComponent contents) {
		JScrollPane scrollPane;
		JComponent viewportContent;
		if (contents instanceof JScrollPane existingScrollPane) {
			scrollPane = existingScrollPane;
			viewportContent = existingScrollPane.getViewport().getView() instanceof JComponent view ? view : contents;
		} else {
			scrollPane = new JScrollPane(contents,
					JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED) {
				@Override public Dimension getPreferredSize() {
					Dimension preferred = super.getPreferredSize();
					if (getViewport() == null || getVerticalScrollBar() == null) return preferred;
					// The view's actual styled/font metrics are known when its parent
					// lays out, not when the tab is first constructed.
					Component view = getViewport().getView();
					if (view == null) return preferred;
					Insets border = getInsets();
					int contentWidth = view.getPreferredSize().width + border.left + border.right
						+ getVerticalScrollBar().getPreferredSize().width;
					return new Dimension(preferredFormViewportWidth(contentWidth, preferred.height,
						GraphicsEnvironment.isHeadless() ? null : DialogSizing.usableBounds(owner, TaskInformationDialog.this)),
						preferred.height);
				}
			};
			scrollPane.setBorder(null);
			viewportContent = contents;
		}
		// Use the available monitor height without letting this form make the
		// dialog taller than the desktop. The complete form remains scrollable.
		int viewportHeight = preferredViewportHeight(viewportContent);
		scrollPane.setPreferredSize(new Dimension(700, viewportHeight));
		scrollPane.setMinimumSize(new Dimension(480, Math.min(300, viewportHeight)));
		return scrollPane;
	}

	static int preferredFormViewportWidth(int contentWidth, int height, java.awt.Rectangle usable) {
		Dimension desired = new Dimension(Math.max(700, contentWidth), height);
		// pack() and WindowBoundsSupport apply the final native chrome/work-area
		// bound; the inner scrollbar stays available when the form still cannot fit.
		return usable == null ? desired.width : DialogSizing.clamp(desired, usable, DialogSizing.SCREEN_MARGIN).width;
	}

	private int preferredViewportHeight(JComponent contents) {
		if (GraphicsEnvironment.isHeadless())
			return 460;
		GraphicsConfiguration configuration = getGraphicsConfiguration();
		if (configuration == null && owner != null)
			configuration = owner.getGraphicsConfiguration();
		if (configuration == null)
			return 460;
		Insets screenInsets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
		int usableHeight = configuration.getBounds().height - screenInsets.top - screenInsets.bottom;
		return preferredViewportHeight(contents.getPreferredSize().height, usableHeight);
	}

	static int preferredViewportHeight(int contentHeight, int usableHeight) {
		int baseHeight = 460;
		// Reserve room for the title bar, tab strip, dialog buttons, and borders.
		// The extra margin covers font/DPI rounding in the native window insets.
		int maxViewportHeight = Math.max(120, usableHeight - 160);
		int desiredHeight = Math.max(baseHeight, contentHeight);
		return Math.min(desiredHeight, maxViewportHeight);
	}

	private JComponent createTextStylePanel() {
		textStylePanel = new TaskTextStylePanel(this, createMap(), (Task)getObject());
		return textStylePanel.component();
	}

	private JComponent createDiagnosticsPanel() {
		return new TaskDiagnosticsPanel((Task) getObject());
	}

	public void showNotes() {
		taskTabbedPane.setSelectedIndex(notesTabIndex);
	}
	public void showResources() {
		taskTabbedPane.setSelectedIndex(resourcesTabIndex);
	}

	protected JComponent createHeaderFieldsPanel(FieldComponentMap map) {
		// Repeat of fields from general tab 
		FormLayout layout = new FormLayout(
		        "p,3dlu,300dlu" //$NON-NLS-1$
				,"p"); //$NON-NLS-1$
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		map.append(builder,"Field.name"); //$NON-NLS-1$
		return builder.getPanel();
	}
	

	private JComponent createGeneralPanel(){
		FieldComponentMap map = createMap();
		Task task = (Task) getObject();
		Gantt gantt = getGantt();
		GanttRenderer.DisplayedBarColors displayed = gantt == null
				? new GanttRenderer.DisplayedBarColors(null, null, null) : gantt.getDisplayedBarColors(task);
		generalPanel = new TaskGeneralPanel(this, map, createHeaderFieldsPanel(map), task, currentBarFormat(task), displayed,
			this::setInactiveTaskFromGeneralTab);
		return generalPanel.component();
	}

	private void setInactiveTaskFromGeneralTab(boolean inactive) {
		Task task = (Task) getObject();
		if (task == null || task.isReadOnly() || task.getOwningProject() == null) {
			updateAll();
			return;
		}
		if (!CollaborationHelper.tryLockNodes(task.getOwningProject(), List.of(task), this, "inactivate")) {
			updateAll();
			return;
		}
		var result = new TaskInactivationService().setInactive(List.of(task), inactive);
		if (!result.change().hasChanged()) return;
		UndoController.enterDialogEditScope(this); // Cancel takes it back with the other input
		try {
			SwingUndoAdapter.post(task.getOwningProject().getUndoController().getEditSupport(), result.change());
		} finally {
			UndoController.exitDialogEditScope();
		}
	}

	private JComponent createAdvancedPanel(){
		FieldComponentMap map = createMap();
		return new TaskAdvancedPanel(map, createHeaderFieldsPanel(map)).component();
	}	
	
	public JComponent createPredecessorsPanel() {
		return createDependencyPanel(true);
	}

	private JComponent createDependencyPanel(boolean predecessors) {
		FieldComponentMap map = createMap();
		TaskDependencySpreadsheet.Direction direction = predecessors
				? TaskDependencySpreadsheet.Direction.PREDECESSORS
				: TaskDependencySpreadsheet.Direction.SUCCESSORS;
		JScrollPane spreadsheetPane = predecessors ? createPredecessorsSpreadsheet() : createSuccessorsSpreadsheet();
		SpreadSheet spreadsheet = predecessors ? predecessorsSpreadSheet : successorsSpreadSheet;
		TaskDependencyPanel panel = new TaskDependencyPanel(direction, createHeaderFieldsPanel(map), spreadsheetPane,
				spreadsheet, () -> addDependency(predecessors), () -> removeSelectedDependencies(predecessors),
				() -> getObject() instanceof Task task && !task.isReadOnly());
		if (predecessors)
			predecessorsPanel = panel;
		else
			successorsPanel = panel;
		return panel;
	}
	
	protected SpreadSheet predecessorsSpreadSheet;
 	public static final String DEPENDENCY_SPREADSHEET=SpreadSheetCategories.dependencySpreadsheetCategory;
	protected JScrollPane createPredecessorsSpreadsheet() {
		predecessorsSpreadSheet = TaskDependencySpreadsheet.create(this,
				TaskDependencySpreadsheet.Direction.PREDECESSORS, (Task) object);
	    return SpreadSheetUtils.makeSpreadsheetScrollPane(predecessorsSpreadSheet);

    }
    //cache reconstructed because the main cache holding edges isn't ordered
    protected void updatePredecessorsSpreadsheet() {
		TaskDependencySpreadsheet.update((TaskDependencySpreadsheet) predecessorsSpreadSheet,
				(Task) object, TaskDependencySpreadsheet.Direction.PREDECESSORS);
    }

	public JComponent createSuccessorsPanel() {
		return createDependencyPanel(false);
	}
	
	protected SpreadSheet successorsSpreadSheet;
    protected JScrollPane createSuccessorsSpreadsheet() {
		successorsSpreadSheet = TaskDependencySpreadsheet.create(this,
				TaskDependencySpreadsheet.Direction.SUCCESSORS, (Task) object);
	    return SpreadSheetUtils.makeSpreadsheetScrollPane(successorsSpreadSheet);

    }

	private void addDependency(boolean predecessors) {
		Task task = (Task) getObject();
		if (task == null || task.isReadOnly())
			return;
		List<Task> candidates = getLinkableTasks(task, predecessors);
		if (candidates.isEmpty())
			return;
		var initialOwner = DependencyEditOwner.of(task);
		var crossDocument = TaskCommandGateway.captureCrossDocumentCreations(task, candidates, predecessors);
		DurationDefaults inputDefaults = initialOwner.project().getDurationDefaults();
		List<TaskDependencyChoices.Choice> choices = new ArrayList<>(candidates.size());
		var candidateOwners = new IdentityHashMap<Task, DependencyEditOwner>();
		var originallyLocal = java.util.Collections.newSetFromMap(new IdentityHashMap<Task, Boolean>());
		for (Task candidate : candidates) {
			choices.add(new TaskDependencyChoices.Choice(candidate));
			candidateOwners.put(candidate, DependencyEditOwner.of(candidate));
			if (TaskCommandGateway.hasLocalDependencyOwner(initialOwner.project(), task, candidate))
				originallyLocal.add(candidate);
		}
		TaskDependencyChoices.Choice selected = (TaskDependencyChoices.Choice) JOptionPane.showInputDialog(this,
				Messages.getString(predecessors ? "TaskInformationDialog.Predecessors" : "TaskInformationDialog.Successors"), //$NON-NLS-1$ //$NON-NLS-2$
				Messages.getString("Text.TaskDependency"), JOptionPane.PLAIN_MESSAGE, null,
				choices.toArray(), choices.get(0)); //$NON-NLS-1$
		if (selected == null)
			return;
		DependencyTypeChoice type = (DependencyTypeChoice) JOptionPane.showInputDialog(this,
				Messages.getString("Text.Type"), Messages.getString("Text.TaskDependency"), //$NON-NLS-1$ //$NON-NLS-2$
				JOptionPane.PLAIN_MESSAGE, null, dependencyTypeChoices(), dependencyTypeChoices()[0]);
		if (type == null)
			return;
		Long lag = chooseDependencyLag(inputDefaults);
		if (lag == null)
			return;
		try {
			var selectedOwner = candidateOwners.get(selected.task());
			if (!initialOwner.stillOwns(task) || selectedOwner == null || !selectedOwner.stillOwns(selected.task()))
				throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
			createDependency(initialOwner.project(), task, selected.task(), predecessors, type.kind, lag.longValue(), this,
				originallyLocal.contains(selected.task()), crossDocument.get(selected.task()));
			updateAll();
		} catch (InvalidAssociationException e) {
			Alert.warn(e.getMessage(), this);
		}
	}

	static Dependency createDependency(Task task, Task selectedTask, boolean predecessors, Object eventSource)
			throws InvalidAssociationException {
		return createDependency(task, selectedTask, predecessors, DependencyType.Kind.FS.code(), eventSource);
	}

	/** Collect lag/lead while the user creates a link, rather than requiring a later edit. */
	private record DependencyEditOwner(Project project, Project owningProject) {
		static DependencyEditOwner of(Task task) {
			return new DependencyEditOwner(task.getProject(), task.getOwningProject());
		}

		boolean stillOwns(Task task) {
			return task.getProject() == project && task.getOwningProject() == owningProject;
		}
	}

	private Long chooseDependencyLag(DurationDefaults defaults) {
		String value = (String) JOptionPane.showInputDialog(this,
				Messages.getString("Text.Lag"), Messages.getString("Text.TaskDependency"),
				JOptionPane.PLAIN_MESSAGE, null, null, "0");
		if (value == null)
			return null;
		try {
			java.text.ParsePosition position = new java.text.ParsePosition(0);
			Duration duration = (Duration) ((DurationFormat) DurationFormat.getSignedInstance())
				.parseObject(value.trim(), position, defaults);
			if (duration == null || position.getIndex() != value.trim().length())
				throw new ParseException(value, 0);
			return Long.valueOf(duration.getEncodedMillis());
		} catch (ParseException e) {
			Alert.warn(Messages.getString("Message.invalidDuration"), this);
			return null;
		}
	}

	static Dependency createDependency(Task task, Task selectedTask, boolean predecessors, int dependencyType,
			Object eventSource) throws InvalidAssociationException {
		return createDependency(task, selectedTask, predecessors, dependencyType, 0L, eventSource);
	}

	static Dependency createDependency(Task task, Task selectedTask, boolean predecessors, int dependencyType, long lag,
			Object eventSource) throws InvalidAssociationException {
		return createDependency(task, selectedTask, predecessors, DependencyType.Kind.fromCode(dependencyType), lag, eventSource);
	}

	static Dependency createDependency(Task task, Task selectedTask, boolean predecessors, DependencyType.Kind dependencyType, long lag,
			Object eventSource) throws InvalidAssociationException {
		Project project = task.getProject();
		return createDependency(project, task, selectedTask, predecessors, dependencyType, lag, eventSource,
			TaskCommandGateway.hasLocalDependencyOwner(project, task, selectedTask),
			TaskCommandGateway.captureCrossDocumentCreations(task, List.of(selectedTask), predecessors).get(selectedTask));
	}

	private static Dependency createDependency(Project project, Task task, Task selectedTask, boolean predecessors,
			DependencyType.Kind dependencyType, long lag, Object eventSource, boolean originallyLocal,
			TaskCommandGateway.CrossDocumentCreation crossDocument)
			throws InvalidAssociationException {
		Task from = predecessors ? selectedTask : task;
		Task to = predecessors ? task : selectedTask;
		if (originallyLocal)
			return TaskCommandGateway.createLocalDependency(project, from, to, dependencyType, lag, eventSource);
		if (crossDocument != null)
			return crossDocument.create(dependencyType, lag, eventSource);
		// Do not write through the legacy route if the binding changed during a prompt.
		if (TaskCommandGateway.captureCrossDocumentCreations(task, List.of(selectedTask), predecessors).containsKey(selectedTask))
			throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
		// Unsaved, linked and shared documents retain their separate scheduling and Undo policy.
		return DependencyService.getInstance().newDependency(from, to, dependencyType, lag, eventSource, project);
	}

	static DependencyTypeChoice[] dependencyTypeChoices() {
		return new DependencyTypeChoice[] {
			new DependencyTypeChoice(DependencyType.Kind.FS), new DependencyTypeChoice(DependencyType.Kind.SS),
			new DependencyTypeChoice(DependencyType.Kind.FF), new DependencyTypeChoice(DependencyType.Kind.SF) };
	}

	private List<Task> getLinkableTasks(Task task, boolean predecessors) {
		List<Project> open = new ArrayList<>();
		ProjectFactory.getInstance().getPortfolio().forProjects(open::add);
		GraphicManager manager = GraphicManager.getInstance(this);
		if (manager != null)
			open.addAll(manager.getOpenProjects());
		List<Project> projects = TaskDependencyChoices.linkableProjects(task, open);
		return TaskDependencyChoices.linkableTasks(task, predecessors, projects);
	}

	static final class DependencyTypeChoice {
		private final DependencyType.Kind kind;

		DependencyTypeChoice(DependencyType.Kind kind) {
			this.kind = kind;
		}

		@Override
		public String toString() {
			return DependencyType.toLongString(kind.code()) + " (" + kind.name() + ')';
		}
	}

	private void removeSelectedDependencies(boolean predecessors) {
		SpreadSheet spreadsheet = predecessors ? predecessorsSpreadSheet : successorsSpreadSheet;
		if (spreadsheet == null || spreadsheet.getSelectedRowCount() == 0)
			return;
		// Use the existing Delete action so multi-selection, confirmation,
		// collaboration locks, and undo behave identically to the Delete key.
		spreadsheet.executeAction(MenuActionConstants.ACTION_DELETE);
		updateAll();
	}

	private void updateDependencyPanel(TaskDependencyPanel panel, boolean predecessors) {
		Task task = (Task) getObject();
		if (panel != null)
			panel.setAddEnabled(task != null && !task.isReadOnly()
					&& !getLinkableTasks(task, predecessors).isEmpty());
	}
    //cache reconstructed because the main cache holding edges isn't ordered
    protected void updateSuccessorsSpreadsheet() {
		TaskDependencySpreadsheet.update((TaskDependencySpreadsheet) successorsSpreadSheet,
				(Task) object, TaskDependencySpreadsheet.Direction.SUCCESSORS);
    }

	public JComponent createResourcesPanel() {
		FieldComponentMap map = createMap();
		resourcesPanel = new TaskResourcesPanel(this, createHeaderFieldsPanel(map), getAssignResourceButton(),
				(Task) object);
		return resourcesPanel;
	}

	public void updateAll() {
		activateListeners();
		super.updateAll();
		// This dialog instance is reused for different tasks. Keep the custom bar
		// controls in sync just like the FieldComponentMap-backed controls; this
		// also discards unconfirmed edits when Cancel refreshes the dialog.
		refreshBarColorFields();
		refreshTextStyleFields();
		if (predecessorsSpreadSheet != null)
			updatePredecessorsSpreadsheet();
		if (successorsSpreadSheet != null)
			updateSuccessorsSpreadsheet();
		updateDependencyPanel(predecessorsPanel, true);
		updateDependencyPanel(successorsPanel, false);
		if (resourcesPanel != null)
			resourcesPanel.update((Task) object);
	}

	@Override
	protected boolean bind(boolean get) {
		if (!super.bind(get))
			return false;
		Task task = (Task) getObject();
		if (task == null)
			return true;
		if (get) {
			refreshBarColorFields();
			refreshTextStyleFields();
		} else {
			// Commit bar color changes when the user confirms the dialog.
			applyBarFormatFromFields();
			applyFontColorFromField();
		}
		return true;
	}

	private void refreshTextStyleFields() {
		if (textStylePanel != null)
			textStylePanel.refresh((Task)getObject());
	}

	private void applyFontColorFromField() {
		if (textStylePanel != null)
			textStylePanel.applyFontColor((Task)getObject(), this);
	}

	public void documentSelected(DocumentSelectedEvent evt) {
		super.documentSelected(evt);
		if (resourcesPanel != null)
			resourcesPanel.selectDocument(evt.getCurrent());
	}
	
	
	protected void activateListeners() {
		super.activateListeners();
		if (predecessorsSpreadSheet != null)
			predecessorsSpreadSheet.getCache().setReceiveEvents(true);
		if (successorsSpreadSheet != null)
			successorsSpreadSheet.getCache().setReceiveEvents(true);
	}

	protected void desactivateListeners() {
		super.desactivateListeners();
		if (predecessorsSpreadSheet != null)
			predecessorsSpreadSheet.getCache().setReceiveEvents(false);
		if (successorsSpreadSheet != null)
			successorsSpreadSheet.getCache().setReceiveEvents(false);
	}


	@Override public void dispose() {
		try { super.dispose(); }
		finally { if (resourcesPanel != null) resourcesPanel.release(); }
	}

	protected boolean hasHelpButton() {
		return true;
	}

	
}
