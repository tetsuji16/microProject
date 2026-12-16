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
package com.microproject.collaboration;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.AccessDeniedException;
import java.util.zip.ZipException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.association.Association;
import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldParseException;
import com.microproject.model.dependency.Dependency;
import com.microproject.node.Node;
import com.microproject.node.OutlineCollection;
import com.microproject.port.SessionImporter;
import com.microproject.node.model.NodeModel;
import com.microproject.model.task.NormalTask;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.model.task.TaskDurationBatchService;
import com.microproject.model.task.Task;
import com.microproject.session.FileHelper;
import com.microproject.session.LocalSession;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.Environment;

public class ProjectMergeService {
	private static final Logger logger = Logger.getLogger(ProjectMergeService.class.getName());
	private static final int MAX_REFRESH_WITNESS_TASKS = 50_000;
	private static final int MAX_REFRESH_WITNESS_EDGES = 100_000;
	private static final long MAX_REFRESH_WITNESS_CHILD_VISITS = 250_000L;
	private static final int MAX_REFRESH_WITNESS_PREDECESSORS = 10_000;

	public enum LoadStatus {
		SUCCESS,
		NOT_FOUND,
		ACCESS_DENIED,
		TRANSIENT_FAILURE,
		INVALID_FILE
	}

	public static class ExternalProjectLoadResult {
		private final LoadStatus status;
		private final Project project;
		private final Exception cause;

		private ExternalProjectLoadResult(LoadStatus status, Project project, Exception cause) {
			this.status = status;
			this.project = project;
			this.cause = cause;
		}

		public LoadStatus getStatus() { return status; }
		public Project getProject() { return project; }
		public Exception getCause() { return cause; }
		public boolean isSuccess() { return status == LoadStatus.SUCCESS && project != null; }
	}

	/** A summary's live rollup is not an independent remote edit or conflict. */
	private static Double independentPercentComplete(Task task) {
		if (task instanceof NormalTask normal && normal.isPercentCompleteDerivedFromChildren())
			return null;
		return Double.valueOf(task.getPercentComplete());
	}

	public static class TaskState {
		private final long taskId;
		private final long id;
		private final String name;
		private final long start;
		private final long finish;
		private final long duration;
		private final long parentId;
		private final int outlineLevel;
		private final String predecessors;
		private final String resourceAssignments;
		private final Double percentComplete;
		private final String notes;

		private TaskState(long taskId, long id, String name, long start, long finish, long duration, long parentId, int outlineLevel,
				String predecessors, String resourceAssignments, Double percentComplete, String notes) {
			this.taskId = taskId;
			this.id = id;
			this.name = name;
			this.start = start;
			this.finish = finish;
			this.duration = duration;
			this.parentId = parentId;
			this.outlineLevel = outlineLevel;
			this.predecessors = predecessors;
			this.resourceAssignments = resourceAssignments;
			this.percentComplete = percentComplete;
			this.notes = notes;
		}

		public static TaskState capture(Task task) {
			if (task == null) {
				return null;
			}
			String assignments = "";
			if (task instanceof NormalTask) {
				assignments = ((NormalTask) task).getResourceNames();
			}
			return new TaskState(task.getUniqueId(), task.getId(), task.getName(), task.getStart(), task.getEnd(), task.getDuration(),
				task.getParentId(OutlineCollection.DEFAULT_OUTLINE), task.getOutlineLevel(), task.getUniqueIdPredecessors(),
				assignments, independentPercentComplete(task), task.getNotes());
		}

		public boolean matches(TaskState other) {
			if (other == null) {
				return false;
			}
			return id == other.id
				&& start == other.start
				&& finish == other.finish
				&& duration == other.duration
				&& parentId == other.parentId
				&& outlineLevel == other.outlineLevel
				&& Objects.equals(percentComplete, other.percentComplete)
				&& Objects.equals(name, other.name)
				&& Objects.equals(predecessors, other.predecessors)
				&& Objects.equals(resourceAssignments, other.resourceAssignments)
				&& Objects.equals(notes, other.notes);
		}
	}

	public static class ConflictResult {
		private final Set<Long> deletedTaskIds = new LinkedHashSet<Long>();
		private final Set<Long> changedTaskIds = new LinkedHashSet<Long>();
		private LoadStatus loadStatus = LoadStatus.SUCCESS;
		private Exception loadFailure;

