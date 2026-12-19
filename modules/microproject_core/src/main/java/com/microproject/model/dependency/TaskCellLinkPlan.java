// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.model.dependency;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.microproject.association.AssociationComparator;
import com.microproject.association.AssociationFormatParameters;
import com.microproject.association.AssociationList;
import com.microproject.association.InvalidAssociationException;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/** One cell is a star: all its arcs have the same source or the same destination.
 * A new cycle would require a return path not using any edge in that star.
 * Thus validating each prospective arc in the existing graph also covers replacements.
 * Capture and validate inside the project coordinator. Planning never edits a live edge. */
public final class TaskCellLinkPlan {
	record Arc(Dependency edge, Task from, Task to, DependencyType.Kind type, long lag) {
		static Arc read(Dependency edge) {
			return new Arc(edge, (Task)edge.getPredecessor(), (Task)edge.getSuccessor(),
				edge.getDependencyKind(), edge.getLag());
		}
		boolean matches() {
			return edge.getPredecessor() == from && edge.getSuccessor() == to && edge.getDependencyKind() == type
				&& edge.getLag() == lag && !edge.isDefault() && !edge.isDisabled() && !edge.isCrossProject()
				&& !edge.isLinkToParent() && !edge.isLinkToChild()
				&& from.getSuccessorList().findRight(to) == edge && to.getPredecessorList().findLeft(from) == edge;
		}
	}

	private record Identity(Task task, long uid, long displayId, Task parent, boolean summary) {
		Identity(Task task) { this(task, task.getUniqueId(), task.getId(), task.getWbsParentTask(), task.isWbsParent()); }
		boolean valid(Project project, boolean checkNumber) {
			if (task.getUniqueId() != uid || (checkNumber && task.getId() != displayId)
					|| task.getProject() != project || task.getOwningProject() != project || !(task instanceof NormalTask)
					|| task.getWbsParentTask() != parent || task.isWbsParent() != summary
					|| task.isReadOnly() || task.isExternal() || task.isInSubproject()
					|| task.isSubproject()) return false;
			var outline = project.getTaskModel();
			var found = outline.search(task);
			if (found == null || found.getImpl() != task) return false;
			for (var n = found.getParent(); n != null; n = n.getParent()) if (n == outline.getRoot()) return true;
			return false;
		}
	}

	private record Token(Arc value, String suffix) { }

	/** The raw witness and the original rendering must come from the same editor start. */
	public static final class Capture {
		private final Project project;
		private final long revision;
		private final Task row;
		private final boolean predecessors;
		private final DurationDefaults defaults;
		private final Locale locale;
		private final CollaborationSession session;
		private final List<Arc> before;
		private final List<Identity> witnesses;
		private final Map<Task,Token> original = new IdentityHashMap<>();

		private Capture(Task row, boolean predecessors) {
			this.row = row;
			this.predecessors = predecessors;
			project = row.getProject();
			revision = project.getMutationState().revision();
			defaults = project.getDurationDefaults();
			session = project.getCollaborationSession();
			locale = Locale.getDefault(Locale.Category.FORMAT);
			var links = new ArrayList<Arc>();
			var ids = new ArrayList<Identity>();
			ids.add(new Identity(row));
			for (var association : list()) {
				var value = Arc.read((Dependency)association);
				links.add(value);
				ids.add(new Identity(peer(value)));
				original.put(peer(value), new Token(value, DependencyFormat.lagText(value.lag(),row).trim()));
			}
			before = List.copyOf(links);
			witnesses = List.copyOf(ids);
		}

		private Task peer(Arc value) { return predecessors ? value.from() : value.to(); }
		private AssociationList list() { return predecessors ? row.getPredecessorList() : row.getSuccessorList(); }

		private boolean current(List<Arc> expected, boolean checkNumber) {
			if ((checkNumber && revision != project.getMutationState().revision())
					|| project.getCollaborationSession() != session || !project.isLocal() || project.isOpenedAsSubproject()
					|| project.isReadOnly() || project.getSchedulingAlgorithm() == null
					|| (checkNumber && (!defaults.equals(project.getDurationDefaults())
						|| !locale.equals(Locale.getDefault(Locale.Category.FORMAT))))) return false;
			var actual = list();
			if (actual.size() != expected.size()) return false;
			int index = 0;
			for (var association : actual) {
				var value = expected.get(index++);
				if (value.edge() != association || !value.matches()) return false;
				if (checkNumber && !original.get(peer(value)).suffix().equals(DependencyFormat.lagText(value.lag(),row).trim()))
					return false;
			}
			return true;
		}

