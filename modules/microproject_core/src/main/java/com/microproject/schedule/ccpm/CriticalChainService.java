/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static com.microproject.ccpm.BufferMath.scaled;

import com.microproject.ccpm.BufferMath;
import com.microproject.ccpm.BufferMath.BufferAssignment;
import com.microproject.ccpm.BufferMath.ResourceBufferInput;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.CalendarRules;
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.assignment.contour.ContourBucketIntervalGenerator;
import com.microproject.model.assignment.contour.AbstractContourBucket;
import com.microproject.datatype.Duration;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectHierarchyQueries;
import com.microproject.model.task.Task;
import com.microproject.undo.EditSupport;
import com.microproject.undo.ScheduleEdit;

/**
 * CCPM coordinator built on the normal scheduler and deterministic resource
 * leveling. It does not change a project until {@link #apply(Project, Collection)}
 * is explicitly called.
 */
public final class CriticalChainService {
	public static final class DuplicateTaskIdentityException extends IllegalStateException {
		private static final long serialVersionUID = 1L;

		public DuplicateTaskIdentityException(long uniqueId) {
			super("Critical chain cannot distinguish tasks with duplicate unique ID " + uniqueId);
		}
	}
	/** Generation guard shared by asynchronous Analyze/Apply/Refresh callers. */
	public static final class Generation {
		private final AtomicLong value = new AtomicLong();
		public long begin() { return value.incrementAndGet(); }
		public long current() { return value.get(); }
		public boolean isCurrent(long token) { return token == value.get(); }
		public boolean accept(long token, Runnable completion) {
			Objects.requireNonNull(completion, "completion");
			if (!isCurrent(token)) return false;
			completion.run();
			return true;
		}
	}

	/** Outcome of clearing CCPM state, including a report when the baseline was edited. */
	public record ClearResult(boolean cleared, boolean baselineEdited, Baseline discardedBaseline) { }
	public enum BufferStatus { GREEN, AMBER, RED }
	/** Stable semantic category used by all CCPM projections. */
	public enum BufferKind { PROJECT, FEEDING, RESOURCE }
	public record ChainEdge(long predecessorTaskId, long successorTaskId, Kind kind) {
		public enum Kind { DEPENDENCY, RESOURCE_CONSTRAINT }
	}

	/** Immutable buffer measurement. Consumption is never allowed to exceed the planned amount. */
	public record Buffer(long plannedMillis, long consumedMillis, long remainingMillis, double consumptionRatio,
		BufferStatus status, BufferKind kind) {
		public Buffer {
			Objects.requireNonNull(status, "status");
			Objects.requireNonNull(kind, "kind");
			if (plannedMillis < 0L || consumedMillis < 0L || remainingMillis < 0L || !Double.isFinite(consumptionRatio)) {
				throw new IllegalArgumentException("Invalid CCPM buffer");
			}
		}
		/** Source-compatible constructor for callers predating typed buffers. */
		public Buffer(long plannedMillis, long consumedMillis, long remainingMillis, double consumptionRatio,
			BufferStatus status) {
			this(plannedMillis, consumedMillis, remainingMillis, consumptionRatio, status, BufferKind.PROJECT);
		}
	}