		public boolean hasConflicts() {
			return !deletedTaskIds.isEmpty() || !changedTaskIds.isEmpty();
		}

		public Set<Long> getDeletedTaskIds() {
			return deletedTaskIds;
		}

		public Set<Long> getChangedTaskIds() {
			return changedTaskIds;
		}

		public LoadStatus getLoadStatus() { return loadStatus; }
		public Exception getLoadFailure() { return loadFailure; }
		public boolean hasLoadFailure() { return loadStatus != LoadStatus.SUCCESS; }
	}

	public static class ApplyResult {
		private int updatedTaskCount;
		private final Set<Long> skippedLockedTaskIds = new LinkedHashSet<Long>();
		private LoadStatus loadStatus = LoadStatus.SUCCESS;
		private Exception loadFailure;

		public int getUpdatedTaskCount() {
			return updatedTaskCount;
		}

		public Set<Long> getSkippedLockedTaskIds() {
			return skippedLockedTaskIds;
		}

		public boolean hasChanges() {
			return updatedTaskCount > 0 || !skippedLockedTaskIds.isEmpty();
		}

		public LoadStatus getLoadStatus() { return loadStatus; }
		public Exception getLoadFailure() { return loadFailure; }
		public boolean hasLoadFailure() { return loadStatus != LoadStatus.SUCCESS; }
	}

	/** Result of checking for deleted locked tasks without turning a load failure into an empty set. */
	public static class DeletedTasksResult {
		private final Set<Long> deletedTaskIds = new LinkedHashSet<Long>();
		private LoadStatus loadStatus = LoadStatus.SUCCESS;
		private Exception loadFailure;

		public Set<Long> getDeletedTaskIds() { return deletedTaskIds; }
		public LoadStatus getLoadStatus() { return loadStatus; }
		public Exception getLoadFailure() { return loadFailure; }
		public boolean hasLoadFailure() { return loadStatus != LoadStatus.SUCCESS; }
	}

	/** Creates a load failure result for callers that need to preserve a recoverable UI state. */
	public static ApplyResult failedLoad(LoadStatus status, Exception cause) {
		ApplyResult result = new ApplyResult();
		result.loadStatus = status == null ? LoadStatus.INVALID_FILE : status;
		result.loadFailure = cause;
		return result;
	}

	/**
	 * Loads an external project while preserving the historical Project-returning
	 * API used by exchange and collaboration callers.  Detailed failure
	 * information is available from {@link #loadExternalProjectResult(String)}.
	 */
	public Project loadExternalProject(String fileName) {
		ExternalProjectLoadResult result = loadExternalProjectResult(fileName);
		return result.isSuccess() ? result.getProject() : null;
	}

	/** Loads an external project and reports a stable status for UI/recovery code. */
	public ExternalProjectLoadResult loadExternalProjectResult(String fileName) {
		return loadExternalProjectResult(fileName, null);
	}

	private ExternalProjectLoadResult loadExternalProjectResult(String fileName,
			OpenProjectFileIdentity boundMpoSource) {
		if (fileName == null) {
			return new ExternalProjectLoadResult(LoadStatus.NOT_FOUND, null, null);
		}
		try {
			File file = boundMpoSource == null ? new File(fileName) : boundMpoSource.path().toFile();
			if (!file.isFile()) {
				return new ExternalProjectLoadResult(LoadStatus.NOT_FOUND, null, null);
			}
			Project project;
			if (fileName.toLowerCase(Locale.ROOT).endsWith(".pod")) {
				project = loadPodProject(fileName);
			} else if (FileHelper.isMpoFile(fileName)) {
				project = loadMpoProject(fileName, boundMpoSource);
			} else {
				try (InputStream in = new FileInputStream(fileName)) {
					project = loadMicrosoftProject(fileName, in);
				}
			}
			if (project == null) {
				IllegalStateException cause = new IllegalStateException("Importer returned no project");
				logger.log(Level.WARNING, "Invalid external project " + fileName, cause);
				return new ExternalProjectLoadResult(LoadStatus.INVALID_FILE, null, cause);
			}
			return new ExternalProjectLoadResult(LoadStatus.SUCCESS, project, null);
		} catch (java.io.IOException e) {
			LoadStatus status = loadFailureStatus(e);
			logger.log(Level.WARNING, "Unable to load external project " + fileName + " (" + status + ")", e);
			return new ExternalProjectLoadResult(status, null, e);
		} catch (SecurityException e) {
			logger.log(Level.WARNING, "Unable to access external project " + fileName, e);
			return new ExternalProjectLoadResult(LoadStatus.ACCESS_DENIED, null, e);
		} catch (Exception e) {
			logger.log(Level.WARNING, "Invalid external project " + fileName, e);
			return new ExternalProjectLoadResult(LoadStatus.INVALID_FILE, null, e);
		}
	}