		public TaskCellLinkPlan parse(String input) throws FieldParseException {
			return parse(input, false);
		}

		TaskCellLinkPlan parse(String input, boolean paste) throws FieldParseException {
			if (!current(before,true) || original.size() != before.size()) throw stale();
			var tokens = new ArrayList<Token>();
			var format = DependencyFormat.observing(AssociationFormatParameters.getInstance(row,predecessors,
				Configuration.getFieldFromId("Field.id"),false,true),
				(edge, suffix) -> tokens.add(new Token(Arc.read(edge), suffix)));
			// A replacement may remove the very path that would reject this edge in the live graph.
			// Batch duplicate, endpoint and cycle checks run together before any writes.
			AssociationList parsed = paste ? (AssociationList) com.microproject.association.AssociationListFormat
				.getInstance(format).parseObject(input, new java.text.ParsePosition(0))
				: AssociationList.parseValidatedAssociations(input,format);
			if (parsed == null) throw stale();
			var peers = new IdentityHashMap<Task, Boolean>();
			for (var token : tokens) if (peers.put(peer(token.value()), true) != null) throw stale();
			if (parsed.size() != tokens.size()) throw new FieldParseException(Messages.getString("Message.cannotLinkTwice"));
			var plan = new TaskCellLinkPlan(this, tokens);
			if (!plan.valid(false,true,paste)) throw stale();
			return plan;
		}
	}

	private static FieldParseException stale() {
		return new FieldParseException(Messages.getString("Message.dependencyChangedWhileEditing"));
	}

	public static Capture capture(Task row, boolean predecessors) { return new Capture(row, predecessors); }

	private final Capture base;
	private final List<Arc> after;
	private final List<Identity> union;
	private final List<Task> changed;
	private final Map<Dependency,Integer> reciprocalPositions = new IdentityHashMap<>();
	private final Map<Dependency,Arc> oldValues = new IdentityHashMap<>();
	private final Map<Dependency,Arc> newValues = new IdentityHashMap<>();

	private TaskCellLinkPlan(Capture capture, List<Token> parsed) {
		base = capture;
		var delta = new ArrayList<Task>();
		var ids = new ArrayList<>(capture.witnesses);
		var result = new ArrayList<Arc>();
		for (Arc old : base.before) oldValues.put(old.edge(),old);
		for (Token token : parsed) {
			Arc value = token.value();
			Task peer = base.peer(value);
			Token original = base.original.get(peer);
			if (original == null) {
				ids.add(new Identity(peer));
				delta.add(peer);
			} else {
				var old = original.value();
				long lag = token.suffix().equals(original.suffix()) ? old.lag() : value.lag();
				value = new Arc(old.edge(),old.from(),old.to(),value.type(),lag);
				if (old.type() != value.type() || old.lag() != lag) delta.add(peer);
			}
			newValues.put(value.edge(),value);
			result.add(value);
		}
		for (Arc old : base.before) {
			if (newValues.containsKey(old.edge())) continue;
			delta.add(base.peer(old));
			reciprocalPositions.put(old.edge(), reciprocal(old).indexOf(old.edge()));
		}
		if (!delta.isEmpty()) delta.add(base.row);
		changed = List.copyOf(delta);
		union = List.copyOf(ids);
		var order = new AssociationComparator(Configuration.getFieldFromId("Field.id"));
		result.sort((a,b) -> order.compare(a.edge(), b.edge()));
		after = List.copyOf(result);
	}

	AssociationList editedList() { return base.list(); }
	AssociationList reciprocal(Arc arc) {
		return base.predecessors ? arc.from().getSuccessorList() : arc.to().getPredecessorList();
	}
	int originalIndex(Arc arc) { return reciprocalPositions.get(arc.edge()); }

	boolean matchesField(com.microproject.field.Field field) {
		return field == Configuration.getFieldFromId(base.predecessors ? "Field.predecessors" : "Field.successors");
	}
	public List<Task> changedTasks() { return changed; }
	public CollaborationSession session() { return base.session; }
	public Project project() { return base.project; }
	public Task row() { return base.row; }
	List<Arc> source(boolean undo) { return undo ? after : base.before; }
	List<Arc> destination(boolean undo) { return undo ? base.before : after; }
	boolean added(Arc arc, boolean undo) { return !(undo ? newValues : oldValues).containsKey(arc.edge()); }
	boolean removed(Arc arc, boolean undo) { return !(undo ? oldValues : newValues).containsKey(arc.edge()); }

	public boolean valid(boolean undo, boolean firstCommit) {
		return valid(undo,firstCommit,false);
	}

