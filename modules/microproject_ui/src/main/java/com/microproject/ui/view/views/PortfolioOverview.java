/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.time.LocalDate;
import java.util.*;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePeriodUtilization;
import com.microproject.model.task.Portfolio;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.util.ScheduleDateDisplay;

/** Read-only overview of already-open documents. Never loads linked files or schedules tasks. */
final class PortfolioOverview extends JPanel {
	private final Portfolio portfolio;
	private final JTabbedPane views = new JTabbedPane();
	private final JSpinner day = com.microproject.ui.util.ProjectDateSpinner.create(ScheduleDateDisplay.midnight(LocalDate.now()));
	private final List<JTable> tables = new ArrayList<>();

	PortfolioOverview(Portfolio portfolio) {
		super(new BorderLayout());
		this.portfolio = portfolio;
		var controls = new JPanel(new FlowLayout(FlowLayout.LEADING));
		var label = new JLabel(text("day"));
		label.setLabelFor(day);
		controls.add(label);
		controls.add(day);
		var refresh = new JButton(text("refresh"));
		refresh.addActionListener(e -> refresh());
		controls.add(refresh);
		day.addChangeListener(e -> refresh());
		add(controls, BorderLayout.NORTH);
		for (var key : List.of("tasks", "load", "links")) {
			var table = new JTable();
			table.setName("Portfolio." + key);
			table.setAutoCreateRowSorter(true);
			table.getTableHeader().setReorderingAllowed(false);
			table.setFillsViewportHeight(true);
			table.getAccessibleContext().setAccessibleName(text(key));
			tables.add(table);
			views.addTab(text(key), new JScrollPane(table));
		}
		add(views, BorderLayout.CENTER);
	}

	static String text(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.view.views.portfolio", Locale.getDefault(Locale.Category.DISPLAY),
			ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
	}

	void refresh() {
		List<Project> seeds = new ArrayList<>();
		portfolio.forProjects(seeds::add);
		var dayValue = ScheduleDateDisplay.day(((Date) day.getValue()).getTime());
		var snapshot = Snapshot.capture(seeds, dayValue);
		table(0, List.of("project", "id", "task", "finish", "deadline"), snapshot.tasks);
		table(1, List.of("projects", "who", "work", "capacity"), snapshot.loads);
		table(2, List.of("from", "relation", "to"), snapshot.links);
	}

	private void table(int index, List<String> headers, List<List<String>> data) {
		tables.get(index).setModel(new AbstractTableModel() {
			public int getRowCount() { return data.size(); }
			public int getColumnCount() { return headers.size(); }
			public String getColumnName(int column) { return text(headers.get(column)); }
			public Object getValueAt(int row, int column) { return data.get(row).get(column); }
		});
	}

	/** Identity-based breadth-first visit: identical document or task numbers are not identity. */
	static final class Snapshot {
		final List<List<String>> tasks = new ArrayList<>(), loads = new ArrayList<>(), links = new ArrayList<>();
		private final IdentityHashMap<Project,Integer> ordinal = new IdentityHashMap<>();
		private final Map<Object, Load> resources = new IdentityHashMap<>();
		private final List<Load> loadOrder = new ArrayList<>();
		private final Set<Task> seenTask = identitySet();
		private final Set<Dependency> seenDependency = identitySet();
		private static final class Load {
			final ResourceImpl resource;
			final List<Project> owners = new ArrayList<>();
			String masked;
			Load(ResourceImpl resource) { this.resource = resource; }
			void addOwner(Project p,ResourceImpl row) {
				if (owners.stream().noneMatch(owner -> owner == p)) owners.add(p);
				if (PrivacyDisplayMode.isMasked(p)) masked = PrivacyDisplayMode.resourceName(p,row);
			}
		}