	/** Maps filesystem access failures separately from malformed project content. */
	static LoadStatus loadFailureStatus(Exception failure) {
		if (failure instanceof SecurityException || failure instanceof AccessDeniedException)
			return LoadStatus.ACCESS_DENIED;
		if (failure instanceof NoSuchFileException || failure instanceof FileNotFoundException)
			return LoadStatus.NOT_FOUND;
		if (failure instanceof ZipException)
			return LoadStatus.INVALID_FILE;
		String message = failure.getMessage();
		if (message != null) {
			String normalized = message.toLowerCase(Locale.ROOT);
			if (normalized.contains("must contain meta-inf/manifest.xml")
					|| normalized.contains("must contain content.xml")
					|| normalized.contains("not a zip archive")
					|| normalized.contains("no session importer provider")
					|| normalized.contains("mpof"))
				return LoadStatus.INVALID_FILE;
		}
		return failure instanceof java.io.IOException ? LoadStatus.TRANSIENT_FAILURE : LoadStatus.INVALID_FILE;
	}

	private Project loadMpoProject(String fileName, OpenProjectFileIdentity boundMpoSource) throws Exception {
		SessionImporter importer = requireImporter(LocalSession.MPO_PROJECT_IMPORTER);
		importer.setFileName(fileName);
		if (boundMpoSource != null)
			importer.setVerifiedFileReadPath(boundMpoSource.path());
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.importFile();
		return importer.getProject();
	}

	private Project loadPodProject(String fileName) throws Exception {
		// The local importer owns native POD and XML recovery precedence. As
		// with the typed port, return its result without registering a UI model.
		SessionImporter importer = requireImporter(LocalSession.LOCAL_PROJECT_IMPORTER);
		importer.setFileName(fileName);
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.importFile();
		return importer.getProject();
	}

	private Project loadMicrosoftProject(String fileName, InputStream in) throws Exception {
		SessionImporter importer = requireImporter(LocalSession.MICROSOFT_PROJECT_IMPORTER);
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePoolFactory.getInstance().createResourcePool("", undoController);
		resourcePool.setLocal(true);
		Project project = Project.createProject(resourcePool, undoController);
		importer.setFileName(fileName);
		importer.setProject(project);
		importer.setProjectFactory(ProjectFactory.getInstance());
		return importer.loadProject(in);
	}

	private static SessionImporter requireImporter(String formatKey) throws IOException {
		SessionImporter importer = LocalSession.getImporter(formatKey);
		if (importer == null)
			throw new IOException("No session importer provider is available for format: " + formatKey);
		return importer;
	}

	public Map<Long, TaskState> captureTaskStates(Iterable<Task> tasks) {
		Map<Long, TaskState> states = new LinkedHashMap<Long, TaskState>();
		if (tasks == null) {
			return states;
		}
		for (Task task : tasks) {
			TaskState state = TaskState.capture(task);
			if (state != null) {
				states.put(Long.valueOf(task.getUniqueId()), state);
			}
		}
		return states;
	}

	public Set<Long> findDeletedTasks(String fileName, Set<Long> lockedTaskIds) {
		return findDeletedTasksResult(fileName, lockedTaskIds).getDeletedTaskIds();
	}

	public DeletedTasksResult findDeletedTasksResult(String fileName, Set<Long> lockedTaskIds) {
		DeletedTasksResult result = new DeletedTasksResult();
		if (lockedTaskIds == null || lockedTaskIds.isEmpty()) {
			return result;
		}
		ExternalProjectLoadResult load = loadExternalProjectResult(fileName);
		result.loadStatus = load.getStatus();
		result.loadFailure = load.getCause();
		if (!load.isSuccess()) {
			return result;
		}
		Project external = load.getProject();
		for (Long taskId : lockedTaskIds) {
			Task task = external.findByUniqueId(taskId.longValue());
			if (task == null) {
				result.deletedTaskIds.add(taskId);
			}
		}
		return result;
	}

