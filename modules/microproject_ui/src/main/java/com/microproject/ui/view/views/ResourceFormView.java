/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCE_FORM;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.ListSelectionListener;

import com.microproject.configuration.Configuration;
import com.microproject.document.ObjectEvent;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.UndoController;
import com.microproject.workspace.WorkspaceSetting;

/** Read-only details for one resource in the upper resource sheet. */
public final class ResourceFormView extends JPanel implements BaseView {
	private final Project project;
	private final Supplier<SpreadSheet> source;
	private final JLabel name = new JLabel();
	private final JLabel rate = new JLabel();
	private final DefaultListModel<String> assignments = new DefaultListModel<>();
	private final AtomicBoolean pending = new AtomicBoolean();
	private final ObjectEvent.Listener changes = event -> queueRefresh();
	private final ScheduleEventListener schedule = event -> queueRefresh();
	private final ListSelectionListener selection = event -> {
		if (!event.getValueIsAdjusting()) refresh();
	};
	private SpreadSheet sheet;
	private ResourcePool pool;

	public ResourceFormView(Project project, Supplier<SpreadSheet> source) {
		super(new BorderLayout(12, 4));
		this.project = project;
		this.source = source;
		setName(ACTION_RESOURCE_FORM);
		JPanel details = new JPanel(new GridLayout(2, 2, 8, 4));
		name.setName("Field.name");
		rate.setName("Field.standardRate");
		for (JLabel value : new JLabel[] {name, rate}) {
			JLabel caption = new JLabel(Configuration.getFieldFromId(value.getName()).getName());
			caption.setLabelFor(value);
			details.add(caption);
			details.add(value);
		}
		add(details, BorderLayout.WEST);
		JList<String> tasks = new JList<>(assignments);
		tasks.setName("ResourceForm.assignments");
		JLabel title = new JLabel(ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(tasks.getName()));
		title.setLabelFor(tasks);
		JPanel list = new JPanel(new BorderLayout());
		list.add(title, BorderLayout.NORTH);
		list.add(new JScrollPane(tasks), BorderLayout.CENTER);
		add(list, BorderLayout.CENTER);
	}

	private void bind(SpreadSheet next) {
		if (sheet != next) {
			if (sheet != null) {
				sheet.getSelectionModel().removeListSelectionListener(selection);
				project.removeScheduleListener(schedule);
				project.removeObjectListener(changes);
			}
			sheet = next;
			if (sheet != null) {
				sheet.getSelectionModel().addListSelectionListener(selection);
				project.addScheduleListener(schedule);
				project.addObjectListener(changes);
			}
		}
		refresh();
	}

	private void queueRefresh() {
		if (pending.compareAndSet(false, true))
			SwingUtilities.invokeLater(() -> {
				pending.set(false);
				if (sheet != null) refresh();
			});
	}

	private void refresh() {
		ResourcePool current = sheet == null ? null : project.getResourcePool();
		if (pool != current) {
			if (pool != null) pool.removeObjectListener(changes);
			pool = current;
			if (pool != null) pool.addObjectListener(changes);
		}
		int row = sheet != null && sheet.getSelectedRowCount() == 1 ? sheet.getSelectedRow() : -1;
		showSelection(row >= 0 && row < sheet.getRowCount() ? sheet.getNodeAtViewRow(row) : null);
	}

	void showSelection(Node row) {
		assignments.clear();
		name.setText("");
		rate.setText("");
		if (row == null || row.isVoid() || !(row.getImpl() instanceof ResourceImpl resource)
				|| !project.getResourcePool().getResourceList().contains(resource)) return;
		name.setText(resource.getName());
		FieldContext context = new FieldContext();
		context.setDurationDefaultsResolver(project::getDurationDefaults);
		rate.setText(Configuration.getFieldFromId("Field.standardRate").getText(resource, context));
		for (Object value : resource.getAssignments()) {
			if (value instanceof Assignment assignment && !assignment.isDefault()
					&& assignment.getResource() != null && assignment.getResource().getUniqueId() == resource.getUniqueId()
					&& assignment.getTask() != null && assignment.getTask().getOwningProject() == project)
				assignments.addElement(assignment.getTask().getName());
		}
	}

	@Override public UndoController getUndoController() { return project.getUndoController(); }
	@Override public void zoomIn() {}
	@Override public void zoomOut() {}
	@Override public void scrollToTask() {}
	@Override public boolean canZoomIn() { return false; }
	@Override public boolean canZoomOut() { return false; }
	@Override public boolean canScrollToTask() { return false; }
	@Override public int getScale() { return -1; }
	@Override public SpreadSheet getSpreadSheet() { return null; }
	@Override public boolean hasNormalMinWidth() { return true; }
	@Override public String getViewName() { return ACTION_RESOURCE_FORM; }
	@Override public boolean showsTasks() { return false; }
	@Override public boolean showsResources() { return true; }
	@Override public void onActivate(boolean activate) { bind(activate ? source.get() : null); }
	@Override public boolean isPrintable() { return false; }
	@Override public void cleanUp() { bind(null); removeAll(); }
	@Override public NodeModelCache getCache() { return null; }
	@Override public WorkspaceSetting createWorkspace(int context) { return null; }
	@Override public void restoreWorkspace(WorkspaceSetting workspace, int context) {}
}
