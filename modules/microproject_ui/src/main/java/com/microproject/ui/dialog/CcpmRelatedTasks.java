/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.util.*;
import com.microproject.model.task.*;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.assignment.Assignment;
import com.microproject.schedule.ccpm.CriticalChainService;

/** A read-only navigation receipt for one document and one measured analysis. */
final class CcpmRelatedTasks {
	private final Project project;
	private final long revision;
	private final String baselineId;
	private final Map<Long,Task> tasks;
	private final CriticalChainService.Analysis analysis;

	CcpmRelatedTasks(Project project, CriticalChainService.Analysis analysis) {
		this.project = project;
		this.analysis = analysis;
		revision = project.getMutationState().revision();
		var baseline = new CriticalChainService().findBaseline(project);
		baselineId = baseline == null ? null : baseline.id();
		tasks = unambiguousTasks(project);
	}

	private static Map<Long,Task> unambiguousTasks(Project project) {
		var byId = new LinkedHashMap<Long,Task>();
		var ambiguous = new HashSet<Long>();
		var all = Collections.<Task>newSetFromMap(new IdentityHashMap<>());
		all.addAll(project.getTaskList());
		for (var it = project.getTaskOutlineIterator(); it.hasNext();) all.add(it.next());
		for (Task task : all) {
			long id = task.getUniqueId();
			if (byId.putIfAbsent(id, task) != null) ambiguous.add(id);
		}
		for (long id : ambiguous) byId.remove(id);
		byId.values().removeIf(task -> task.getOwningProject() != project);
		return Map.copyOf(byId);
	}

	boolean current(Project owner) {
		if (owner != project || project.getMutationState().revision() != revision || baselineId == null) return false;
		var service = new CriticalChainService();
		var baseline = service.findBaseline(project);
		var settings = service.findSettings(project);
		return settings != null && settings.isEnabled() && baseline != null && baselineId.equals(baseline.id());
	}
	Task resolve(Project owner, Task task) {
		if (task == null || !current(owner) || tasks.get(task.getUniqueId()) != task) return null;
		if (unambiguousTasks(project).get(task.getUniqueId()) != task) return null;
		var node = project.getTaskModel().search(task);
		return node != null && node.getImpl() == task ? task : null;
	}

	record Entry(Task task, String reason) {
		@Override public String toString() { return "#" + task.getUniqueId() + " " + task.getName() + " · " + reason; }
	}
	List<Entry> related(String key) {
		var entries = new LinkedHashMap<Long,String>();
		if (key == null || key.equals("project-buffer")) {
			for (Long id : analysis.criticalTaskIds()) entries.put(id, UsabilityStrings.text("ccpm.navigation.chain"));
		} else if (key.startsWith("task:") || key.startsWith("feeding-buffer:")) {
			long id = Long.parseLong(key.substring(key.indexOf(':') + 1));
			entries.put(id, UsabilityStrings.text("ccpm.navigation.selected"));
			for (var edge : analysis.graphEdges()) {
				long other = edge.predecessorTaskId() == id ? edge.successorTaskId()
					: edge.successorTaskId() == id ? edge.predecessorTaskId() : Long.MIN_VALUE;
				if (other != Long.MIN_VALUE) entries.putIfAbsent(other, UsabilityStrings.text(
					edge.kind() == CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT
					? "ccpm.navigation.conflict" : "ccpm.navigation.dependency"));
			}
			Task target = tasks.get(id);
			if (target != null && analysis.feedingBuffers().containsKey(id)) {
				for (Object value : target.getPredecessorList()) {
					if (value instanceof Dependency dependency && dependency.getPredecessor() instanceof Task task
						&& tasks.get(task.getUniqueId()) == task && !analysis.criticalTaskIds().contains(task.getUniqueId()))
						entries.putIfAbsent(task.getUniqueId(), UsabilityStrings.text("ccpm.navigation.feeder"));
				}
			}
		} else if (key.startsWith("resource-buffer:")) {
			long id = Long.parseLong(key.substring(key.indexOf(':') + 1));
			for (Task task : tasks.values()) {
				if (!(task instanceof NormalTask normal)) continue;
				for (Object value : normal.getAssignments()) {
					if (value instanceof Assignment a && a.getResource() != null && a.getResource().getUniqueId() == id)
						entries.putIfAbsent(task.getUniqueId(), UsabilityStrings.text("ccpm.navigation.resource"));
				}
			}
		}
		var result = new ArrayList<Entry>();
		entries.forEach((id, reason) -> {
			Task task = tasks.get(id);
			if (task == null) return;
			var detail = new StringBuilder(reason);
			if (analysis.levelingPlan() != null) {
				for (var change : analysis.levelingPlan().changes()) if (change.task() == task)
					detail.append(" · ").append(UsabilityStrings.ccpmDuration(change.addedDelayMillis()))
						.append(" · ").append(change.limitingResource());
			}
			result.add(new Entry(task, detail.toString()));
		});
		return List.copyOf(result);
	}
}