	public ConflictResult findTaskConflicts(String fileName, Map<Long, TaskState> baselineStates) {
		ConflictResult result = new ConflictResult();
		if (baselineStates == null || baselineStates.isEmpty()) {
			return result;
		}
		ExternalProjectLoadResult load = loadExternalProjectResult(fileName);
		result.loadStatus = load.getStatus();
		result.loadFailure = load.getCause();
		if (!load.isSuccess()) {
			return result;
		}
		Project external = load.getProject();
		for (Map.Entry<Long, TaskState> entry : baselineStates.entrySet()) {
			Long taskId = entry.getKey();
			TaskState baseline = entry.getValue();
			Task externalTask = findMatchingTask(external, taskId.longValue(), baseline);
			if (externalTask == null) {
				result.getDeletedTaskIds().add(taskId);
				continue;
			}
			TaskState externalState = TaskState.capture(externalTask);
			if (!baseline.matches(externalState)) {
				result.getChangedTaskIds().add(taskId);
			}
		}
		return result;
	}

	private Task findMatchingTask(Project external, long uniqueId, TaskState baseline) {
		if (external == null) {
			return null;
		}
		Task task = external.findByUniqueId(uniqueId);
		if (task != null) {
			return task;
		}
		return findTaskByIdFallback(external, baseline);
	}

	public ApplyResult applyExternalTaskUpdates(Project target, String fileName, Set<Long> lockedTaskIds) {
		return applyExternalTaskUpdates(target, fileName, lockedTaskIds, null, () -> true, () -> true);
	}

	/** Refreshes an open MPO from its own file, not the current target of its display alias. */
	public ApplyResult refreshOpenedMpo(Project target, String selectedName, Set<Long> lockedTaskIds,
			OpenProjectFileIdentity source, BooleanSupplier sidecarStillNamesSource, BooleanSupplier mayApply) {
		Objects.requireNonNull(source, "source");
		if (!FileHelper.isMpoFile(selectedName) || !verifiedRefreshSource(source, sidecarStillNamesSource, mayApply))
			return deferredOpenedMpoRefresh();
		return applyExternalTaskUpdates(target, selectedName, lockedTaskIds, source, sidecarStillNamesSource, mayApply);
	}

	/** May touch the filesystem; never call within the target's mutation coordinator. */
	private static boolean verifiedRefreshSource(OpenProjectFileIdentity source,
			BooleanSupplier sidecarStillNamesSource, BooleanSupplier mayApply) {
		return mayApply.getAsBoolean() && sidecarStillNamesSource.getAsBoolean()
			&& source.equals(OpenProjectFileIdentity.capture(source.path().toString()));
	}

	private static ApplyResult deferredOpenedMpoRefresh() {
		return failedLoad(LoadStatus.TRANSIENT_FAILURE, new IOException("The opened MPO data source is unavailable or no longer current"));
	}

	private ApplyResult applyExternalTaskUpdates(Project target, String fileName, Set<Long> lockedTaskIds,
			OpenProjectFileIdentity boundMpoSource, BooleanSupplier sidecarStillNamesSource, BooleanSupplier mayApply) {
		ApplyResult result = new ApplyResult();
		if (target == null || fileName == null) {
			return result;
		}
		ExternalProjectLoadResult load = boundMpoSource == null ? loadExternalProjectResult(fileName)
			: loadExternalProjectResult(fileName, boundMpoSource);
		result.loadStatus = load.getStatus();
		result.loadFailure = load.getCause();
		if (!load.isSuccess()) {
			return result;
		}
		Project external = load.getProject();
		try {
			if (boundMpoSource != null && !verifiedRefreshSource(boundMpoSource, sidecarStillNamesSource, mayApply))
				return deferredOpenedMpoRefresh();
			return applyLoadedExternalTaskUpdates(target, external, lockedTaskIds, boundMpoSource, mayApply, result);
		} finally {
			// Only the detached collaboration import belongs to this method. Its MPO
			// extraction must be retired even when publication was deferred or threw.
			if (boundMpoSource != null && external != target) {
				var artifacts = LocalSession.getPortRegistry().artifactLifecycle(LocalSession.MPO_PROJECT_IMPORTER);
				if (artifacts != null) {
					try {
						artifacts.close(external);
					} catch (RuntimeException cleanupFailure) {
						logger.log(Level.WARNING, "Could not retire detached MPO refresh artifacts", cleanupFailure);
					}
				}
			}
		}
	}