		static Snapshot capture(List<Project> seeds, LocalDate day) {
			var snapshot = new Snapshot();
			Set<Project> seen = identitySet();
			var queue = new ArrayDeque<Project>();
			seeds.stream().filter(Objects::nonNull).forEach(queue::add);
			while (!queue.isEmpty()) {
				Project project = queue.remove();
				if (!seen.add(project)) continue;
				snapshot.visit(project, queue);
			}
			long start = ScheduleDateDisplay.midnight(day), end = ScheduleDateDisplay.midnight(day.plusDays(1));
			for (Load l : snapshot.loadOrder) {
				var period = new ResourcePeriodUtilization(l.resource).period(start, end);
				var names = l.owners.stream().map(snapshot::name).toList();
				String resource = l.masked != null ? l.masked : PrivacyDisplayMode.resourceName(l.resource);
				snapshot.loads.add(List.of(String.join(", ", names), Objects.toString(resource,""),
					period.state() == ResourcePeriodUtilization.State.UNKNOWN ? "?" : duration(period.workMillis()),
					period.state() == ResourcePeriodUtilization.State.UNKNOWN ? "?" : duration(period.capacityMillis())));
			}
			return snapshot;
		}

		private static <T> Set<T> identitySet() { return Collections.newSetFromMap(new IdentityHashMap<>()); }
		private static String duration(long ms) {
			return ms == 0L ? "0" + UsabilityStrings.text("ccpm.summary.hour") : UsabilityStrings.ccpmDuration(ms);
		}
		private static String date(long t) { return t == 0 ? "" : ScheduleDateDisplay.tableDate(t); }
		private String name(Project p) {
			if (p == null) return text("external");
			int n = ordinal.computeIfAbsent(p, ignored -> ordinal.size() + 1);
			return n + ": " + Objects.toString(PrivacyDisplayMode.projectName(p), "");
		}
		private String endpoint(Project owner, Task task) {
			return name(owner) + " / #" + task.getId() + " " + Objects.toString(PrivacyDisplayMode.taskName(owner, task), "");
		}

		private String externalEndpoint(Project viewed, Task task) {
			String file = task.getExternalProjectFile();
			String label = text("external");
			if (file != null && !file.isBlank() && !PrivacyDisplayMode.isMasked(viewed)) {
				// Strip both separators, even for a Windows document opened on a different OS.
				label = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf((char)92)) + 1);
			}
			return label + " / #" + task.getId() + " " + Objects.toString(PrivacyDisplayMode.taskName(viewed, task), "");
		}

		private void addDependency(Project viewed,Object association) {
			if (!(association instanceof Dependency d) || !(d.getPredecessor() instanceof Task predecessor)
					|| !(d.getSuccessor() instanceof Task successor)) return;
			Project from=predecessor.getOwningProject(), to=successor.getOwningProject();
			if ((!predecessor.isExternal() && !successor.isExternal() && (from==to || from==null || to==null))
					|| !seenDependency.add(d)) return;
			links.add(List.of(predecessor.isExternal()?externalEndpoint(viewed,predecessor):endpoint(from,predecessor),
				text("dependency"),successor.isExternal()?externalEndpoint(viewed,successor):endpoint(to,successor)));
		}

		private void visit(Project p, ArrayDeque<Project> queue) {
			String document = name(p);
			for (Task task : p.getTaskList()) {
				if (task.getOwningProject() != p || !seenTask.add(task)) continue;
				if (task instanceof SubProj sub) {
					Project linked = sub.getSubproject();
					if (linked != null) queue.add(linked);
					String label = linked != null ? name(linked) : Objects.toString(PrivacyDisplayMode.taskName(p,task), "");
					links.add(List.of(document, text("subproject"), label));
				}
				if (task.isExternal()) continue;
				tasks.add(List.of(document, Long.toString(task.getId()), Objects.toString(PrivacyDisplayMode.taskName(p, task), ""),
					date(task.getEnd()), date(task.getDeadline())));
				for (Object association : task.getPredecessorList()) addDependency(p,association);
				for (Object association : task.getSuccessorList()) addDependency(p,association);
			}
			var pool = p.getResourcePool();
			if (pool == null) return;
			for (var row : pool.getResourceList()) {
				if (!(row instanceof ResourceImpl r) || r.isDefault() || r.isMaterial() || r.isCost()) continue;
				Load l = resources.computeIfAbsent(r.getGlobalResource(), ignored -> {
					Load load = new Load(r); loadOrder.add(load); return load;
				});
				l.addOwner(p,r);
			}
		}
	}
}