	/** Immutable reference captured when a CCPM plan is applied, and persisted only in mpo. */
	public record Baseline(long projectFinishMillis, long projectBufferMillis, double bufferFraction,
		List<Long> criticalTaskIds, Map<Long, Long> feedingTaskStartMillis, Map<Long, Long> feedingBufferMillis,
		boolean allResources, List<Long> resourceIds, String observationId) implements com.microproject.transaction.ModelMemento.DocumentContent {
		public Baseline {
			if (projectFinishMillis < 0L || projectBufferMillis < 0L || Double.isNaN(bufferFraction)
				|| bufferFraction < 0D || bufferFraction > 1D) throw new IllegalArgumentException("Invalid CCPM baseline");
			criticalTaskIds = List.copyOf(criticalTaskIds);
			feedingTaskStartMillis = Map.copyOf(feedingTaskStartMillis);
			feedingBufferMillis = Map.copyOf(feedingBufferMillis);
			resourceIds = List.copyOf(resourceIds);
		}
		public Baseline(long projectFinishMillis, long projectBufferMillis, double bufferFraction,
				List<Long> criticalTaskIds, Map<Long, Long> feedingTaskStartMillis, Map<Long, Long> feedingBufferMillis,
				boolean allResources, List<Long> resourceIds) {
			this(projectFinishMillis, projectBufferMillis, bufferFraction, criticalTaskIds, feedingTaskStartMillis,
				feedingBufferMillis, allResources, resourceIds, null);
		}

		public Baseline withObservationId(String originalId) {
			if (id().equals(originalId)) return this;
			return new Baseline(projectFinishMillis, projectBufferMillis, bufferFraction, criticalTaskIds,
				feedingTaskStartMillis, feedingBufferMillis, allResources, resourceIds, originalId);
		}

		/** Compatibility constructor for MPO files created before the scope was recorded. */
		public Baseline(long projectFinishMillis, long projectBufferMillis, double bufferFraction,
			List<Long> criticalTaskIds, Map<Long, Long> feedingTaskStartMillis, Map<Long, Long> feedingBufferMillis) {
			this(projectFinishMillis, projectBufferMillis, bufferFraction, criticalTaskIds, feedingTaskStartMillis,
				feedingBufferMillis, true, List.of());
		}
		/**
		 * Identifies this applied plan in buffer observations (#3353). It is derived from the stored values,
		 * unless MPO export remapped model IDs. In that case retain the original observation key.
		 */
		public String id() {
			if (observationId != null) return observationId;
			String values = projectFinishMillis + "|" + projectBufferMillis + "|" + bufferFraction + "|" + criticalTaskIds
				+ "|" + new java.util.TreeMap<>(feedingTaskStartMillis) + "|" + new java.util.TreeMap<>(feedingBufferMillis)
				+ "|" + allResources + "|" + resourceIds;
			return java.util.UUID.nameUUIDFromBytes(values.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
		}
	}

	/** CCPM options. They are persisted by MPOF's optional settings.xml entry. */
	public static final class Settings implements Serializable, com.microproject.transaction.ModelMemento.DocumentContent {
		private static final long serialVersionUID = 1L;
		private boolean enabled;
		private double bufferFraction = 0.5D;
		private ResourceLevelingService.Order levelingOrder = ResourceLevelingService.Order.PRIORITY_STANDARD;
		private boolean onlyWithinAvailableSlack;
		private boolean allowTaskSplits = true;
		private boolean levelAssignments = true;
		private boolean includeProposedResources;
		private boolean levelManuallyScheduledTasks;
		private ResourceLevelingService.Sensitivity sensitivity = ResourceLevelingService.Sensitivity.DAY;

		public boolean isEnabled() { return enabled; }
		public void setEnabled(boolean enabled) { this.enabled = enabled; }
		public double getBufferFraction() { return bufferFraction; }
		public void setBufferFraction(double bufferFraction) {
			if (Double.isNaN(bufferFraction) || bufferFraction < 0D || bufferFraction > 1D) {
				throw new IllegalArgumentException("bufferFraction must be between 0 and 1");
			}
			this.bufferFraction = bufferFraction;
		}
		public ResourceLevelingService.Order getLevelingOrder() { return levelingOrder; }
		public void setLevelingOrder(ResourceLevelingService.Order levelingOrder) {
			this.levelingOrder = Objects.requireNonNull(levelingOrder, "levelingOrder");
		}
		public boolean isOnlyWithinAvailableSlack() { return onlyWithinAvailableSlack; }
		public void setOnlyWithinAvailableSlack(boolean onlyWithinAvailableSlack) { this.onlyWithinAvailableSlack = onlyWithinAvailableSlack; }
		public boolean isAllowTaskSplits() { return allowTaskSplits; }
		public void setAllowTaskSplits(boolean allowTaskSplits) { this.allowTaskSplits = allowTaskSplits; }
		public boolean isLevelAssignments() { return levelAssignments; }
		public void setLevelAssignments(boolean levelAssignments) { this.levelAssignments = levelAssignments; }
		public boolean isIncludeProposedResources() { return includeProposedResources; }
		public void setIncludeProposedResources(boolean includeProposedResources) { this.includeProposedResources = includeProposedResources; }
		public boolean isLevelManuallyScheduledTasks() { return levelManuallyScheduledTasks; }
		public void setLevelManuallyScheduledTasks(boolean levelManuallyScheduledTasks) { this.levelManuallyScheduledTasks = levelManuallyScheduledTasks; }
		public ResourceLevelingService.Sensitivity getSensitivity() { return sensitivity; }
		public void setSensitivity(ResourceLevelingService.Sensitivity sensitivity) {
			this.sensitivity = Objects.requireNonNull(sensitivity, "sensitivity");
		}
		public Settings copy() {
			Settings copy = new Settings();
			copy.enabled = enabled;
			copy.bufferFraction = bufferFraction;
			copy.levelingOrder = levelingOrder;
			copy.onlyWithinAvailableSlack = onlyWithinAvailableSlack;
			copy.allowTaskSplits = allowTaskSplits;
			copy.levelAssignments = levelAssignments;
			copy.includeProposedResources = includeProposedResources;
			copy.levelManuallyScheduledTasks = levelManuallyScheduledTasks;
			copy.sensitivity = sensitivity;
			return copy;
		}
	}

	public record Analysis(ResourceLevelingService.Plan levelingPlan, List<Long> criticalTaskIds,
		long projectBufferMillis, Map<Long, Long> feedingBufferMillis, Buffer projectBuffer,
		Map<Long, Buffer> feedingBuffers, Map<Long, List<Long>> resourcePredecessors,
		List<ChainEdge> graphEdges, Map<Long, Buffer> resourceBuffers) {
		public Analysis {
			criticalTaskIds = List.copyOf(criticalTaskIds);
			feedingBufferMillis = Map.copyOf(feedingBufferMillis);
			feedingBuffers = Map.copyOf(feedingBuffers);
			resourcePredecessors = Map.copyOf(resourcePredecessors);
			graphEdges = List.copyOf(graphEdges);
			resourceBuffers = Map.copyOf(resourceBuffers);
		}
		/** Source-compatible constructor for untyped analysis fixtures. */
		public Analysis(ResourceLevelingService.Plan levelingPlan, List<Long> criticalTaskIds,
			long projectBufferMillis, Map<Long, Long> feedingBufferMillis, Buffer projectBuffer,
			Map<Long, Buffer> feedingBuffers, Map<Long, List<Long>> resourcePredecessors,
			List<ChainEdge> graphEdges) {
			this(levelingPlan, criticalTaskIds, projectBufferMillis, feedingBufferMillis, projectBuffer,
				feedingBuffers, resourcePredecessors, graphEdges, Map.of());
		}
	}

	/**
	 * The one analysis version displayed by Gantt, network and buffer surfaces.
	 * It is document-scoped but intentionally not serialized: a reopened project
	 * creates a fresh, internally consistent analysis from its persisted baseline.
	 */
	private static final class AnalysisSnapshot implements com.microproject.transaction.ModelMemento.DocumentContent {
		private final Analysis analysis;
		private final long fingerprint;
		private AnalysisSnapshot(Analysis analysis, long fingerprint) { this.analysis = analysis; this.fingerprint = fingerprint; }
	}

	/**
	 * A buffer of the applied plan at its place on the time axis of its task: the project buffer follows the
	 * promised finish, on the task that finishes last; a feeding buffer leads up to the chain task it protects.
	 */
	public record AppliedBuffer(Task task, long start, long end, Buffer buffer) { }

	private record State(Settings settings, Baseline baseline, Analysis analysis, BufferHistoryState history,
		PlanGenerations generations) { }

	public Settings settings(Project project) {
		Objects.requireNonNull(project, "project");
		return project.getOrCreateTransientDocumentState(Settings.class, Settings::new);
	}

	/** Returns configured settings without creating CCPM state for an ordinary project. */
	public Settings findSettings(Project project) {
		return project == null ? null : project.findTransientDocumentState(Settings.class);
	}

	/** CCPM state needs mpo; legacy POD deliberately has no CCPM extension. */
	public boolean requiresMpo(Project project) {
		Settings settings = findSettings(project);
		return settings != null && settings.isEnabled() || hasGenerations(project);
	}

	private static boolean hasGenerations(Project project) {
		return project != null && project.findTransientDocumentState(PlanGenerations.class) != null;
	}

	public void forget(Project project) {
		if (project != null) {
			PlanGenerations.read(project).close(project).restore(project);
			project.removeTransientDocumentState(Settings.class);
			project.removeTransientDocumentState(Baseline.class);
			project.removeTransientDocumentState(AnalysisSnapshot.class);
			project.removeTransientDocumentState(CriticalChainBufferHistory.class);
		}
	}

	/** Removes CCPM state while participating in a caller-owned undo transaction. */
	public void forget(Project project, EditSupport editSupport) {
		if (project == null) return;
		State before = captureState(project);
		forget(project);
		postStateEdit(project, editSupport, before, captureState(project));
	}

	public Baseline findBaseline(Project project) {
		return project == null ? null : project.findTransientDocumentState(Baseline.class);
	}

	/** Returns the last display snapshot without recalculating it. */
	public Analysis findAnalysis(Project project) {
		AnalysisSnapshot snapshot = project == null ? null : project.findTransientDocumentState(AnalysisSnapshot.class);
		return snapshot == null ? null : snapshot.analysis;
	}

	/** Reconstructs active-generation buffer history using actual date fields only. */
	public CriticalChainReplay.Replay reconstructHistory(Project project) {
		if (project == null) return new CriticalChainReplay.Replay(List.of(), "Project is missing", null);
		PlanGenerations.Plan active = PlanGenerations.read(project).active();
		if (active == null) return new CriticalChainReplay.Replay(List.of(), "No active CCPM plan generation", null);
		return CriticalChainReplay.replay(active, PlanGenerations.captureActuals(project, active));
	}

	/**
	 * Gets a current analysis for every read-only CCPM surface.  The user may
	 * edit duration, remaining work, or progress between two openings of a
	 * status dialog, so reusing an old snapshot would show a stale buffer value.
	 * The chain, its resource constraints and the feeding buffers stay those of the applied plan.
	 */
	public Analysis analysis(Project project) {
		Settings settings = findSettings(project);
		if (settings == null || !settings.isEnabled() || !canMeasureProjectBuffer(project, findBaseline(project))) return null;
		// Rebuild every read surface. Dependencies, assignments, calendars, and
		// resource availability can change without changing a task's own dates.
		Analysis analysis = appliedView(project, preview(project, resourcesForBaseline(project), settings));
		rememberAnalysis(project, analysis);
		return analysis;
	}

	/**
	 * The buffers of the applied plan with their consumption at the current dates, without leveling, so a chart can
	 * ask for them on every paint. Resource buffers have no place on a task. Nothing in the project changes. Empty
	 * while no plan is applied, or when two tasks share an ID.
	 */
	public List<AppliedBuffer> appliedBuffers(Project project) {
		Settings settings = findSettings(project);
		Baseline baseline = findBaseline(project);
		if (settings == null || !settings.isEnabled() || !canMeasureProjectBuffer(project, baseline)) return List.of();
		WorkCalendar calendar = project.getEffectiveWorkCalendar();
		Set<Long> chain = Set.copyOf(baseline.criticalTaskIds());
		List<AppliedBuffer> feeding = new ArrayList<>(baseline.feedingBufferMillis().size());
		Map<Long, Task> ids = new HashMap<>();
		Task last = null;
		for (Task task : project.getTaskList()) {
			Task sameId = ids.put(Long.valueOf(task.getUniqueId()), task);
			if (sameId == task) continue;
			if (sameId != null) return List.of();
			if (task.isSummary()) continue;
			// A finish milestone ends with the work before it and is the end of the plan.
			if (last == null || task.getEnd() > last.getEnd()
				|| task.getEnd() == last.getEnd() && (chain.contains(task.getUniqueId()) || !chain.contains(last.getUniqueId())))
				last = task;
			Buffer fixed = fixedFeedingBuffer(project, baseline, task);
			if (fixed == null) continue;
			feeding.add(new AppliedBuffer(task, calendar.add(task.getStart(), -fixed.plannedMillis(), false), task.getStart(),
				fixed));
		}
		if (last == null || last.getEnd() <= 0L || baseline.projectBufferMillis() <= 0L) return List.copyOf(feeding);
		feeding.add(new AppliedBuffer(last, baseline.projectFinishMillis(),
			calendar.add(baseline.projectFinishMillis(), baseline.projectBufferMillis(), true),
			buffer(baseline.projectBufferMillis(), workingDelay(project, baseline.projectFinishMillis(), last.getEnd()))));
		return List.copyOf(feeding);
	}

	/** Immutable-only work item; compute() never reads a live project. */
	public static final class ResourceWork {
		private final ResourceConstraints constraints;
		private final List<ResourceBufferInput> buffers;
		private final double fraction;
		private ResourceWork(ResourceConstraints constraints, List<ResourceBufferInput> buffers, double fraction) {
			this.constraints = constraints; this.buffers = buffers; this.fraction = fraction;
		}
		public ResourceWorkResult compute() { return new ResourceWorkResult(this, resourceGraph(resourceLinks(constraints)), resourceBuffers(buffers, fraction)); }
	}
	public static final class ResourceWorkResult {
		private final ResourceWork work;
		private final ResourceGraph graph;
		private final Map<Long, Buffer> buffers;
		private ResourceWorkResult(ResourceWork work, ResourceGraph graph, Map<Long, Buffer> buffers) {
			this.work = work; this.graph = graph; this.buffers = buffers;
		}
	}
	/** Caller-owned model references remain on the model thread. */
	public static final class PendingAnalysis {
		private final Project project;
		private final Settings settings;
		private final Baseline baseline;
		private final long revision;
		private final ResourceLevelingService.Plan plan;
		private final ResourceCapture capture;
		private final ResourceWork work;
		private PendingAnalysis(Project project, Settings settings, Baseline baseline,
			ResourceLevelingService.Plan plan, ResourceCapture capture) {
			this.project = project; this.settings = settings.copy(); this.baseline = baseline;
			this.revision = project.getMutationState().revision(); this.plan = plan; this.capture = capture;
			this.work = new ResourceWork(capture.constraints(), capture.buffers(), settings.getBufferFraction());
		}
		public ResourceWork work() { return work; }
	}

	/** Captures the status analysis on the model thread. Leveling remains synchronous. */
	public PendingAnalysis prepareAnalysis(Project project) {
		Settings settings = findSettings(project);
		Baseline baseline = findBaseline(project);
		if (settings == null || !settings.isEnabled() || !canMeasureProjectBuffer(project, baseline)) return null;
		Settings copy = settings.copy();
		Collection<? extends Resource> resources = resourcesForBaseline(project);
		assertUnambiguousTaskIds(project, resources);
		ResourceLevelingService.Options options = levelingOptions(copy);
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(project, resources, options);
		return new PendingAnalysis(project, copy, baseline, plan, captureResourceConstraints(project, resources));
	}

	/** Returns null for a stale result; finish on the model thread. */
	public Analysis finishAnalysis(PendingAnalysis pending, ResourceWorkResult result) {
		Objects.requireNonNull(pending, "pending");
		if (result == null || result.work != pending.work) throw new IllegalArgumentException("Mismatched CCPM work result");
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			Project project = pending.project;
			if (project.getMutationState().revision() != pending.revision
				|| !Objects.equals(findBaseline(project), pending.baseline)
				|| !canMeasureProjectBuffer(project, pending.baseline)
				|| !sameSettings(findSettings(project), pending.settings)) return null;
			try { pending.plan.assertCurrent(); } catch (IllegalStateException stale) { return null; }
			Collection<? extends Resource> resources = resourcesForBaseline(project);
			assertUnambiguousTaskIds(project, resources);
			ResourceCapture current = captureResourceConstraints(project, resources);
			if (!current.sameInputs(pending.capture)) return null;
			Analysis analysis = appliedView(project,
				analyze(project, pending.plan, pending.settings, current, result.graph, result.buffers));
			rememberAnalysis(project, analysis);
			return analysis;
		});
	}

	private static boolean sameSettings(Settings left, Settings right) {
		return left != null && left.isEnabled() == right.isEnabled()
			&& Double.compare(left.getBufferFraction(), right.getBufferFraction()) == 0
			&& left.getLevelingOrder() == right.getLevelingOrder() && left.getSensitivity() == right.getSensitivity()
			&& left.isOnlyWithinAvailableSlack() == right.isOnlyWithinAvailableSlack()
			&& left.isAllowTaskSplits() == right.isAllowTaskSplits()
			&& left.isLevelAssignments() == right.isLevelAssignments()
			&& left.isIncludeProposedResources() == right.isIncludeProposedResources()
			&& left.isLevelManuallyScheduledTasks() == right.isLevelManuallyScheduledTasks();
	}

	/** True when XLSX cannot preserve the project's current CCPM annotations. Does not create settings. */
	public boolean hasMpoOnlyState(Project project) {
		Settings settings = findSettings(project);
		if ((settings != null && !sameSettings(settings, new Settings())) || findBaseline(project) != null || hasGenerations(project)) return true;
		CriticalChainBufferHistory history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		return history != null && (!history.points().isEmpty() || !history.retractions().isEmpty());
	}

	/** Restores the mpo-only reference used to measure later schedule slippage. */
	public void restoreBaseline(Project project, Baseline baseline) {
		Objects.requireNonNull(project, "project");
		project.removeTransientDocumentState(Baseline.class);
		project.removeTransientDocumentState(AnalysisSnapshot.class);
		if (baseline != null) project.getOrCreateTransientDocumentState(Baseline.class, () -> baseline);
	}

	public Analysis preview(Project project, Collection<? extends Resource> resources) {
		return preview(project, resources, settingsOrDefault(project));
	}

	public Analysis preview(Project project, Collection<? extends Resource> resources, Settings settings) {
		return computePreview(project, resources, settings).analysis();
	}

	private record PreviewInputs(Analysis analysis, ResourceCapture resources) { }
	private PreviewInputs computePreview(Project project, Collection<? extends Resource> resources, Settings settings) {
		Objects.requireNonNull(settings, "settings");
		Objects.requireNonNull(project, "project");
		if (settings.isEnabled()) assertUnambiguousTaskIds(project, resources);
		ResourceLevelingService.Options options = levelingOptions(settings);
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(project, resources, options);
		if (!settings.isEnabled()) {
			try {
				assertUnambiguousTaskIds(project, resources);
			} catch (DuplicateTaskIdentityException ambiguous) {
				return new PreviewInputs(new Analysis(plan, List.of(), 0L, Map.of(), null, Map.of(), Map.of(), List.of(), Map.of()), null);
			}
		}
		var capture = captureResourceConstraints(project, resources);
		return new PreviewInputs(analyze(project, plan, settings, capture), capture);
	}

	/** Leveling options for a CCPM run: the whole project span, with the CCPM settings' choices. */
	private static ResourceLevelingService.Options levelingOptions(Settings settings) {
		return new ResourceLevelingService.Options(settings.getLevelingOrder(),
			settings.isOnlyWithinAvailableSlack(), settings.isAllowTaskSplits(), Long.MIN_VALUE, Long.MAX_VALUE,
			settings.isIncludeProposedResources(), settings.getSensitivity(), settings.isLevelAssignments(), settings.isLevelManuallyScheduledTasks());
	}

	private Settings settingsOrDefault(Project project) {
		Objects.requireNonNull(project, "project");
		Settings settings = findSettings(project);
		return settings == null ? new Settings() : settings;
	}

	/** A dialog proposal belongs to one document; scope and settings are frozen at preview time. */
	public static final class Proposal {
		private final Project owner;
		private final List<Resource> scope;
		private final Settings settings;
		private final Analysis analysis;
		private final long revision, projectFinish;
		private final ResourceCapture resources;
		private final Baseline baseline;
		private final List<Resource> members;
		private final List<LeafInput> leaves;
		private final WorkCalendar projectCalendar;
		private final Map<WorkCalendar, CalendarRules> rules = new java.util.IdentityHashMap<>();
		private boolean consumed;
		private Proposal(Project owner, List<Resource> scope, Settings settings, PreviewInputs inputs) {
			this.owner = owner;
			this.scope = scope;
			this.settings = settings;
			this.analysis = inputs.analysis();
			resources = inputs.resources();
			projectFinish = currentProjectFinish(owner);
			revision = owner.getMutationState().revision();
			baseline = owner.findTransientDocumentState(Baseline.class);
			members = List.copyOf(owner.getResourcePool().getResourceList());
			leaves = leafInputs(owner);
			projectCalendar = owner.getEffectiveWorkCalendar();
			rules.put(projectCalendar, CalendarRules.capture(projectCalendar));
			for (var leaf : leaves) rules.computeIfAbsent(leaf.calendar(), CalendarRules::capture);
		}
		public Analysis analysis() { return analysis; }
	}

	public static final class ReadOnlyPlanException extends IllegalStateException {
		private static final long serialVersionUID = 1L;
		private ReadOnlyPlanException() { super("CCPM plans cannot be changed in a read-only project"); }
	}

	public static final class StaleProposalException extends IllegalStateException {
		private static final long serialVersionUID = 1L;
		private StaleProposalException() { super("Preview the changed schedule again before applying"); }
	}

	/** The plan or its clearing is committed; only a display or another observer failed afterwards. Nothing was taken back. */
	public static final class CommittedPlanNoticeException extends IllegalStateException {
		private static final long serialVersionUID = 1L;
		private final transient Analysis applied;
		private final transient ClearResult cleared;
		private CommittedPlanNoticeException(Analysis applied, RuntimeException cause) {
			super("The CCPM plan was applied, but announcing it failed", cause);
			this.applied = applied;
			this.cleared = null;
		}
		private CommittedPlanNoticeException(ClearResult cleared, RuntimeException cause) {
			super("The CCPM plan was cleared, but announcing it failed", cause);
			this.applied = null;
			this.cleared = cleared;
		}
		/** The applied plan; null when the committed command was a clear. */
		public Analysis applied() { return applied; }
		/** The result of the clear; null when the committed command was an apply. */
		public ClearResult cleared() { return cleared; }
	}

	/** Publications run when the coordinator is released, so a failure after the plan returned is not a rollback. */
	private static <T> T coordinatedCommit(java.util.function.Supplier<T> operation,
			java.util.function.BiFunction<T, RuntimeException, CommittedPlanNoticeException> notice) {
		var committed = new java.util.concurrent.atomic.AtomicReference<T>();
		try {
			return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
				T result = operation.get();
				committed.set(result);
				return result;
			});
		} catch (RuntimeException failure) {
			if (committed.get() == null) throw failure;
			throw notice.apply(committed.get(), failure);
		}
	}

	// The leveling plan tracks selected resources and their assignments. A CCPM baseline also
	// includes unassigned tasks, even in a project with an entirely empty resource pool.
	private record LinkInput(Task predecessor, long uid, int type, long lag, boolean disabled) { }
	private record LeafInput(Task task, long uid, String name, long start, long end, long duration,
		long actualStart, long actualFinish, long constraint, int constraintType, int priority,
		long slack, long remaining, double progress, boolean inactive, boolean manual, boolean critical,
		WorkCalendar calendar, List<LinkInput> links) { }
	/** The analysis reads outline tasks while the baseline finish also reads model-only tasks. */
	private static List<Task> proposalTasks(Project project) {
		var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Task, Boolean>());
		var tasks = new ArrayList<Task>();
		for (Task task : project.getTaskList()) if (seen.add(task)) tasks.add(task);
		for (Task task : ProjectHierarchyQueries.outline(project)) if (seen.add(task)) tasks.add(task);
		return tasks;
	}
	private static List<LeafInput> leafInputs(Project project) {
		var leaves = new ArrayList<LeafInput>();
		for (Task task : proposalTasks(project)) {
			var links = new ArrayList<LinkInput>();
			for (Object value : task.getPredecessorList())
				if (value instanceof Dependency link && link.getPredecessor() instanceof Task previous)
					links.add(new LinkInput(previous, previous.getUniqueId(), link.getDependencyType(), link.getLag(), link.isDisabled()));
			leaves.add(new LeafInput(task, task.getUniqueId(), task.getName(), task.getStart(), task.getEnd(),
				task.getDuration(), task.getActualStart(), task.getActualFinish(), task.getConstraintDate(),
				task.getConstraintType(), task.getPriority(), task.getTotalSlack(), task.getRemainingDuration(),
				task.getPercentComplete(), task.isInactiveTask(), task.isManuallyScheduled(), task.isCritical(),
				task.getEffectiveWorkCalendar(), List.copyOf(links)));
		}
		return List.copyOf(leaves);
	}

	public Proposal prepareProposal(Project project, Collection<? extends Resource> resources, Settings requested) {
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			List<Resource> scope = resources == null || resources.isEmpty() ? null : List.copyOf(resources);
			var options = requested.copy();
			return new Proposal(project, scope, options, computePreview(project, scope, options));
		});
	}

	/** One task now and under a proposal. Direct: leveling moves it; otherwise it only follows a moved predecessor. */
	public record Movement(Task task, long start, long finish, long proposedStart, long proposedFinish, boolean direct) {
		public boolean moved() { return start != proposedStart || finish != proposedFinish; }
	}

	/** What applying a proposal gives: every leaf task's dates and the chain and buffers the apply fixes. */
	public record Outcome(List<Movement> movements, Analysis applied) { }

	/**
	 * The dates this exact proposal gives every leaf task, in outline order, with the chain and buffers of that
	 * schedule. The scheduler computes them in one trial that is taken back, so links, constraints and calendars
	 * count as they will on apply. Throws when it is stale.
	 */
	public Outcome movements(Project project, Proposal proposal) {
		Objects.requireNonNull(proposal);
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			if (project.isReadOnly()) throw new ReadOnlyPlanException();
			if (proposal.consumed) throw new StaleProposalException();
			assertProposalCurrent(project, proposal);
			var plan = proposal.analysis.levelingPlan();
			List<Task> leaves = proposalTasks(project).stream()
				.filter(task -> !task.isSummary() && !task.isSubproject()).toList();
			List<long[]> before = leaves.stream().map(task -> new long[] { task.getStart(), task.getEnd() }).toList();
			var after = onProposedSchedule(project, proposal, () -> Map.entry(dates(leaves), appliedValues(project, proposal)));
			var direct = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Task, Boolean>());
			direct.addAll(plan.affectedTasks());
			List<Movement> movements = new ArrayList<>(leaves.size());
			for (int index = 0; index < leaves.size(); index++) {
				long[] now = before.get(index), then = after.getKey().get(index);
				movements.add(new Movement(leaves.get(index), now[0], now[1], then[0], then[1], direct.contains(leaves.get(index))));
			}
			return new Outcome(List.copyOf(movements), after.getValue());
		});
	}

	/**
	 * The chain and buffers that applying this proposal fixes. The analysis of the proposal itself reads the schedule
	 * before leveling, so it misses tasks that only join the chain once their predecessors have moved. Nothing is
	 * changed. Throws when the proposal is stale.
	 */
	public Analysis appliedAnalysis(Project project, Proposal proposal) {
		Objects.requireNonNull(proposal);
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			if (proposal.consumed) throw new StaleProposalException();
			assertProposalCurrent(project, proposal);
			return onProposedSchedule(project, proposal, () -> appliedValues(project, proposal));
		});
	}

	private static <T> T onProposedSchedule(Project project, Proposal proposal, java.util.function.Supplier<T> read) {
		var plan = proposal.analysis.levelingPlan();
		return !plan.hasChanges() ? read.get() : com.microproject.model.task.ScheduleTrial.evaluate(project,
			() -> plan.apply((EditSupport) null), read);
	}

	/** The same analysis apply takes the baseline from; a freshly fixed baseline has consumed none of its buffers. */
	private Analysis appliedValues(Project project, Proposal proposal) {
		Analysis value = analyze(project, proposal.analysis.levelingPlan(), proposal.settings, proposal.resources);
		Map<Long, Buffer> feeding = LinkedHashMap.newLinkedHashMap(value.feedingBufferMillis().size());
		value.feedingBufferMillis().forEach((id, planned) -> feeding.put(id, buffer(planned, 0L, BufferKind.FEEDING)));
		return new Analysis(value.levelingPlan(), value.criticalTaskIds(), value.projectBufferMillis(),
			value.feedingBufferMillis(), buffer(value.projectBufferMillis(), 0L), feeding, value.resourcePredecessors(),
			value.graphEdges(), value.resourceBuffers());
	}

	/** Whether the displayed proposal still describes the document; a proposal is applied at most once. */
	public boolean isCurrent(Project project, Proposal proposal) {
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			try {
				if (project.isReadOnly()) return false;
				if (proposal.consumed) return false;
				assertProposalCurrent(project, proposal);
				return true;
			} catch (StaleProposalException stale) {
				return false;
			}
		});
	}

	public Analysis applyProposal(Project project, Proposal proposal) {
		Objects.requireNonNull(proposal);
		return coordinatedCommit(() -> {
			if (proposal.owner != project || proposal.consumed || !proposal.settings.isEnabled())
				throw new StaleProposalException();
			// A failed attempt (including stale inputs) must return to Preview rather than
			// permit retrying the same token after inputs change back.
			proposal.consumed = true;
			if (project.isReadOnly()) throw new ReadOnlyPlanException();
			ResourceCapture current = assertProposalCurrent(project, proposal);
			return applyPlan(project, proposal.scope, proposal.settings, proposal.analysis.levelingPlan(), current);
		}, CommittedPlanNoticeException::new);
	}

	/**
	 * What shortening the remaining estimates and leveling again would give. Holds values only. The project buffer is
	 * the time taken out of the new critical chain times the chosen share; it replaces the earlier buffer.
	 */
	public static final class CompressionProposal {
		private final Proposal base;
		private final DurationCompressionPlan durations;
		private final List<Movement> movements;
		private final int conflictsBefore, conflictsAfter;
		private CompressionProposal(Proposal base, DurationCompressionPlan durations, List<Movement> movements,
				int conflictsBefore, int conflictsAfter) {
			this.base = base;
			this.durations = durations;
			this.movements = List.copyOf(movements);
			this.conflictsBefore = conflictsBefore;
			this.conflictsAfter = conflictsAfter;
		}
		public DurationCompressionPlan durations() { return durations; }
		/** Every leaf task now and after shortening and leveling. Direct: its own duration changes. */
		public List<Movement> movements() { return movements; }
		public int conflictsBefore() { return conflictsBefore; }
		/** Tasks whose resource conflict the shortened plan leaves open. */
		public int conflictsAfter() { return conflictsAfter; }
		/** Latest task finish, without the buffer, now and as proposed. */
		public long finish() { return movements.stream().mapToLong(Movement::finish).max().orElse(0L); }
		public long proposedFinish() { return movements.stream().mapToLong(Movement::proposedFinish).max().orElse(0L); }
	}

	private record Shortened(List<long[]> dates, Map<Long, List<Long>> resourcePredecessors, int unresolved) { }

	/** Calculates a shortening without changing the document. Keeping every duration is a valid choice. */
	public CompressionProposal prepareCompression(Project project, Collection<? extends Resource> resources,
			Settings requested, DurationCompressionPlan.Options options) {
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			if (project.isReadOnly()) throw new ReadOnlyPlanException();
			Proposal base = prepareProposal(project, resources, requested);
			if (!base.settings.isEnabled()) throw new IllegalStateException("Enable CCPM before shortening a critical chain");
			// The proposed durations follow from the options alone; only the chain depends on the leveling after them.
			Map<Task, Long> shortened = shortenedTasks(project, DurationCompressionPlan.calculate(project, base.analysis, options));
			List<Task> leaves = proposalTasks(project).stream()
				.filter(task -> !task.isSummary() && !task.isSubproject()).toList();
			List<long[]> before = dates(leaves);
			Shortened after = com.microproject.model.task.ScheduleTrial.evaluate(project, () -> shorten(project, shortened), () -> {
				var next = computePreview(project, base.scope, base.settings);
				var plan = next.analysis().levelingPlan();
				plan.apply((EditSupport) null);
				return new Shortened(dates(leaves), next.analysis().resourcePredecessors(), openTasks(plan));
			});
			var ordered = new Analysis(base.analysis.levelingPlan(), List.of(), 0L, Map.of(), null, Map.of(),
				after.resourcePredecessors(), List.of(), Map.of());
			var durations = DurationCompressionPlan.calculate(project, ordered, options);
			List<Movement> movements = new ArrayList<>(leaves.size());
			for (int index = 0; index < leaves.size(); index++) {
				long[] now = before.get(index), then = after.dates().get(index);
				movements.add(new Movement(leaves.get(index), now[0], now[1], then[0], then[1],
					shortened.containsKey(leaves.get(index))));
			}
			var shown = base.analysis.levelingPlan();
			var conflicting = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Task, Boolean>());
			conflicting.addAll(shown.affectedTasks());
			shown.unresolved().forEach(conflict -> conflicting.add(conflict.task()));
			return new CompressionProposal(base, durations, movements, conflicting.size(), after.unresolved());
		});
	}

	public boolean isCurrent(Project project, CompressionProposal proposal) {
		return isCurrent(project, proposal.base);
	}

	/** Commits the durations, the leveling, and the new baseline as shown, as one Undo step, or changes nothing. */
	public Analysis applyCompression(Project project, CompressionProposal proposal) {
		Objects.requireNonNull(proposal);
		return coordinatedCommit(() -> {
			Proposal base = proposal.base;
			if (base.consumed) throw new StaleProposalException();
			base.consumed = true;
			if (project.isReadOnly()) throw new ReadOnlyPlanException();
			assertProposalCurrent(project, base);
			if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
			return asOneCommand(project, () -> {
				shortenWithUndo(project, shortenedTasks(project, proposal.durations));
				var next = computePreview(project, base.scope, base.settings);
				Analysis result = applyPlan(project, base.scope, base.settings, next.analysis().levelingPlan(),
					next.resources(), Long.valueOf(proposal.durations.projectBufferMillis()));
				for (Movement row : proposal.movements)
					if (row.task().getStart() != row.proposedStart() || row.task().getEnd() != row.proposedFinish())
						throw new StaleProposalException();
				return result;
			});
		}, CommittedPlanNoticeException::new);
	}

	private static List<long[]> dates(List<Task> tasks) {
		return tasks.stream().map(task -> new long[] { task.getStart(), task.getEnd() }).toList();
	}

	private static int openTasks(ResourceLevelingService.Plan plan) {
		var open = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Task, Boolean>());
		plan.unresolved().forEach(conflict -> open.add(conflict.task()));
		return open.size();
	}

	private static Map<Task, Long> shortenedTasks(Project project, DurationCompressionPlan plan) {
		Map<Task, Long> shortened = new java.util.IdentityHashMap<>();
		for (Task task : proposalTasks(project)) {
			Long proposed = plan.proposedDurations().get(Long.valueOf(task.getUniqueId()));
			if (proposed != null && !task.isSummary() && proposed.longValue() < Duration.millis(task.getDuration()))
				shortened.put(task, proposed);
		}
		return shortened;
	}

	private static void shorten(Project project, Map<Task, Long> shortened) {
		shortened.forEach((task, duration) -> {
			var normal = (com.microproject.model.task.NormalTask) task;
			// A plain value would clear the "estimated" mark; without unit bits the display unit stays.
			normal.setDuration(Duration.setAsEstimated(duration.longValue(), normal.isEstimated()));
		});
		project.recalculate();
	}

	private static void shortenWithUndo(Project project, Map<Task, Long> shortened) {
		if (shortened.isEmpty()) return;
		Map<Task, Object> before = details(shortened);
		shorten(project, shortened);
		Map<Task, Object> after = details(shortened);
		EditSupport editSupport = project.getUndoController().getEditSupport();
		if (editSupport != null) ScheduleEdit.postChange(editSupport, () -> "Critical Chain",
			() -> restoreDetails(project, before), () -> restoreDetails(project, after));
	}

	private static Map<Task, Object> details(Map<Task, Long> tasks) {
		Map<Task, Object> details = new java.util.IdentityHashMap<>();
		tasks.keySet().forEach(task -> details.put(task, task.backupDetail()));
		return details;
	}

	private static void restoreDetails(Project project, Map<Task, Object> details) {
		details.forEach((task, detail) -> {
			task.restoreDetail(project, detail, false);
			task.setDirty(true);
		});
		project.recalculate();
		project.setGroupDirty(true);
	}

	/** Checks every input of the displayed proposal and returns the resource capture that matches it. */
	private ResourceCapture assertProposalCurrent(Project project, Proposal proposal) {
		if (proposal.owner != project || !proposal.settings.isEnabled()) throw new StaleProposalException();
		assertUnambiguousTaskIds(project, proposal.scope);
		if (project.getMutationState().revision() != proposal.revision || currentProjectFinish(project) != proposal.projectFinish
			|| project.getEffectiveWorkCalendar() != proposal.projectCalendar
			|| findBaseline(project) != proposal.baseline || !proposal.leaves.equals(leafInputs(project))
			|| !proposal.members.equals(List.copyOf(project.getResourcePool().getResourceList())))
			throw new StaleProposalException();
		for (var entry : proposal.rules.entrySet())
			if (entry.getValue().differenceFrom(CalendarRules.capture(entry.getKey())) != null)
				throw new StaleProposalException();
		var shown = proposal.analysis.levelingPlan();
		try { shown.assertCurrent(); }
		catch (IllegalStateException stale) { throw new StaleProposalException(); }
		// Revalidate the exact resource intervals/work totals and the displayed projection
		// using the SAME leveling plan. Never replace it with an independently generated plan.
		ResourceCapture current = captureResourceConstraints(project, proposal.scope);
		if (!proposal.resources.sameInputs(current) || !analyze(project, shown, proposal.settings, current).equals(proposal.analysis))
			throw new StaleProposalException();
		return current;
	}

	/** Applies the resource-constrained schedule and returns the resulting CCPM buffers. */
	public Analysis apply(Project project, Collection<? extends Resource> resources) {
		return apply(project, resources, settingsOrDefault(project));
	}

	public Analysis apply(Project project, Collection<? extends Resource> resources, Settings requestedSettings) {
		// The dialog treats an empty selection as all resources when previewing;
		// keep the applied plan and its persisted baseline in that same scope.
		return coordinatedCommit(() -> {
			if (project.isReadOnly()) throw new ReadOnlyPlanException();
			List<Resource> scope = resources == null || resources.isEmpty() ? null : List.copyOf(resources);
			var settings = requestedSettings.copy();
			assertUnambiguousTaskIds(project, scope);
			if (!settings.isEnabled()) throw new IllegalStateException("Enable CCPM before applying a critical chain");
			var plan = new ResourceLevelingService().preview(project, scope, levelingOptions(settings));
			return applyPlan(project, scope, settings, plan, captureResourceConstraints(project, scope));
		}, CommittedPlanNoticeException::new);
	}

	/**
	 * Commits the schedule, the settings, the baseline, the generation and one Undo step together. An interrupt or
	 * a failure before the commit puts all of them back in every document the plan touches and announces nothing.
	 */
	private Analysis applyPlan(Project project, Collection<? extends Resource> resources, Settings requestedSettings,
			ResourceLevelingService.Plan plan, ResourceCapture capture) {
		return applyPlan(project, resources, requestedSettings, plan, capture, null);
	}

	/** A given project buffer replaces the one sized from the chain; a shortened plan brings its own. */
	private Analysis applyPlan(Project project, Collection<? extends Resource> resources, Settings requestedSettings,
			ResourceLevelingService.Plan plan, ResourceCapture capture, Long projectBufferMillis) {
		if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
		return asOneCommand(project, () -> {
			EditSupport editSupport = project.getUndoController().getEditSupport();
			State before = captureState(project);
			PlanGenerations previous = before.generations().close(project);
			Settings settings = settings(project);
			settings.setEnabled(requestedSettings.isEnabled());
			settings.setBufferFraction(requestedSettings.getBufferFraction());
			settings.setLevelingOrder(requestedSettings.getLevelingOrder());
			settings.setOnlyWithinAvailableSlack(requestedSettings.isOnlyWithinAvailableSlack());
			settings.setAllowTaskSplits(requestedSettings.isAllowTaskSplits());
			settings.setLevelAssignments(requestedSettings.isLevelAssignments());
			settings.setIncludeProposedResources(requestedSettings.isIncludeProposedResources());
			settings.setLevelManuallyScheduledTasks(requestedSettings.isLevelManuallyScheduledTasks());
			settings.setSensitivity(requestedSettings.getSensitivity());
			// The links describe the conflicts that leveling is about to remove, so read them before applying it.
			plan.apply(editSupport);
			Analysis analysis = analyze(project, plan, settings, capture);
			boolean allResources = resources == null;
			Baseline baseline = new Baseline(currentProjectFinish(project),
				projectBufferMillis == null ? analysis.projectBufferMillis() : projectBufferMillis.longValue(), settings.getBufferFraction(),
				analysis.criticalTaskIds(), taskStarts(project, analysis.feedingBufferMillis().keySet()), analysis.feedingBufferMillis(),
				allResources, allResources ? List.of() : resourceIds(resources));
			project.removeTransientDocumentState(Baseline.class);
			project.getOrCreateTransientDocumentState(Baseline.class, () -> baseline);
			Analysis result = analyze(project, plan, settings, capture);
			rememberAnalysis(project, result);
			previous.start(project, baseline, result).restore(project);
			postStateEdit(project, editSupport, before, captureState(project));
			return result;
		});
	}

	/** The document command captures the model first, so a failure at any point restores it, its Undo and revision. */
	private static <T> T asOneCommand(Project project, java.util.function.Supplier<T> operation) {
		return project.runModelCommand(markApplied -> {
			markApplied.run();
			return operation.get();
		}, ignored -> false, java.util.function.UnaryOperator.identity());
	}

	/** Clears leveling and CCPM state as one undoable operation. */
	public void clear(Project project) {
		clearWithReport(project);
	}

	public ClearResult clearWithReport(Project project) {
		if (project == null || project.isReadOnly()) return new ClearResult(false, false, null);
		return coordinatedCommit(() -> asOneCommand(project, () -> {
			EditSupport editSupport = project.getUndoController().getEditSupport();
			State before = captureState(project);
			Baseline baseline = before.baseline();
			boolean baselineEdited = baseline != null && currentProjectFinish(project) != baseline.projectFinishMillis();
			before.generations().close(project).restore(project);
			new ResourceLevelingService().clear(project, editSupport);
			forget(project);
			postStateEdit(project, editSupport, before, captureState(project));
			return new ClearResult(true, baselineEdited, baseline);
		}), CommittedPlanNoticeException::new);
	}

	private static State captureState(Project project) {
		Settings settings = project.findTransientDocumentState(Settings.class);
		AnalysisSnapshot snapshot = project.findTransientDocumentState(AnalysisSnapshot.class);
		Analysis analysis = snapshot == null ? null : snapshot.analysis;
		return new State(settings == null ? null : settings.copy(),
			project.findTransientDocumentState(Baseline.class), analysis,
			BufferHistoryState.capture(project.findTransientDocumentState(CriticalChainBufferHistory.class)),
			PlanGenerations.read(project));
	}

	private static void restoreState(Project project, State state) {
		project.removeTransientDocumentState(Settings.class);
		project.removeTransientDocumentState(Baseline.class);
		project.removeTransientDocumentState(AnalysisSnapshot.class);
		project.removeTransientDocumentState(CriticalChainBufferHistory.class);
		if (state.settings != null) project.getOrCreateTransientDocumentState(Settings.class, state.settings::copy);
		if (state.baseline != null) project.getOrCreateTransientDocumentState(Baseline.class, () -> state.baseline);
		if (state.analysis != null) project.getOrCreateTransientDocumentState(AnalysisSnapshot.class,
			() -> new AnalysisSnapshot(state.analysis, analysisFingerprint(project, project.findTransientDocumentState(Settings.class))));
		state.generations.restore(project);
		if (state.history != null) state.history.restore(project);
	}

	private static void rememberAnalysis(Project project, Analysis analysis) {
		project.removeTransientDocumentState(AnalysisSnapshot.class);
		project.getOrCreateTransientDocumentState(AnalysisSnapshot.class,
			() -> new AnalysisSnapshot(analysis, analysisFingerprint(project, project.findTransientDocumentState(Settings.class))));
	}

	/** The persisted baseline and public projections use unqualified task IDs.
	 * Refuse ambiguous input before leveling or publishing a misleading result. */
	private static void assertUnambiguousTaskIds(Project project, Collection<? extends Resource> selectedResources) {
		Objects.requireNonNull(project, "project");
		Map<Long, Task> tasks = new LinkedHashMap<>();
		for (Task task : project.getTaskList()) registerTaskId(tasks, task);
		for (Task task : ProjectHierarchyQueries.outline(project)) registerTaskId(tasks, task);
		Collection<? extends Resource> resources = selectedResources == null
			? project.getResourcePool().getResourceList() : selectedResources;
		for (Resource resource : resources) {
			for (Object value : resource.getAssignments()) {
				Task task = ((Assignment) value).getTask();
				if (task != null) registerTaskId(tasks, task);
			}
		}
	}

	private static void registerTaskId(Map<Long, Task> tasks, Task task) {
		Task previous = tasks.putIfAbsent(Long.valueOf(task.getUniqueId()), task);
		if (previous != null && previous != task)
			throw new DuplicateTaskIdentityException(task.getUniqueId());
	}

	private static List<Long> resourceIds(Collection<? extends Resource> resources) {
		List<Long> ids = new ArrayList<>(resources.size());
		for (Resource resource : resources) ids.add(Long.valueOf(resource.getUniqueId()));
		return ids;
	}

	private static Collection<? extends Resource> resourcesForBaseline(Project project) {
		Baseline baseline = findBaselineStatic(project);
		if (baseline == null || baseline.allResources()) return null;
		List<Resource> projectResources = project.getResourcePool().getResourceList();
		Map<Long, Resource> byId = LinkedHashMap.newLinkedHashMap(projectResources.size());
		for (Resource resource : projectResources) byId.put(Long.valueOf(resource.getUniqueId()), resource);
		List<Resource> selected = new ArrayList<>(baseline.resourceIds().size());
		for (Long id : baseline.resourceIds()) {
			Resource resource = byId.get(id);
			if (resource != null) selected.add(resource);
		}
		return selected;
	}

	private static Baseline findBaselineStatic(Project project) { return project == null ? null : project.findTransientDocumentState(Baseline.class); }

	private static long analysisFingerprint(Project project, Settings settings) {
		long result = 17L;
		if (settings != null) {
			result = 31L * result + (settings.isEnabled() ? 1L : 0L);
			result = 31L * result + Double.doubleToLongBits(settings.getBufferFraction());
			result = 31L * result + settings.getLevelingOrder().ordinal();
			result = 31L * result + (settings.isOnlyWithinAvailableSlack() ? 1L : 0L);
			result = 31L * result + (settings.isAllowTaskSplits() ? 1L : 0L);
			result = 31L * result + (settings.isLevelAssignments() ? 1L : 0L);
			result = 31L * result + (settings.isIncludeProposedResources() ? 1L : 0L);
			result = 31L * result + (settings.isLevelManuallyScheduledTasks() ? 1L : 0L);
		}
		for (Task task : ProjectHierarchyQueries.outline(project)) {
			result = 31L * result + task.getUniqueId();
			result = 31L * result + task.getStart();
			result = 31L * result + task.getEnd();
			result = 31L * result + task.getDuration();
			result = 31L * result + Double.doubleToLongBits(task.getPercentComplete());
			result = 31L * result + task.getLevelingDelay();
		}
		return result;
	}

	private static void postStateEdit(Project project, EditSupport editSupport, State before, State after) {
		if (editSupport == null) return;
		ScheduleEdit.postChange(editSupport, () -> "Critical Chain",
			() -> restoreState(project, before), () -> restoreState(project, after));
	}

	private Analysis analyze(Project project, ResourceLevelingService.Plan plan, Settings settings, Collection<? extends Resource> selectedResources) {
		return analyze(project, plan, settings, captureResourceConstraints(project, selectedResources));
	}

	private Analysis analyze(Project project, ResourceLevelingService.Plan plan, Settings settings, ResourceCapture capture) {
		return analyze(project, plan, settings, capture, resourceGraph(resourceLinks(capture.constraints())),
			resourceBuffers(capture.buffers(), settings.getBufferFraction()));
	}

	private Analysis analyze(Project project, ResourceLevelingService.Plan plan, Settings settings,
		ResourceCapture capture, ResourceGraph graph, Map<Long, Buffer> resourceBuffers) {
		java.util.Set<Task> criticalSet = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Task, Boolean>());
		Map<Long, Task> tasksById = LinkedHashMap.newLinkedHashMap(project.getTaskList().size());
		for (Task task : ProjectHierarchyQueries.outline(project)) {
			tasksById.put(Long.valueOf(task.getUniqueId()), task);
			if (!task.isSummary() && task.isCritical()) {
				criticalSet.add(task);
			}
		}
		// The resource-leveling plan adds precedence constraints that the normal
		// critical-path flag cannot see until it is applied. Include its delayed
		// tasks in the preview chain without mutating the schedule.
		for (ResourceLevelingService.Change change : plan.changes()) {
			if (!change.task().isSummary()) criticalSet.add(change.task());
		}
		for (Integer taskIndex : graph.taskIndices()) criticalSet.add(capture.tasks().get(taskIndex.intValue()));
		Map<Long, List<Long>> resourcePredecessors = graph.predecessors();
		List<ChainEdge> graphEdges = chainEdges(criticalSet, criticalSet, resourcePredecessors);
		List<Task> criticalTasks = new ArrayList<>(criticalSet);
		criticalTasks.sort(java.util.Comparator.comparingLong(Task::getStart).thenComparingLong(Task::getUniqueId));
		List<Long> ids = new ArrayList<>(criticalTasks.size());
		long chainDuration = 0L;
		for (Task task : criticalTasks) {
			ids.add(Long.valueOf(task.getUniqueId()));
			chainDuration += Math.max(0L, Duration.millis(task.getDuration()));
		}
		Map<Long, Long> feeding = LinkedHashMap.newLinkedHashMap(criticalTasks.size());
		for (Task critical : criticalTasks) {
			long feederDuration = feederDuration(critical, criticalSet);
			if (feederDuration > 0L) {
				feeding.put(Long.valueOf(critical.getUniqueId()), scaled(feederDuration, settings.getBufferFraction()));
			}
		}
		long recommendedProjectBuffer = scaled(chainDuration, settings.getBufferFraction());
		Baseline baseline = findBaseline(project);
		// A newly applied leveling plan is empty on the next preview, so this search
		// no longer finds the chain links that leveling resolved. Re-planning wants
		// that; the read surfaces of an applied plan take the fixed chain instead
		// (appliedView). The baseline buffers remain valid as long as the buffer
		// policy did not change.
		boolean baselineMatches = baseline != null && Double.compare(baseline.bufferFraction(), settings.getBufferFraction()) == 0;
		boolean projectBaselineMatches = baselineMatches && canMeasureProjectBuffer(project, baseline);
		Buffer projectBuffer = buffer(projectBaselineMatches ? baseline.projectBufferMillis() : recommendedProjectBuffer,
			projectBaselineMatches ? workingDelay(project, baseline.projectFinishMillis(), currentProjectFinish(project)) : 0L);
		Map<Long, Buffer> feedingBuffers = LinkedHashMap.newLinkedHashMap(feeding.size());
		for (Map.Entry<Long, Long> entry : feeding.entrySet()) {
			long planned = baselineMatches ? baseline.feedingBufferMillis().getOrDefault(entry.getKey(), entry.getValue()) : entry.getValue();
			Task target = tasksById.get(entry.getKey());
			Long referenceStart = baselineMatches ? baseline.feedingTaskStartMillis().get(entry.getKey()) : null;
			feedingBuffers.put(entry.getKey(), feedingBuffer(project, planned, referenceStart, target));
		}
		return new Analysis(plan, ids, recommendedProjectBuffer, feeding, projectBuffer, feedingBuffers, resourcePredecessors, graphEdges, resourceBuffers);
	}

	/**
	 * The current analysis as the read surfaces show it while a plan is applied (#4315). Applying levels the
	 * conflicts away, so searching again would shorten the chain: take the fixed chain and feeding buffers from
	 * the baseline, and the resource constraints from the active generation. A plan of an earlier version has no
	 * generation and so no recorded constraints; it keeps the searched chain. Tasks deleted since are left out.
	 * Project and resource buffers stay as measured now.
	 */
	private Analysis appliedView(Project project, Analysis current) {
		Baseline baseline = findBaseline(project);
		PlanGenerations.Plan generation = PlanGenerations.read(project).active();
		if (baseline == null || generation == null) return current;
		Map<Long, Task> tasksById = LinkedHashMap.newLinkedHashMap(project.getTaskList().size());
		for (Task task : ProjectHierarchyQueries.outline(project)) tasksById.put(Long.valueOf(task.getUniqueId()), task);
		Map<Long, Task> chain = LinkedHashMap.newLinkedHashMap(baseline.criticalTaskIds().size());
		for (Long id : baseline.criticalTaskIds()) {
			Task task = tasksById.get(id);
			if (task != null) chain.put(id, task);
		}
		Map<Long, List<Long>> resourcePredecessors = new LinkedHashMap<>();
		for (Long id : chain.keySet()) {
			PlanGenerations.Activity activity = generation.activities().get(id);
			List<Long> recorded = activity == null ? List.of() : activity.resourcePredecessors();
			List<Long> existing = recorded.stream().filter(chain::containsKey).toList();
			if (!existing.isEmpty()) resourcePredecessors.put(id, existing);
		}
		Set<Task> chainSet = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Task, Boolean>());
		chainSet.addAll(chain.values());
		// The buffer fraction may have changed since applying; size these as the project buffer is then.
		boolean baselineMatches = Double.compare(baseline.bufferFraction(), findSettings(project).getBufferFraction()) == 0;
		Map<Long, Long> feeding = new LinkedHashMap<>();
		Map<Long, Buffer> feedingBuffers = new LinkedHashMap<>();
		for (Task task : tasksById.values()) {
			Long id = Long.valueOf(task.getUniqueId());
			if (task.isSummary() || !baseline.feedingBufferMillis().containsKey(id)) continue;
			long recommended = scaled(feederDuration(task, chainSet), findSettings(project).getBufferFraction());
			Buffer fixed = baselineMatches ? fixedFeedingBuffer(project, baseline, task)
				: recommended > 0L ? buffer(recommended, 0L, BufferKind.FEEDING) : null;
			if (fixed == null) continue;
			feeding.put(id, recommended > 0L ? recommended : fixed.plannedMillis());
			feedingBuffers.put(id, fixed);
		}
		return new Analysis(current.levelingPlan(), List.copyOf(chain.keySet()), current.projectBufferMillis(), feeding,
			current.projectBuffer(), feedingBuffers, resourcePredecessors,
			chainEdges(chain.values(), chainSet, resourcePredecessors), current.resourceBuffers());
	}

	/** Dependency links between chain tasks, and the resource constraints that lead to each of them. */
	private static List<ChainEdge> chainEdges(Collection<Task> chain, Set<Task> chainSet,
			Map<Long, List<Long>> resourcePredecessors) {
		List<ChainEdge> edges = new ArrayList<>(Math.max(4, chain.size() * 2));
		for (Task successor : chain) {
			for (Object value : successor.getPredecessorList()) {
				Task predecessor = (Task) ((Dependency) value).getPredecessor();
				if (chainSet.contains(predecessor)) edges.add(new ChainEdge(predecessor.getUniqueId(), successor.getUniqueId(), ChainEdge.Kind.DEPENDENCY));
			}
			for (Long predecessorId : resourcePredecessors.getOrDefault(Long.valueOf(successor.getUniqueId()), List.of()))
				edges.add(new ChainEdge(predecessorId.longValue(), successor.getUniqueId(), ChainEdge.Kind.RESOURCE_CONSTRAINT));
		}
		return edges;
	}

	/** Total duration of the direct predecessors that merge into the chain at this task. */
	private static long feederDuration(Task task, Set<Task> chainSet) {
		long duration = 0L;
		for (Object value : task.getPredecessorList()) {
			Task predecessor = (Task) ((Dependency) value).getPredecessor();
			if (!chainSet.contains(predecessor)) duration += Math.max(0L, Duration.millis(predecessor.getDuration()));
		}
		return duration;
	}

	/** The fixed feeding buffer ahead of this task at its current start, or null when it shows none. */
	private static Buffer fixedFeedingBuffer(Project project, Baseline baseline, Task task) {
		Long planned = baseline.feedingBufferMillis().get(Long.valueOf(task.getUniqueId()));
		if (planned == null || planned.longValue() <= 0L || task.getStart() <= 0L) return null;
		return feedingBuffer(project, planned.longValue(),
			baseline.feedingTaskStartMillis().get(Long.valueOf(task.getUniqueId())), task);
	}

	private static Buffer feedingBuffer(Project project, long planned, Long referenceStart, Task target) {
		return buffer(planned, target == null || referenceStart == null ? 0L
			: workingDelay(project, referenceStart.longValue(), target.getStart()), BufferKind.FEEDING);
	}

	private static boolean canMeasureProjectBuffer(Project project, Baseline baseline) {
		// Older files may contain a zero (unscheduled) finish. A status read
		// cannot measure that finish, but a preview or explicit Apply can build
		// a fresh proposal without discarding the stored baseline or history.
		return baseline != null && baseline.projectFinishMillis() > 0L && project.getEffectiveWorkCalendar() != null;
	}

	// Both the project finish and feeding merge protect working-time budgets.
	// Measure slippage on the project clock, not the host clock or a single task's calendar.
	private static long workingDelay(Project project, long baseline, long current) {
		if (baseline <= 0L || current <= baseline || project.getEffectiveWorkCalendar() == null) return 0L;
		return Math.max(0L, project.getEffectiveWorkCalendar().compare(current, baseline, false));
	}

	private static long currentProjectFinish(Project project) {
		// Task-sheet edits update leaf intervals immediately, while Project.end is
		// the scheduling boundary and can remain stale until a full recalculation.
		long finish = Long.MIN_VALUE;
		for (Task task : project.getTaskList()) {
			if (!task.isSummary()) finish = Math.max(finish, task.getEnd());
		}
		return finish == Long.MIN_VALUE ? project.getEnd() : finish;
	}

	/** Working time of one assignment, so nights, weekends and another assignment's progress never count (#3351). */
	private static Map<Long, Buffer> resourceBuffers(List<ResourceBufferInput> resources, double fraction) {
		Map<Long, Buffer> result = LinkedHashMap.newLinkedHashMap(resources.size());
		BufferMath.resourceBuffers(resources, fraction).forEach((id, value) ->
			result.put(id, toBuffer(value, BufferKind.RESOURCE)));
		return result;
	}

	/* These values contain no live model references. taskIndex is an identity token,
	 * since task IDs need not be unique across linked projects. */
	static record ResourceInterval(int taskIndex, long taskId, long start, long end, List<Busy> work) {
		ResourceInterval { work = List.copyOf(work); }
		/** An assignment that works without a break from start to end. */
		ResourceInterval(int taskIndex, long taskId, long start, long end) {
			this(taskIndex, taskId, start, end, end > start ? List.of(new Busy(start, end)) : List.of());
		}
		boolean overlaps(ResourceInterval other) {
			for (int i = 0, j = 0; i < work.size() && j < other.work.size();) {
				Busy mine = work.get(i);
				Busy theirs = other.work.get(j);
				if (mine.start() < theirs.end() && theirs.start() < mine.end()) return true;
				if (mine.end() <= theirs.end()) i++;
				else j++;
			}
			return false;
		}
	}
	/** A period in which an assignment has work, in time order. */
	static record Busy(long start, long end) { }
	static record ResourceLink(int predecessorIndex, int successorIndex, long predecessorId, long successorId) { }
	/** apart lists pairs whose dates overlap although their calendars never work at the same time. */
	static record ResourceConstraints(List<List<ResourceInterval>> resources, Set<List<ResourceInterval>> apart) {
		ResourceConstraints {
			resources = resources.stream().map(List::copyOf).toList();
			apart = Set.copyOf(apart);
		}
		ResourceConstraints(List<List<ResourceInterval>> resources) {
			this(resources, Set.of());
		}
	}

	private record ResourceCapture(ResourceConstraints constraints, List<Task> tasks, List<ResourceBufferInput> buffers) {
		boolean sameInputs(ResourceCapture other) {
			if (!constraints.equals(other.constraints) || !buffers.equals(other.buffers) || tasks.size() != other.tasks.size()) return false;
			for (int i = 0; i < tasks.size(); i++) if (tasks.get(i) != other.tasks.get(i)) return false;
			return true;
		}
	}

	private static ResourceCapture captureResourceConstraints(Project project, Collection<? extends Resource> selectedResources) {
		Collection<? extends Resource> resources = selectedResources == null ? project.getResourcePool().getResourceList() : selectedResources;
		Map<Task, Integer> taskIndices = new java.util.IdentityHashMap<>();
		Map<Assignment, ResourceInterval> assignmentIntervals = new java.util.IdentityHashMap<>();
		List<Task> tasks = new ArrayList<>();
		List<List<ResourceInterval>> groups = new ArrayList<>(resources.size());
		List<ResourceBufferInput> buffers = new ArrayList<>(resources.size());
		Set<List<ResourceInterval>> apart = new java.util.HashSet<>();
		for (Resource resource : resources) {
			// Material and cost resources are not occupied in time; leveling leaves them out too (#3351, #3352).
			if (!resource.isLabor()) continue;
			List<ResourceInterval> intervals = new ArrayList<>(resource.getAssignments().size());
			List<BufferAssignment> bufferAssignments = new ArrayList<>(resource.getAssignments().size());
			Map<ResourceInterval, WorkCalendar> calendars = new java.util.IdentityHashMap<>();
			for (Object value : resource.getAssignments()) {
				Assignment assignment = (Assignment) value;
				Task task = assignment.getTask();
				if (task == null || task.isSummary() || assignment.isDefault()) continue;
				Integer index = taskIndices.get(task);
				if (index == null) {
					index = Integer.valueOf(tasks.size());
					taskIndices.put(task, index);
					tasks.add(task);
				}
				long duration = Math.max(0L, assignment.getEnd() - assignment.getStart());
				bufferAssignments.add(new BufferAssignment(Math.max(0L, Duration.millis(assignment.getWork(null))),
					Math.max(0L, Duration.millis(assignment.getActualWork(null)))));
				ResourceInterval interval = assignmentIntervals.get(assignment);
				if (interval == null) {
					interval = new ResourceInterval(index.intValue(), task.getUniqueId(), assignment.getStart(),
						assignment.getEnd(), busyPeriods(assignment));
					assignmentIntervals.put(assignment, interval);
				}
				intervals.add(interval);
				// Without a distribution there is no knowing which hours of the span were worked.
				if (!hasUnknownDistribution(assignment))
					calendars.put(interval, assignment.getEffectiveWorkCalendar());
			}
			groups.add(intervals);
			addPairsWithoutCommonWorkingTime(intervals, calendars, apart);
			buffers.add(new ResourceBufferInput(resource.getUniqueId(), bufferAssignments));
		}
		return new ResourceCapture(new ResourceConstraints(groups, apart), List.copyOf(tasks), List.copyOf(buffers));
	}

	/** Old files and imports may record only totals and dates; the whole span is then all there is. */
	private static boolean hasUnknownDistribution(Assignment assignment) {
		return assignment.hasHistoricalFlatWork() || assignment.getImportedAggregateWork() != null;
	}

	/** When the assignment really works: after its delay, without split gaps (#3352). */
	private static List<Busy> busyPeriods(Assignment assignment) {
		if (hasUnknownDistribution(assignment))
			return assignment.getEnd() > assignment.getStart()
				? List.of(new Busy(assignment.getStart(), assignment.getEnd())) : List.of();
		List<Busy> periods = new ArrayList<>();
		ContourBucketIntervalGenerator generator = assignment.contourGeneratorInstance(HasTimeDistributedData.WORK);
		while (generator.hasNext() && generator.test(null)) {
			AbstractContourBucket bucket = (AbstractContourBucket) generator.current();
			if (bucket != null && bucket.getEffectiveUnits(assignment.getUnits()) > 0D
				&& generator.currentStart() < generator.currentEnd())
				periods.add(new Busy(generator.currentStart(), generator.currentEnd()));
		}
		return periods;
	}

	/* Periods of one calendar begin and end in working time, so only differing calendars need this check. */
	private static void addPairsWithoutCommonWorkingTime(List<ResourceInterval> intervals,
		Map<ResourceInterval, WorkCalendar> calendars, Set<List<ResourceInterval>> apart) {
		if (calendars.values().stream().distinct().count() < 2) return;
		for (ResourceInterval first : intervals) {
			for (ResourceInterval second : intervals) {
				WorkCalendar firstCalendar = calendars.get(first);
				WorkCalendar secondCalendar = calendars.get(second);
				if (firstCalendar != null && secondCalendar != null && firstCalendar != secondCalendar && first.overlaps(second)
					&& !shareWorkingTime(first, firstCalendar, second, secondCalendar))
					apart.add(List.of(first, second));
			}
		}
	}

	private static boolean shareWorkingTime(ResourceInterval first, WorkCalendar firstCalendar,
		ResourceInterval second, WorkCalendar secondCalendar) {
		for (Busy mine : first.work()) {
			for (Busy theirs : second.work()) {
				long end = Math.min(mine.end(), theirs.end());
				long time = Math.max(mine.start(), theirs.start());
				while (time < end) {
					long here = firstCalendar.adjustInsideCalendar(time, false);
					long there = secondCalendar.adjustInsideCalendar(here, false);
					if (there == here) {
						if (here < end) return true;
						break;
					}
					time = there;
				}
			}
		}
		return false;
	}

	private record ResourceGraph(Map<Long, List<Long>> predecessors, List<Integer> taskIndices) { }

	/** Build graph data from detached links without touching model objects. */
	private static ResourceGraph resourceGraph(List<ResourceLink> links) {
		Map<Long, List<Long>> result = new LinkedHashMap<>();
		Set<Integer> taskIndices = new LinkedHashSet<>();
		for (ResourceLink link : links) {
			if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
			result.computeIfAbsent(Long.valueOf(link.successorId()), ignored -> new ArrayList<>(1))
				.add(Long.valueOf(link.predecessorId()));
			taskIndices.add(Integer.valueOf(link.predecessorIndex()));
			taskIndices.add(Integer.valueOf(link.successorIndex()));
		}
		for (Map.Entry<Long, List<Long>> entry : result.entrySet()) entry.setValue(List.copyOf(entry.getValue()));
		return new ResourceGraph(java.util.Collections.unmodifiableMap(result), List.copyOf(taskIndices));
	}

	/** Pure sweep over an immutable resource interval snapshot. */
	static List<ResourceLink> resourceLinks(ResourceConstraints snapshot) {
		List<ResourceLink> result = new ArrayList<>();
		for (List<ResourceInterval> resource : snapshot.resources()) {
			if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
			List<ResourceInterval> assignments = new ArrayList<>(resource);
			assignments.sort(java.util.Comparator.comparingLong(ResourceInterval::start).thenComparingLong(ResourceInterval::taskId));
			// Positions in start order, so the latest started assignment is looked at first.
			java.util.TreeSet<Integer> active = new java.util.TreeSet<>();
			PriorityQueue<Integer> byEnd = new PriorityQueue<>(java.util.Comparator.comparingLong(i -> assignments.get(i).end()));
			for (int position = 0; position < assignments.size(); position++) {
				if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
				ResourceInterval current = assignments.get(position);
				if (current.end() <= current.start()) continue;
				while (!byEnd.isEmpty() && assignments.get(byEnd.peek()).end() <= current.start()) active.remove(byEnd.poll());
				for (Integer earlier : active.descendingSet()) {
					ResourceInterval previous = assignments.get(earlier);
					if (!previous.overlaps(current) || snapshot.apart().contains(List.of(previous, current))) continue;
					if (previous.taskIndex() != current.taskIndex())
						result.add(new ResourceLink(previous.taskIndex(), current.taskIndex(), previous.taskId(), current.taskId()));
					break;
				}
				active.add(position);
				byEnd.add(position);
			}
		}
		return List.copyOf(result);
	}

	private static Buffer buffer(long planned, long consumed) { return buffer(planned, consumed, BufferKind.PROJECT); }

	private static Buffer buffer(long planned, long consumed, BufferKind kind) {
		return toBuffer(BufferMath.buffer(planned, consumed), kind);
	}

	private static Buffer toBuffer(BufferMath.Measurement value, BufferKind kind) {
		return new Buffer(value.planned(), value.consumed(), value.remaining(), value.ratio(),
			BufferStatus.valueOf(value.status().name()), kind);
	}

	private static Map<Long, Long> taskStarts(Project project, Collection<Long> ids) {
		Map<Long, Long> result = LinkedHashMap.newLinkedHashMap(ids.size());
		Map<Long, Task> tasksById = LinkedHashMap.newLinkedHashMap(project.getTaskList().size());
		for (Task task : ProjectHierarchyQueries.outline(project)) {
			tasksById.put(Long.valueOf(task.getUniqueId()), task);
		}
		for (Long id : ids) { Task task = tasksById.get(id); if (task != null) result.put(id, Long.valueOf(task.getStart())); }
		return result;
	}
}