	boolean valid(boolean undo, boolean firstCommit, boolean paste) {
		if (!base.current(source(undo),firstCommit)) return false;
		var required = new HashMap<Long,Task>();
		var byNumber = new HashMap<Long,Task>();
		for (var identity : union) {
			if (!identity.valid(project(),firstCommit) || required.put(identity.uid(),identity.task()) != null) return false;
			if (firstCommit && byNumber.put(identity.displayId(),identity.task()) != null) return false;
		}
		int remaining = required.size();
		// A scripted row can appear twice by identity. It is not two owners of one ID.
		var seen = paste ? new IdentityHashMap<Task,Boolean>() : null;
		for (Task t : project().getTaskList()) {
			if (seen != null && seen.put(t, Boolean.TRUE) != null) continue;
			if (required.containsKey(t.getUniqueId())) {
				if (required.put(t.getUniqueId(), null) != t) return false;
				remaining--;
			}
			if (firstCommit && byNumber.containsKey(t.getId()) && byNumber.put(t.getId(), null) != t) return false;
		}
		if (remaining != 0) return false;
		for (Arc arc : destination(undo)) {
			if (!added(arc,undo)) continue;
			Dependency d = arc.edge();
			if (undo && (originalIndex(arc) < 0 || !paste && originalIndex(arc) > reciprocal(arc).size())) return false;
			if (d.getPredecessor() != arc.from() || d.getSuccessor() != arc.to() || d.getLag() != arc.lag()
					|| d.getDependencyKind() != arc.type() || d.isDisabled() || d.isCrossProject()
					|| arc.from().getSuccessorList().findRight(arc.to()) != null
					|| arc.to().getPredecessorList().findLeft(arc.from()) != null) return false;
			try {
				DependencyService.getInstance().validateExplicitLinkEndpoints(arc.from(),arc.to());
				if (paste) {
					if (d.isLinkToParent() || d.isLinkToChild()) return false;
				} else d.testValid(false);
			} catch (InvalidAssociationException denied) { return false; }
		}
		return true;
	}

	/** Each prefix must be legal: legacy field setters validate and commit one cell at a time. */
	static boolean safeLegacyOrder(List<TaskCellLinkPlan> plans) {
		var graph = new DependencyGraph.Proposal();
		var edited = new IdentityHashMap<AssociationList,TaskCellLinkPlan>();
		var values = new IdentityHashMap<Dependency,Arc>();
		for (var plan : plans) {
			if (edited.put(plan.editedList(),plan) != null) return false;
			var actual = graph.edges(plan.row(),plan.base.predecessors);
			for (var arc : plan.after) {
				if (graph.closesCycle(arc.from(),arc.to())
						&& !graph.hasEdge(arc.from(),arc.to())) return false;
			}
			for (var edge : actual) {
				var arc = Arc.read(edge);
				if (plan.after.stream().noneMatch(a -> a.from() == arc.from() && a.to() == arc.to()))
					graph.replace(edge,false);
			}
			for (var arc : plan.after) {
				var edge = graph.findEdge(arc.from(),arc.to());
				if (edge == null) {
					edge = arc.edge();
					graph.replace(edge,true);
				}
				values.put(edge,arc);
			}
		}
		for (var plan : plans) {
			if (graph.edges(plan.row(),plan.base.predecessors).size() != plan.after.size()) return false;
			for (var arc : plan.after) {
				var edge = graph.findEdge(arc.from(),arc.to());
				var finalValue = values.get(edge);
				if (finalValue == null || arc.type() != finalValue.type() || arc.lag() != finalValue.lag()) return false;
			}
		}
		return true;
	}

	static boolean finalGraphValid(List<TaskCellLinkPlan> plans, boolean undo) {
		var proposed = new DependencyGraph.Proposal();
		var sizes = new IdentityHashMap<AssociationList,Integer>();
		for (var plan : plans) for (var arc : plan.source(undo))
			if (plan.removed(arc, undo)) {
				proposed.replace(arc.edge(), false);
				var peer = plan.reciprocal(arc);
				sizes.put(peer, sizes.getOrDefault(peer, peer.size()) - 1);
			}
		for (var plan : plans) for (var arc : plan.destination(undo))
			if (plan.added(arc, undo)) {
				proposed.replace(arc.edge(), true);
				var peer = plan.reciprocal(arc);
				sizes.put(peer, sizes.getOrDefault(peer, peer.size()) + 1);
			}
		for (var plan : plans) for (var arc : plan.destination(undo))
			if (plan.added(arc, undo) && (proposed.closesCycle(arc.from(), arc.to())
					|| undo && plan.originalIndex(arc) >= sizes.get(plan.reciprocal(arc)))) return false;
		return true;
	}
}