	private ApplyResult applyLoadedExternalTaskUpdates(Project target, Project external, Set<Long> lockedTaskIds,
			OpenProjectFileIdentity boundMpoSource, BooleanSupplier mayApply, ApplyResult result) {
		boolean wasDirty = target.needsSaving();
		boolean wasImporting = Environment.isImporting();
		List<Node> changedNodes = new ArrayList<Node>(external.getTaskList().size());
		try {
			Environment.setImporting(true);
			List<ExternalTaskUpdate> updates = stageExternalTaskUpdates(target, external, lockedTaskIds,
				sameOpenedMpo(target, external, boundMpoSource), result);
			if (!updates.isEmpty()) {
				ProjectTaskSnapshot projectSnapshot = ProjectTaskSnapshot.capture(target);
				// ProjectTaskSnapshot owns scheduling snapshots and dirty flags; it intentionally omits task identity metadata.
				Map<Task, Integer> calculationStateSnapshots = new java.util.IdentityHashMap<>();
				for (Task task : target.getTaskList())
					calculationStateSnapshots.put(task, Integer.valueOf(task.getCalculationStateCount()));
				List<ExternalTaskMetadata> valueSnapshots = captureExternalTaskMetadata(updates);
				target.runAtomicModelCommand(markApplied -> {
					if (!mayApply.getAsBoolean()) {
						result.loadStatus = LoadStatus.TRANSIENT_FAILURE;
						result.loadFailure = new IOException("The opened MPO refresh owner changed before publication");
						return Boolean.FALSE;
					}
					TaskDurationBatchService durationBatch = new TaskDurationBatchService(target, projectSnapshot);
					var untouchedPredecessors = Collections.newSetFromMap(new IdentityHashMap<Task, Boolean>());
					AttachedLocalTasks local = updates.stream().anyMatch(update -> update.values().localPredecessors() != null)
						&& sameOpenedMpo(target, external, boundMpoSource)
						? AttachedLocalTasks.capture(target) : null;
					// Rollback visits even rows after the failure point. Record exact
					// no-ops before starting, then recheck them just before each setter.
					if (local != null) {
						for (ExternalTaskUpdate update : updates)
							if (sameLocalPredecessors(local, update)) untouchedPredecessors.add(update.localTask());
					}
					try {
						for (int i = 0; i < updates.size(); i++) {
							ExternalTaskUpdate update = updates.get(i);
							TaskState before = TaskState.capture(update.localTask());
							applyExternalTaskValues(update, durationBatch, local, untouchedPredecessors);
							TaskState after = TaskState.capture(update.localTask());
							if (!before.matches(after)) {
								result.updatedTaskCount++;
								changedNodes.add(update.node());
								markApplied.run();
							}
							afterExternalTaskUpdateApplied(i + 1);
						}
						durationBatch.finish();
					} catch (RuntimeException | Error failure) {
						Throwable rollbackFailure = null;
						for (ExternalTaskMetadata values : valueSnapshots) {
							try { values.restore(!untouchedPredecessors.contains(values.task())); }
							catch (Throwable current) { rollbackFailure = appendRollbackFailure(rollbackFailure, current); }
						}
						try { projectSnapshot.restore(target, this); }
						catch (Throwable current) { rollbackFailure = appendRollbackFailure(rollbackFailure, current); }
						for (Map.Entry<Task, Integer> entry : calculationStateSnapshots.entrySet()) {
							try { entry.getKey().setCalculationStateCount(entry.getValue().intValue()); }
							catch (Throwable current) { rollbackFailure = appendRollbackFailure(rollbackFailure, current); }
						}
						if (rollbackFailure != null && rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
						throw failure;
					}
					return Boolean.valueOf(result.updatedTaskCount > 0);
				}, Boolean.TRUE::equals, changed -> Boolean.TRUE);
			}
		} finally {
			Environment.setImporting(wasImporting);
			if (!wasDirty && !result.hasLoadFailure() && mayApply.getAsBoolean()) {
				target.setGroupDirty(false);
			}
		}
		fireTaskUpdates(target, changedNodes);
		return result;
	}

	private static Throwable appendRollbackFailure(Throwable current, Throwable next) {
		if (current == null) return next;
		if (current != next) current.addSuppressed(next);
		return current;
	}

	private List<ExternalTaskUpdate> stageExternalTaskUpdates(Project target, Project external, Set<Long> lockedTaskIds,
			boolean checkLocalLinks, ApplyResult result) {
		List<ExternalTaskUpdate> updates = new ArrayList<>();
		AttachedLocalTasks incomingLocal = null;
		for (Iterator<Task> i = external.getTaskOutlineIterator(); i.hasNext();) {
			Task externalTask = i.next();
			TaskState incoming = TaskState.capture(externalTask);
			if (incoming == null) {
				continue;
			}
			Task localTask = findMatchingTask(target, incoming.taskId, incoming);
			if (localTask == null) {
				continue;
			}
			// A SubProj row is a read-only link placeholder, not editable task content
			// of the target.  MPO round-trips include the linked child's own reference
			// row; matching it to the in-memory placeholder must not route into the
			// duration batch (the placeholder is neither writable nor snapshot-owned).
			if (externalTask.isSubproject() || localTask.isSubproject()) {
				continue;
			}
			if (isLocked(localTask, lockedTaskIds)) {
				result.skippedLockedTaskIds.add(Long.valueOf(localTask.getUniqueId()));
				continue;
			}
			if (!TaskState.capture(localTask).matches(incoming)) {
				// No graph walk for no-op refreshes or rows without links.
				if (checkLocalLinks && !externalTask.getPredecessorList().isEmpty()) {
					checkLocalLinks = false;
					incomingLocal = AttachedLocalTasks.capture(external);
				}
				ExternalTaskValues values = ExternalTaskValues.capture(externalTask, incomingLocal);
				updates.add(new ExternalTaskUpdate(localTask, values, findTaskNode(target, localTask)));
			}
		}
		return updates;
	}

	private List<ExternalTaskMetadata> captureExternalTaskMetadata(List<ExternalTaskUpdate> updates) {
		List<ExternalTaskMetadata> snapshots = new ArrayList<>(updates.size());
		for (ExternalTaskUpdate update : updates) snapshots.add(ExternalTaskMetadata.capture(update.localTask()));
		return snapshots;
	}

	void afterExternalTaskUpdateApplied(int appliedCount) { }

	private record ExternalTaskUpdate(Task localTask, ExternalTaskValues values, Node node) { }

	private record ExternalTaskValues(String name, String notes, String predecessors, long duration,
		Double percentComplete, boolean normalTask, LocalPredecessors localPredecessors) {
		static ExternalTaskValues capture(Task task, AttachedLocalTasks document) {
			return new ExternalTaskValues(task.getName(), task.getNotes(), task.getUniqueIdPredecessors(),
				task.getDuration(), independentPercentComplete(task), task instanceof NormalTask,
				document == null ? null : document.predecessors(task));
		}
	}

	private static boolean sameOpenedMpo(Project target, Project external, OpenProjectFileIdentity source) {
		// LocalSession replaces the manifest's numeric project ID with a path-based runtime ID.
		return source != null && source.equals(target.getOpenedFileIdentity()) && target != external
			&& target.getDocumentId().equals(external.getDocumentId());
	}

	/** Equality witness only. It never proposes resolving, adding or modifying a dependency. */
	private record LocalPredecessor(long uid, int kind, long rawWorkingLag) { }
	private record LocalPredecessors(long successorUid, List<LocalPredecessor> values) { }

	// The UI refresh may run on the EDT. Scan each outgoing list once, never
	// findRight once per successor on a high-fan-out predecessor. Index by
	// object identity in both directions, rejecting ambiguous parallel links.
	static Map<Task, Map<Task, Dependency>> indexRefreshLinks(List<Task> tasks) {
		if (tasks.size() > MAX_REFRESH_WITNESS_TASKS) return null;
		Map<Task, Map<Task, Dependency>> bySuccessor = new IdentityHashMap<>();
		int remaining = MAX_REFRESH_WITNESS_EDGES;
		long childVisits = MAX_REFRESH_WITNESS_CHILD_VISITS;
		for (Task from : tasks) {
			var outgoing = from.getSuccessorList();
			if (outgoing.size() > remaining) return null;
			// isSummary scans WBS children, including assignment rows. Charge once
			// as receiver and once per outgoing edge for a whole comparison pass.
			var children = from.getWbsChildrenNodes();
			if (children != null) {
				childVisits -= (1L + outgoing.size()) * children.size();
				if (childVisits < 0L) return null;
			}
			for (Association association : outgoing) {
				if (--remaining < 0 || !(association instanceof Dependency edge) || edge.getPredecessor() != from
						|| !(edge.getSuccessor() instanceof Task to) || to == from || edge.isCrossProject())
					return null;
				Map<Task, Dependency> row = bySuccessor.computeIfAbsent(to, ignored -> new IdentityHashMap<>(1));
				if (row.size() >= MAX_REFRESH_WITNESS_PREDECESSORS || row.put(from, edge) != null) return null;
			}
		}
		return bySuccessor;
	}

	private record AttachedLocalTasks(Project owner, Map<Long, Task> byUid,
			Map<Task, Map<Task, Dependency>> bySuccessor) {
		static AttachedLocalTasks capture(Project owner) {
			// LocalSession marks even an ordinary standalone MPO master. Exclude actual
			// linked models/references and shared scope, not the runtime master flag.
			ResourcePool pool = owner.getResourcePool();
			if (pool == null || owner.isOpenedAsSubproject() || owner.isResourcePoolProject()
					|| owner.getTaskList().size() > MAX_REFRESH_WITNESS_TASKS
					|| !owner.getReferringSubprojectTasks().isEmpty() || owner.getSharedResourcePoolFile() != null
					|| owner.getSharedResourcePoolProjectId() != 0L || owner.isSharedResourcePoolUnresolved()
					|| pool.isMaster() || pool.getProjects().stream().anyMatch(project -> project != owner))
				return null;
			Map<Long, Task> byUid = new LinkedHashMap<>();
			for (Iterator<Task> iterator = owner.getTaskOutlineIterator(); iterator.hasNext();) {
				Task task = iterator.next();
				long uid = task.getUniqueId();
				if (uid <= 0L || byUid.size() >= MAX_REFRESH_WITNESS_TASKS
						|| !ordinaryTask(owner, task) || byUid.putIfAbsent(uid, task) != null)
					return null;
			}
			// Both the editable outline and the scheduler's model must name the exact same objects.
			Set<Task> seen = Collections.newSetFromMap(new IdentityHashMap<>());
			for (Task task : owner.getTaskList())
				if (task == null || byUid.get(task.getUniqueId()) != task || !seen.add(task)) return null;
			if (seen.size() != byUid.size()) return null;
			var links = indexRefreshLinks(owner.getTaskList());
			if (links == null || !seen.containsAll(links.keySet())) return null;
			return new AttachedLocalTasks(owner, byUid, links);
		}

		private static boolean ordinaryTask(Project owner, Task task) {
			return task instanceof NormalTask && task.getProject() == owner && task.getOwningProject() == owner
				&& !task.isExternal() && !task.isSubproject() && !task.isInSubproject()
				&& task.getExternalProjectFile() == null;
		}

		private boolean leaf(Task task) {
			return byUid.get(task.getUniqueId()) == task && ordinaryTask(owner, task)
				&& !task.isSummary() && !task.isInactiveTask();
		}

		LocalPredecessors predecessors(Task successor) {
			Map<Task, Dependency> reciprocal = bySuccessor.get(successor);
			if (reciprocal == null || !leaf(successor)) return null;
			var incoming = successor.getPredecessorList();
			if (incoming.size() != reciprocal.size()) return null;
			// Order is observable in the predecessor field. Never silently reinterpret
			// reordered or partially changed lists as an unchanged association.
			List<LocalPredecessor> values = new ArrayList<>(incoming.size());
			Set<Task> seen = Collections.newSetFromMap(new IdentityHashMap<>(incoming.size()));
			for (Association association : incoming) {
				// Compare endpoint project IDs only within this graph. Desktop
				// Open can replace the project UID without rewriting either task.
				if (!(association instanceof Dependency edge) || edge.getSuccessor() != successor || edge.isDisabled()
						|| !(edge.getPredecessor() instanceof Task from) || from == successor
						|| edge.isCrossProject() || !seen.add(from) || reciprocal.get(from) != edge || !leaf(from))
					return null;
				long rawLag = edge.getLag();
				long millis = Duration.millis(rawLag);
				int unit = Duration.getType(rawLag);
				if (rawLag == Long.MIN_VALUE || unit < TimeUnit.NONE || unit > TimeUnit.YEARS
						|| millis < -Duration.MAX_DURATION || millis > Duration.MAX_DURATION
						|| Duration.isEstimated(rawLag) || rawLag != Duration.setAsTimeUnit(millis, unit)
						|| edge.getDependencyType() < 0 || edge.getDependencyType() > 3)
					return null;
				values.add(new LocalPredecessor(from.getUniqueId(), edge.getDependencyType(), rawLag));
			}
			return new LocalPredecessors(successor.getUniqueId(), List.copyOf(values));
		}
	}

	private static boolean sameLocalPredecessors(AttachedLocalTasks local, ExternalTaskUpdate update) {
		LocalPredecessors incoming = update.values().localPredecessors();
		// A display-row fallback can stage the same local task for another UID.
		// Do not walk a large live row repeatedly, or admit a different successor.
		return local != null && incoming != null && incoming.successorUid() == update.localTask().getUniqueId()
			&& incoming.equals(local.predecessors(update.localTask()));
	}

	private record ExternalTaskMetadata(Task task, String name, String notes, String predecessors) {
		static ExternalTaskMetadata capture(Task task) {
			return new ExternalTaskMetadata(task, task.getName(), task.getNotes(), task.getUniqueIdPredecessors());
		}
		void restore(boolean restorePredecessors) {
			task.setName(name);
			task.setNotes(notes);
			if (!restorePredecessors) return;
			try { task.setUniqueIdPredecessors(predecessors); }
			catch (FieldParseException failure) { throw new IllegalStateException("Could not restore task predecessors", failure); }
		}
	}

	private boolean isLocked(Task task, Set<Long> lockedTaskIds) {
		return task != null && lockedTaskIds != null && lockedTaskIds.contains(Long.valueOf(task.getUniqueId()));
	}

	private Task findTaskByIdFallback(Project project, TaskState state) {
		if (project == null || state == null) {
			return null;
		}
		return Project.findTaskById(Long.valueOf(state.id), project.getTaskList());
	}

	private Node findTaskNode(Project target, Task task) {
		return target == null || target.getTaskOutline() == null ? null : target.getTaskOutline().search(task);
	}

	private void applyExternalTaskValues(ExternalTaskUpdate update, TaskDurationBatchService durationBatch,
			AttachedLocalTasks local, Set<Task> untouchedPredecessors) {
		Task localTask = update.localTask();
		ExternalTaskValues values = update.values();
		localTask.setName(values.name());
		localTask.setNotes(values.notes());
		if (localTask instanceof NormalTask && values.normalTask()) {
			NormalTask localNormal = (NormalTask) localTask;
			// Finish is derived from start, duration and calendar by the batch recalculation.
			// Writing it through the entry setter would snap it to the default end time.
			if (values.duration() != localNormal.getDuration())
				durationBatch.apply(localNormal, values.duration());
			// A different parent field (such as notes) may legitimately require a refresh.
			// Do not write rolled-up progress, which can change descendant state past their locks.
			if (values.percentComplete() != null && !localNormal.isPercentCompleteDerivedFromChildren())
				localNormal.setPercentComplete(values.percentComplete().doubleValue());
		}
		if (!untouchedPredecessors.contains(localTask) || !sameLocalPredecessors(local, update)) {
			// A throwing setter may have written already; preserve the existing rollback path.
			untouchedPredecessors.remove(localTask);
			try {
				localTask.setUniqueIdPredecessors(values.predecessors());
			} catch (FieldParseException e) {
				// Keep the refresh best-effort; malformed external links will still be caught on save.
			}
		}
		localTask.markTaskAsNeedingRecalculation();
	}

	// Capture the affected rows before involving either scheduling or external observers.
	// A scheduler refresh is still required even when a changed task lacks an outline row.
	private record ExternalTaskPublication(List<Node> visibleRows) {
		static ExternalTaskPublication capture(List<Node> changedNodes) {
			if (changedNodes == null || changedNodes.isEmpty()) return null;
			return new ExternalTaskPublication(changedNodes.stream().filter(Objects::nonNull).toList());
		}
	}

	void fireTaskUpdates(Project target, List<Node> changedNodes) {
		ExternalTaskPublication publication = ExternalTaskPublication.capture(changedNodes);
		if (publication != null) publishExternalTaskUpdates(target, publication);
	}

	private void publishExternalTaskUpdates(Project target, ExternalTaskPublication publication) {
		// This legacy callback does more than repaint: Project is itself a hierarchy
		// listener that reconciles parent/dependency state. It must not be replayed
		// as if it were a passive rendering notification.
		NodeModel model = target.getTaskOutline();
		if (!publication.visibleRows().isEmpty()) {
			model.getHierarchy().fireUpdate(publication.visibleRows().toArray(Node[]::new));
		}
		target.fireScheduleChanged(this, null);
	}
}
