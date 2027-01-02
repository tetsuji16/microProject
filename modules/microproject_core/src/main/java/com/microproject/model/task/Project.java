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
package com.microproject.model.task;

import com.microproject.model.workboard.WorkBoardData;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.EventListener;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLongFieldUpdater;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.function.Predicate;



import com.microproject.algorithm.ReverseQuery;
import com.microproject.association.Association;
import com.microproject.association.InvalidAssociationException;
import com.microproject.configuration.CircularDependencyException;
import com.microproject.configuration.FieldDictionary;
import com.microproject.configuration.Settings;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.Hyperlink;
import com.microproject.datatype.ImageLink;
import com.microproject.document.Document;
import com.microproject.document.ObjectEvent;
import com.microproject.document.ObjectEventManager;
import com.microproject.document.ObjectSelectionEventManager;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.HasExtraFields;
import com.microproject.schedule.IntervalConsumer;
import com.microproject.view.configuration.GanttBarFormatOverrides;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.node.Node;
import com.microproject.node.NodeException;
import com.microproject.node.NodeFactory;
import com.microproject.node.NodeList;
import com.microproject.node.NodeVisitor;
import com.microproject.node.OutlineCollection;
import com.microproject.node.OutlineCollectionImpl;
import com.microproject.node.OutlineModel;
import com.microproject.node.event.HierarchyEvent;
import com.microproject.node.event.HierarchyListener;
import com.microproject.node.model.AssignmentNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.node.model.NodeModelFactory;
import com.microproject.node.transform.filtering.NotAssignmentFilter;
import com.microproject.options.CalendarOption;
import com.microproject.options.ScheduleOption;
import com.microproject.options.TimesheetOption;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.assignment.TimeDistributedDataConsolidator;
import com.microproject.model.assignment.TimeDistributedFields;
import com.microproject.model.assignment.UsageDetailFields;
import com.microproject.model.assignment.TimeDistributedFieldVisibility;
import com.microproject.model.assignment.timesheet.TimesheetHelper;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.model.assignment.timesheet.UpdatesFromTimesheet;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.HasBaseCalendar;
import com.microproject.model.calendar.HasCalendar;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.costing.EarnedValueCalculator;
import com.microproject.model.costing.EarnedValueFields;
import com.microproject.model.costing.EarnedValueValues;
import com.microproject.model.costing.ExpenseType;
import com.microproject.model.costing.HasExpenseType;
import com.microproject.schedule.criticalpath.CriticalPath;
import com.microproject.schedule.criticalpath.TaskSchedule;
import com.microproject.schedule.criticalpath.HasSentinels;
import com.microproject.schedule.criticalpath.SchedulingAlgorithm;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.key.HasKey;
import com.microproject.model.key.HasKeyImpl;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.DataSnapshot;
import com.microproject.schedule.BarClosure;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.Schedule;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.schedule.ScheduleEventManager;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleUtil;
import com.microproject.model.snapshot.BaselineScheduleFields;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.gantt.GanttDrawings;
import com.microproject.model.snapshot.SnapshottableImpl;
import com.microproject.model.time.MutableHasStartAndEnd;
import com.microproject.print.PrintSettings;
import com.microproject.util.ErrorLogger;
import com.microproject.persistence.data.DataObject;
import com.microproject.persistence.data.DistributionComparator;
import com.microproject.persistence.data.DistributionConverter;
import com.microproject.persistence.data.DistributionData;
import com.microproject.session.FileHelper;
import com.microproject.i18n.Messages;
import com.microproject.transaction.MultipleTransactionManager;
import com.microproject.transaction.ModelMemento.CommandState;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.EditSupport;
import com.microproject.util.DateTime;
import com.microproject.util.Environment;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.SelectedSidecarIdentity;
import com.microproject.util.UiDispatch;

/**
 * Project class
 */
public class Project implements Document, BelongsToDocument, HasKey, HasPriority, MutableHasStartAndEnd, ProjectSpecificFields, HasNotes, HasBaseCalendar, HasCalendar, NodeModelDataFactory, HierarchyListener, HasTimeDistributedData, TimeDistributedFields, UsageDetailFields, EarnedValueValues, EarnedValueFields, DataObject, HasSentinels, BaselineScheduleFields, Schedule,UpdatesFromTimesheet, HasExtraFields, HasExpenseType, SavableToWorkspace {
	private record LeafScheduleTransition(NormalTask task, RollupSpan span, double percentComplete) { }
	static final long serialVersionUID = 17283790404932L;
	private transient boolean manualActualCostMode; // Native MPO stores this in MSPDI, not legacy POD.

	/** True when actual costs are supplied independently of work and rates. */
	public boolean isManualActualCostMode() { return manualActualCostMode; }

	/** Whether this model or any attached task owner has imported manual cost semantics. */
	public boolean hasManualActualCostModeInTaskOwnership() {
		if (isManualActualCostMode()) return true;
		for (Task task : getTaskList()) {
			Project owner = task.getOwningProject();
			if (owner != null && owner.isManualActualCostMode()) return true;
		}
		return false;
	}

	public void setManualActualCostMode(boolean manual) {
		if (manualActualCostMode != manual) {
			manualActualCostMode = manual;
			setDirty(true);
		}
	}
	private static final Logger logger = Logger.getLogger(Project.class.getName());
	private long statusDate = 0;
	private transient ProgressLineSettings progressLineSettings;
	/** MSP "New tasks created": persisted as MSPDI NewTasksAreManual, absent means automatic (#1841). */
	private transient boolean newTasksManual;
	private transient volatile GanttAnnotationState ganttAnnotationState;

	/** The default and any legacy per-user workspace choice are not stored in MPO. */
	public enum GanttAnnotation { RESOURCE_NAMES, TASK_NAME, HIDDEN }

	/** Last native selection and the current explicit choice; null represents no choice. */
	public record GanttAnnotationState(GanttAnnotation current, GanttAnnotation saved) {
		private static final GanttAnnotationState ABSENT = new GanttAnnotationState(null, null);
		public boolean pending() { return current != saved; }
	}

	public GanttAnnotationState getGanttAnnotationState() {
		GanttAnnotationState state = ganttAnnotationState;
		return state == null ? GanttAnnotationState.ABSENT : state;
	}

	/** This is a view setting, not an edit to the task model or its undo history. */
	public void chooseGanttAnnotation(GanttAnnotation value) {
		java.util.Objects.requireNonNull(value);
		ProjectMutationState.coordinated(() -> {
			GanttAnnotationState state = getGanttAnnotationState();
			if (state.current() != value)
				ganttAnnotationState = new GanttAnnotationState(value, state.saved());
		});
	}

	public void restoreGanttAnnotation(GanttAnnotation value) {
		ganttAnnotationState = value == null ? null : new GanttAnnotationState(value, value);
	}

	/** A newer UI choice during the write must remain pending, not be overwritten. */
	public void acknowledgeGanttAnnotationSave(GanttAnnotationState capture, GanttAnnotation committed) {
		ProjectMutationState.coordinated(() -> {
			GanttAnnotationState live = getGanttAnnotationState();
			GanttAnnotation current = live == capture ? committed : live.current();
			ganttAnnotationState = current == null && committed == null
				? null : new GanttAnnotationState(current, committed);
		});
	}
	/** Per-category sheet text styles, persisted by MPO sidecar (not POD). */
	private transient SheetTextStyles sheetTextStyles;
	private String manager="";
	private transient HasKeyImpl hasKey;
	private String notes="";
	private transient LinkedList<Task> tasks = new LinkedList<>();
	private transient ResourcePool resourcePool = null;
	private transient SchedulingAlgorithm schedulingAlgorithm = null;
	private transient boolean initialized = false;
	@CommandState private transient ScheduleEventManager scheduleEventManager = newScheduleEventManager();
	@CommandState private transient MultipleTransactionManager multipleTransactionManager = new MultipleTransactionManager();
	@CommandState private transient int multipleTransactionDepth;
	@CommandState private transient Map<Task, HierarchyParentUpdate> deferredHierarchyParentUpdates = new IdentityHashMap<>();
	@CommandState private transient ObjectEventManager objectEventManager = newObjectEventManager();
	@CommandState private transient ObjectSelectionEventManager objectSelectionEventManager = new ObjectSelectionEventManager();
	@CommandState private transient int eventBatchDepth;
	@CommandState private transient Thread eventBatchOwner;
	/** True while a single notification fired outside every command runs as a command of its own. */
	@CommandState private transient boolean unbatchedPublication;
	@CommandState private transient List<AdditionalObjectEventManager> additionalEventManagers = new ArrayList<>();
	@CommandState private transient com.microproject.undo.EditSupport.Activation undoBatchActivation;
	@CommandState private transient List<EditSupport.Checkpoint> undoBatchCheckpoints = new ArrayList<>();

	private transient int taskIdCounter = 0;
	private transient boolean isGroupDirty = false;
	private transient boolean isDirty = false;
	private transient boolean readOnly = false;
	private transient boolean importedAggregateWork;
	public boolean hasImportedAggregateWork() { return importedAggregateWork; }
	public void markImportedAggregateWork() { importedAggregateWork = true; }
	private transient List<String> loadWarnings;
	private transient SubprojectHandler subprojectHandler;
	public transient static Project lastDeserialized = null;
	long start;
	long end;
	private SummaryEnvelope summaryEnvelope = new SummaryEnvelope();
	long duration;
	boolean forward = true;
	int priority = 500;
	/** The current date that the user chose; 0 while the project follows today. */
	long currentDate = 0;
	private transient java.time.Clock currentDateClock;
	private Map<String, Object> extraFields = null;
	/** Project-scoped report definitions persisted with native project files. */
	private Map<String, String> customReportPresets = new LinkedHashMap<>();
	private transient Map<String, CustomReportPresetIdentity> customReportPresetIdentities;
	private GanttBarFormatOverrides ganttBarFormatOverrides = new GanttBarFormatOverrides();
	private double risk = 0.0D;
	private double netPresentValue = 0.0D;
	private int benefit = 0;
	/** Canonical file path of the resource-pool project used by this sharer. */
	private String sharedResourcePoolFile;
	/** Stable numeric identity of the persisted resource-pool project. */
	private long sharedResourcePoolProjectId;
	/** True while the persisted shared-pool reference cannot be resolved. */
	private boolean sharedResourcePoolUnresolved;
	/** MSP-compatible conflict policy: true means the resource pool wins. */
	private boolean resourcePoolTakesPrecedence = true;
	transient int projectStatus = ProjectStatus.Kind.PLANNING.code(); // exposed in database
	transient int projectType = ProjectType.Kind.OTHER.code(); // exposed in database
	transient int expenseType = ExpenseType.Kind.NONE.code();// exposed in database
	transient String group;// exposed in database
	transient String division;// exposed in database

	private transient boolean openedAsSubproject = false;
	private transient Hyperlink documentFolderUrl = null;
	private transient long earliestStartingTask = 0L; // used for subprojects
	private transient long latestFinishingTask = 0L; // used for subprojects
	private static Project dummy = null;


	private transient NodeModel taskModel = null;
	private transient NodeModel resourceModel = null;
	private transient List<Task> repaired = null;
	private transient Date creationDate,lastModificationDate;
	private transient IdentityFacade identityFacade = new IdentityFacade();
	/**
	 * Issue #227: created timestamp persisted on the object (not the transient
	 * identityFacade) so it survives load/save round-trips. See com.microproject.model.task.Task#created.
	 */
	protected Date created = new Date();
	/**
	 * Stable document identity for cross-project references and MPOF manifests.
	 * It is deliberately separate from the legacy numeric unique id, which can
	 * be reassigned by importers.  Older serialized projects lazily receive an
	 * identity the first time they participate in a multi-project workflow.
	 */
	private String documentId = java.util.UUID.randomUUID().toString();
	private transient BaselineFacade baselineFacade = new BaselineFacade();
	private transient SubprojectFacade subprojectFacade = new SubprojectFacade();
	private transient ScheduleFacade scheduleFacade = new ScheduleFacade();
	private transient TaskAggregationFacade taskAggregationFacade = new TaskAggregationFacade();
	private transient TaskLifecycleFacade taskLifecycleFacade = new TaskLifecycleFacade();
	/*
	 * Runtime extensions belong to a document instance, but must never become
	 * part of the legacy POD object graph.  Feature-specific services use their
	 * state type as the key, which prevents process-global registries and makes
	 * disposal deterministic.
	 */
	@CommandState private transient Map<Class<?>, Object> transientDocumentState;
	/** The part of that state which the user made and a failed command has to put back. */
	private transient Map<Class<?>, Object> documentContent;

	private Map<Class<?>, Object> documentStates(Class<?> type) {
		return com.microproject.transaction.ModelMemento.DocumentContent.class.isAssignableFrom(type)
			? documentContent : transientDocumentState;
	}

	public final synchronized <T> T findTransientDocumentState(Class<T> type) {
		Map<Class<?>, Object> states = documentStates(type);
		return states == null ? null : type.cast(states.get(type));
	}

	public final synchronized <T> T getOrCreateTransientDocumentState(Class<T> type, Supplier<? extends T> factory) {
		if (type == null || factory == null) throw new IllegalArgumentException("Transient document state type and factory are required");
		T current = findTransientDocumentState(type);
		if (current != null) return current;
		T created = type.cast(factory.get());
		if (created == null) throw new IllegalArgumentException("Transient document state factory returned null");
		if (transientDocumentState == null) {
			transientDocumentState = new HashMap<Class<?>, Object>();
			documentContent = new HashMap<Class<?>, Object>();
		}
		documentStates(type).put(type, created);
		return created;
	}

	public final synchronized void removeTransientDocumentState(Class<?> type) {
		Map<Class<?>, Object> states = documentStates(type);
		if (states != null) states.remove(type);
	}

	/** Returns this document's transient mutation barrier and committed revision. */
	public final ProjectMutationState getMutationState() {
		return getOrCreateTransientDocumentState(ProjectMutationState.class, ProjectMutationState::new);
	}

	/** Runs one model command at the project revision/event publication boundary. */
	public boolean runModelMutation(ModelMutation operation) {
		java.util.Objects.requireNonNull(operation, "operation");
		return runModelCommand(operation::apply, Boolean.TRUE::equals, changed -> Boolean.TRUE);
	}

	/** Runs a typed command through the shared project barrier and event-batch lifecycle. */
	public <T, E extends Exception> T runModelCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult,
			java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted) throws E {
		return runModelCommand(operation, changedResult, resultWhenEventsWereEmitted, List.of());
	}

	/** Runs a command while additional document observers join the same revisioned publication batch. */
	public <T, E extends Exception> T runModelCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult,
			java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted,
			Collection<AdditionalObjectEventManager> additionalManagers) throws E {
		return runModelCommand(operation, changedResult, resultWhenEventsWereEmitted, additionalManagers, false);
	}

	/** Runs a model command that restores its own model changes when its operation fails. */
	public <T, E extends Exception> T runAtomicModelCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult,
			java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted) throws E {
		return runModelCommand(operation, changedResult, resultWhenEventsWereEmitted, List.of(), true);
	}

	/** Runs an atomic model command while additional document observers join its event boundary. */
	public <T, E extends Exception> T runAtomicModelCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult,
			java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted,
			Collection<AdditionalObjectEventManager> additionalManagers) throws E {
		return runModelCommand(operation, changedResult, resultWhenEventsWereEmitted, additionalManagers, true);
	}

	/** Internal assignment graph callbacks take their caller's dirtiness/Undo ownership. */
	public <T, E extends Exception> T runAtomicAssignmentGraphCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult,
			java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted,
			Collection<AdditionalObjectEventManager> additionalManagers) throws E {
		return runModelCommand(operation, changedResult, resultWhenEventsWereEmitted, additionalManagers, true, null, List.of());
	}

	private <T, E extends Exception> T runModelCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult,
			java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted,
			Collection<AdditionalObjectEventManager> additionalManagers, boolean atomicFailure) throws E {
		return runModelCommand(operation, changedResult, resultWhenEventsWereEmitted, additionalManagers, atomicFailure, List.of());
	}

	/** Runs a command that writes only the given rows, what they own and the dates that follow from them. */
	public <T, E extends Exception> T runRowCommand(Collection<?> rows, ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changed, java.util.function.UnaryOperator<T> emitted) throws E {
		if (rows.isEmpty()) throw new IllegalArgumentException("a row command names its rows");
		return runModelCommand(operation, changed, emitted, List.of(), false, rows);
	}

	/** Set when a failed command could not be taken back, so the content is neither the old nor the new state. */
	@CommandState private transient volatile boolean contentUncertain;
	/** The file the document had when the command could not be taken back; it keeps the last good state. */
	@CommandState private transient volatile String lastGoodFile;

	/** Whether the document may be saved under another name only, because a failed command could not be taken back. */
	public final boolean isContentUncertain() {
		return contentUncertain;
	}

	/** The file that must keep the last good state of this document, or null while the document can be trusted. */
	final String getLastGoodFile() {
		return contentUncertain ? lastGoodFile : null;
	}

	/** Whether writing to the target would replace a file that must keep the state from before the failed command. */
	public final boolean keepsLastGoodState(String target) {
		return contentUncertain && (sameFile(target, getFileName()) || sameFile(target, lastGoodFile));
	}

	/** Every writer asks this right before it replaces a file: the command may have failed after Save was pressed. */
	public final void requireLastGoodFileKept(java.io.File target) throws java.io.IOException {
		if (keepsLastGoodState(target.getPath()))
			throw new LastGoodFileException(com.microproject.i18n.Messages.format("Message.contentUncertain", getName()));
	}

	/** Also follows links, which a comparison of the names cannot see. */
	static boolean sameFile(String target, String file) {
		if (com.microproject.util.FilePathUtils.sameFileIdentity(target, file)) return true;
		if (target == null || file == null || target.isBlank() || file.isBlank()) return false;
		try {
			return java.nio.file.Files.isSameFile(java.nio.file.Path.of(target), java.nio.file.Path.of(file));
		} catch (java.io.IOException | java.nio.file.InvalidPathException notComparable) {
			return false; // one of them does not exist, so it cannot be the other
		}
	}

	private static final class LastGoodFileException extends java.io.IOException
			implements com.microproject.port.SaveFailureFeedback {
		private static final long serialVersionUID = 1L;

		LastGoodFileException(String message) {
			super(message);
		}

		@Override public String userFacingMessage() {
			return getMessage();
		}
	}

	/** Tells the user once every command has ended, also when an enclosing command takes its own work back. */
	private void announceUncertainContent() {
		ProjectMutationState.publishAfterAllScopes(() -> com.microproject.util.Alert.error(
			com.microproject.i18n.Messages.format("Message.contentUncertain", getName())), this::announceUncertainContent);
	}

	/** The document becomes read-only: it can be looked at and saved under another name, but not over its file. */
	private void blockAfterFailedRollback(Throwable failure) {
		if (!contentUncertain) {
			lastGoodFile = getFileName();
			contentUncertain = true;
			announceUncertainContent();
		}
		logger.log(java.util.logging.Level.SEVERE, "A failed edit could not be taken back; the document is now read-only", failure);
	}

	/** A transaction that cannot restore its own snapshot must report its exact captured owners. */
	public static Throwable reportFailedModelRestore(Collection<Project> owners, Throwable edit, Throwable restore) {
		Throwable primary = CommandRollback.reportExternalRestoreFailure(edit, restore);
		var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Project, Boolean>());
		for (Project owner : owners) if (seen.add(owner)) {
			try { owner.blockAfterFailedRollback(primary); }
			catch (RuntimeException | Error diagnosticFailure) {
				if (diagnosticFailure != primary) {
					// A warning cannot displace the already recorded restore error.
					com.microproject.transaction.RestorationFailure.attachDiagnostic(primary, diagnosticFailure);
				}
			}
		}
		return primary;
	}

	/** Share the failed-restore boundary with transactions whose snapshot is owned outside Project. */
	public static com.microproject.transaction.ModelTransaction.RestoreBoundary modelRestoreBoundary(Collection<Project> owners) {
		return new com.microproject.transaction.ModelTransaction.RestoreBoundary() {
			@Override public Throwable failed(Throwable edit, Throwable restore) {
				return reportFailedModelRestore(owners, edit, restore);
			}
			@Override public Error pendingFatal() { return CommandRollback.pendingFatalRestoreFailure(); }
			@Override public Throwable pendingUnrepaired() { return CommandRollback.pendingUnrepairedRestoreFailure(); }
		};
	}

	private <T, E extends Exception> T runModelCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult, java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted,
			Collection<AdditionalObjectEventManager> additionalManagers, boolean restoresItself, Collection<?> targets) throws E {
		try (var ownDirty = Task.beginIndependentAssignmentDirtyCheckpoint(this)) {
			return runModelCommand(operation, changedResult, resultWhenEventsWereEmitted,
				additionalManagers, restoresItself, ownDirty, targets);
		}
	}

	/**
	 * Runs one command: validate and authorize, capture before the first write, apply, calculate, commit.
	 *
	 * <p>The operation calls {@code markApplied} before it writes. From there on a failure of the
	 * operation or of the calculation puts the model, the Undo history, the dirty
	 * flags and the revision back and announces nothing (#410). A failure of an observer comes after the
	 * commit and is only reported.</p>
	 */
	private <T, E extends Exception> T runModelCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult,
			java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted,
			Collection<AdditionalObjectEventManager> additionalManagers, boolean restoresItself,
			Task.IndependentAssignmentDirtyCheckpoint ownDirty, Collection<?> targets) throws E {
		java.util.Objects.requireNonNull(operation, "operation");
		java.util.Objects.requireNonNull(changedResult, "changedResult");
		java.util.Objects.requireNonNull(resultWhenEventsWereEmitted, "resultWhenEventsWereEmitted");
		java.util.Objects.requireNonNull(additionalManagers, "additionalManagers");
		ProjectMutationState state = getMutationState();
		ProjectMutationState.Scope mutation = state.begin();
		CommandRollback rollback = CommandRollback.open();
		try {
			return runModelCommand(operation, changedResult, resultWhenEventsWereEmitted, additionalManagers,
				restoresItself, ownDirty, targets, mutation, rollback);
		} finally {
			rollback.close();
		}
	}

	private <T, E extends Exception> T runModelCommand(ModelCommand<T, E> operation,
			java.util.function.Predicate<? super T> changedResult,
			java.util.function.UnaryOperator<T> resultWhenEventsWereEmitted,
			Collection<AdditionalObjectEventManager> additionalManagers, boolean restoresItself,
			Task.IndependentAssignmentDirtyCheckpoint ownDirty, Collection<?> targets,
			ProjectMutationState.Scope mutation, CommandRollback rollback) throws E {
		int depthBeforeBatch;
		synchronized (this) {
			depthBeforeBatch = eventBatchDepth;
		}
		AtomicEventCheckpoint eventCheckpoint;
		int initialPendingEvents;
		int position = rollback.position();
		try {
			Collection<AdditionalObjectEventManager> managers = withResourcePool(additionalManagers);
			eventCheckpoint = atomicEventCheckpoint(managers);
			beginEventBatch(managers);
			initialPendingEvents = pendingEventCount();
		} catch (RuntimeException | Error failure) {
			abandonModelCommandStart(mutation, depthBeforeBatch, failure);
			throw failure;
		}
		boolean[] applied = { false };
		boolean operationDone = false;
		T result;
		boolean changed;
		try {
			// This operation undoes its own failure; the capture is for a failure of the calculation after it.
			if (restoresItself && depthBeforeBatch == 0 && !rollback.hasCaptures()) rollback.capture(this, List.of());
			result = operation.apply(() -> {
				if (applied[0]) return;
				rollback.requireNoFatalRestoreFailure();
				if (!restoresItself) rollback.capture(this, targets);
				applied[0] = true;
			});
			operationDone = true;
			rollback.requireNoFatalRestoreFailure();
			boolean hasFacts = pendingEventCount() > initialPendingEvents;
			if (hasFacts) result = resultWhenEventsWereEmitted.apply(result);
			changed = changedResult.test(result) || hasFacts;
			if (changed && !hasFacts)
				fireScheduleChanged(this, com.microproject.schedule.ScheduleEvent.SCHEDULE);
			if (changed && depthBeforeBatch == 0 && rollback.hasCaptures()) {
				settleModelListenersOrFail();
				settleScheduleOrFail();
				rollback.finishSettlement(this);
			}
			rollback.requireNoFatalRestoreFailure(); // a listener or the scheduler can run commands too
			// Persisted linked owners participate in this same successful command, without
			// rerunning the scheduler that owns the materialized master projection.
			if (rollback.isOutermost() && rollback.unrepairedFailure() == null)
				changed |= rollback.commitProjectedOwners(this);
		} catch (RuntimeException | Error failure) {
			finishFailedCommand(mutation, rollback, position, eventCheckpoint, initialPendingEvents, applied[0],
				restoresItself && !operationDone, failure, ownDirty);
			rollback.rethrowFatalRestoreFailure(failure);
			throw failure;
		} catch (Exception failure) {
			finishFailedCommand(mutation, rollback, position, eventCheckpoint, initialPendingEvents, applied[0],
				restoresItself && !operationDone, failure, ownDirty);
			rollback.rethrowFatalRestoreFailure(failure);
			@SuppressWarnings("unchecked") E typedFailure = (E) failure;
			throw typedFailure;
		}
		if (rollback.isOutermost() && rollback.unrepairedFailure() != null) {
			// An inner write failed and its caller went on. Half of a command is never committed.
			Throwable failure = rollback.unrepairedFailure();
			restoreCommand(mutation, rollback, 0, eventCheckpoint, failure);
			rollback.rethrowFatalRestoreFailure(failure);
			throw new IllegalStateException("The edit was taken back because a part of it failed", failure);
		}
		long revisionBeforeCommit = getMutationState().revision();
		PendingEventBatch pending = commitEventBatch(mutation, changed);
		if (!rollback.isOutermost() && changed && getMutationState().revision() != revisionBeforeCommit)
			rollback.noteCommittedOwner(this);
		if (changed && ownDirty != null) ownDirty.markApplied();
		publishEventBatch(pending);
		return result;
	}

	private void finishFailedCommand(ProjectMutationState.Scope mutation, CommandRollback rollback, int position,
			AtomicEventCheckpoint checkpoint, int initialPendingEvents, boolean applied, boolean restoresItself,
			Throwable failure, Task.IndependentAssignmentDirtyCheckpoint ownDirty) {
		if (rollback.hasFatalRestoreFailure()) {
			// What was written stays as it is, so its documents are protected. An inner command that came
			// after the error was stopped before its first write, and its document is as good as before.
			if (applied || rollback.isOutermost() || rollback.position() > position)
				restoreCommand(mutation, rollback, position, checkpoint, failure);
			else rollbackAtomicModelCommand(mutation, checkpoint, failure);
			return;
		}
		if (restoresItself && rollback.unrepairedFailure() == null) {
			rollbackAtomicModelCommand(mutation, checkpoint, failure);
			return;
		}
		if (rollback.position() > position) {
			restoreCommand(mutation, rollback, position, checkpoint, failure);
			return;
		}
		boolean refusedBeforeWriting = !(failure instanceof RuntimeException || failure instanceof Error)
			&& pendingEventCount() == initialPendingEvents;
		if (applied) {
			// The enclosing command holds the state from before its own first write. Without one the document
			// is still being built, and a failure discards all of it.
			if (rollback.hasCaptures() && !refusedBeforeWriting) rollback.requireOutermostRollback(failure);
			rollbackAtomicModelCommand(mutation, checkpoint, failure);
			return;
		}
		publishInterruptedPass(mutation, checkpoint, initialPendingEvents, failure, ownDirty);
	}

	/**
	 * Captures a history receipt after this document's outermost command has settled its schedule,
	 * but before the history and publication are committed. Returns false outside a model command.
	 * The action may read the settled model and record history; it must not open dialogs or edit it.
	 */
	public boolean afterCurrentScheduleSettlement(Runnable action) {
		java.util.Objects.requireNonNull(action, "action");
		return getMutationState().hasActiveScopeForCurrentThread() && CommandRollback.afterSettlement(this, action);
	}

	/** Runs the action when the running command fails, before its state is put back. */
	public void beforeRestore(Runnable action) {
		CommandRollback.beforeRestore(java.util.Objects.requireNonNull(action, "action"));
	}

	private void restoreCommand(ProjectMutationState.Scope mutation, CommandRollback rollback, int position,
			AtomicEventCheckpoint checkpoint, Throwable failure) {
		Collection<Project> documents = rollback.documents(this);
		try {
			rollback.restoreSince(position);
		} catch (RuntimeException | Error restoreFailure) {
			reportFailedModelRestore(documents, failure, restoreFailure);
		}
		try {
			if (rollback.isOutermost()) rollback.withdrawCommitted();
		} catch (RuntimeException | Error withdrawalFailure) {
			// An incomplete withdrawal can leave an inconsistent Undo cursor. The
			// affected command has no safe per-publication owner recovery contract.
			reportFailedModelRestore(documents, failure, withdrawalFailure);
		} finally {
			rollbackAtomicModelCommand(mutation, checkpoint, failure);
		}
	}

	private record AtomicEventCheckpoint(int objectEvents, int scheduleEvents,
		java.util.IdentityHashMap<ObjectEventManager, Integer> additionalEvents) { }

	/** The resources of a document are part of it: their notifications wait for the commit like its own. */
	private Collection<AdditionalObjectEventManager> withResourcePool(Collection<AdditionalObjectEventManager> requestedManagers) {
		ResourcePool pool = resourcePool;
		if (pool == null) return requestedManagers;
		for (AdditionalObjectEventManager participant : additionalEventManagers)
			if (participant.revisionOwner() == pool) return requestedManagers;
		for (AdditionalObjectEventManager participant : requestedManagers)
			if (participant.revisionOwner() == pool) return requestedManagers;
		List<AdditionalObjectEventManager> managers = new ArrayList<>(requestedManagers);
		managers.add(new AdditionalObjectEventManager(pool.getObjectEventManager(), pool, this, List.of()));
		return managers;
	}

	private AtomicEventCheckpoint atomicEventCheckpoint(Collection<AdditionalObjectEventManager> requestedManagers) {
		java.util.IdentityHashMap<ObjectEventManager, Integer> additional = new java.util.IdentityHashMap<>();
		for (AdditionalObjectEventManager participant : additionalEventManagers)
			additional.put(participant.manager(), participant.manager().pendingEventCount());
		for (AdditionalObjectEventManager participant : requestedManagers)
			additional.putIfAbsent(participant.manager(), participant.manager().pendingEventCount());
		return new AtomicEventCheckpoint(objectEventManager.pendingEventCount(),
			scheduleEventManager.pendingEventCount(), additional);
	}

	/**
	 * Releases a command whose batch setup failed before its operation ran.  The
	 * process-wide mutation barrier must never stay held, or every later model
	 * access waits forever (issue #946).
	 */
	private void abandonModelCommandStart(ProjectMutationState.Scope mutation, int depthBeforeBatch,
			Throwable failure) {
		try {
			boolean batchStarted;
			synchronized (this) {
				batchStarted = eventBatchDepth > depthBeforeBatch;
			}
			if (batchStarted) endEventBatch(false);
		} catch (Throwable cleanupFailure) {
			if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
		} finally {
			try { mutation.close(); }
			catch (Throwable cleanupFailure) {
				if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
			}
		}
	}

	private void rollbackAtomicModelCommand(ProjectMutationState.Scope mutation,
			AtomicEventCheckpoint checkpoint, Throwable failure) {
		try {
			objectEventManager.discardPendingEventsAfter(checkpoint.objectEvents());
			scheduleEventManager.discardPendingEventsAfter(checkpoint.scheduleEvents());
			for (var entry : checkpoint.additionalEvents().entrySet())
				entry.getKey().discardPendingEventsAfter(entry.getValue());
			synchronized (this) {
				if (undoBatchActivation != null && !undoBatchCheckpoints.isEmpty())
					undoController.getEditSupport().discardSince(undoBatchActivation.group(),
						undoBatchCheckpoints.getLast());
			}
			endEventBatch(true);
		} catch (Throwable cleanupFailure) {
			if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
		} finally {
			try { mutation.close(); }
			catch (Throwable cleanupFailure) {
				if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
			}
		}
	}

	public record AdditionalObjectEventManager(ObjectEventManager manager, ResourcePool revisionOwner, Object source,
			List<?> refreshObjects) {
		public AdditionalObjectEventManager {
			java.util.Objects.requireNonNull(manager, "manager");
			java.util.Objects.requireNonNull(revisionOwner, "revisionOwner");
			java.util.Objects.requireNonNull(source, "source");
			if (manager != revisionOwner.getObjectEventManager())
				throw new IllegalArgumentException("The event manager must belong to its revision owner");
			refreshObjects = List.copyOf(refreshObjects);
		}
	}

	/** A calculation or notification outside every edit stopped: the views still need the dates it did change. */
	private void publishInterruptedPass(ProjectMutationState.Scope mutation, AtomicEventCheckpoint checkpoint, int initialPendingEvents,
			Throwable failure, Task.IndependentAssignmentDirtyCheckpoint ownDirty) {
		if (pendingEventCount() <= initialPendingEvents) {
			rollbackAtomicModelCommand(mutation, checkpoint, failure); // what an enclosing command announced stays
			return;
		}
		try {
			PendingEventBatch pending = commitEventBatch(mutation, true);
			if (ownDirty != null) ownDirty.markApplied();
			publishEventBatch(pending);
		} catch (Throwable cleanupFailure) {
			if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
		}
	}

	@FunctionalInterface
	public interface ModelMutation {
		boolean apply(Runnable markApplied);
	}

	@FunctionalInterface
	public interface ModelCommand<T, E extends Exception> {
		T apply(Runnable markApplied) throws E;
	}

	public NodeModel getTaskModel() {
		if (taskModel == null)
			taskModel=NodeModelFactory.createTaskModel(this);
		return taskModel;
	}

	public NodeModel getResourceModel() {
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			if (resourceModel != resourcePool.getResourceOutline())
				resourceModel = NodeModelFactory.createResourceModel(this);
			return resourceModel;
		});
	}


	private Project(boolean local) {
		this(local, null, null);
	}

	private Project(boolean local, CalendarOption.NewProjectDefaults newDefaults, DurationDefaults importedDefaults) {
		super();
		initSubprojectHandler();
		hasKey =new HasKeyImpl(local,this);
		setWorkCalendar(CalendarService.getInstance().getDefaultInstance());

		if (importedDefaults != null) {
			// Future File > New settings do not become part of an existing project's file data.
			restoreImportedDurationDefaults(importedDefaults);
			start = calendarOption.makeValidStart(DateTime.midnightToday(), true);
		} else if (newDefaults == null) {
			// The new document starts at its own default time, not at that of the active document.
			calendarOption = CalendarOption.getDefaultInstance().copy();
			start = calendarOption.makeValidStart(DateTime.midnightToday(), true);
			durationDefaults = DurationDefaults.from(calendarOption, ScheduleOption.getInstance());
		} else {
			start = newDefaults.applyClock(DateTime.midnightToday(), true);
			calendarOption = newDefaults.calendar();
			durationDefaults = newDefaults.durationDefaults();
			defaultStartTime = newDefaults.startTime();
			defaultFinishTime = newDefaults.finishTime();
		}
		start = getEffectiveWorkCalendar().adjustInsideCalendar(start,false);
		end = start;
	}


	private Project(ResourcePool resourcePool, DataFactoryUndoController undo,
			CalendarOption.NewProjectDefaults newDefaults, DurationDefaults importedDefaults) {
		this(resourcePool.isLocal(), newDefaults, importedDefaults);
		this.resourcePool = resourcePool;
		undoController=undo;
	}

	public void dispose() {
		logger.fine("disposing project " + this);
		DocumentAdmission.discard(this);
		synchronized (this) {
			transientDocumentState = null;
			documentContent = null;
		}
	}
	public static Project getDummy() {
		if (dummy == null)
			dummy = new Project(true);
		return dummy;
	}

	public static Project createProject(ResourcePool resourcePool,DataFactoryUndoController undo) {
		return createProject(resourcePool, undo, null);
	}

	static Project createProject(ResourcePool resourcePool, DataFactoryUndoController undo,
			CalendarOption.NewProjectDefaults newDefaults) {
		Project project = initializeProject(new Project(resourcePool, undo, newDefaults, null), undo);
		project.recordNativeScheduleInput(project.getStart());
		return project;
	}

	/** True only for an application-created model or a native document declaring an input. */
	private transient Long nativeScheduleInput;

	/** Native provenance for a date-only input ending at exact exclusive midnight. */
	public record CivilFinishDay(java.time.LocalDate day, java.time.ZoneId zone, long anchor) {
		public CivilFinishDay {
			java.util.Objects.requireNonNull(day);
			java.util.Objects.requireNonNull(zone);
			if (day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() != anchor)
				throw new IllegalArgumentException("Finish anchor is not the next civil midnight");
		}
	}

	/** Date payload retaining native provenance through the usual field undo history. */
	public static final class FinishFieldValue extends java.util.Date {
		@java.io.Serial
		private static final long serialVersionUID = 1L;

		private final transient CivilFinishDay civilDay;
		public FinishFieldValue(long anchor, CivilFinishDay civilDay) {
			super(anchor);
			this.civilDay = civilDay;
		}
		public CivilFinishDay civilDay() { return civilDay; }

		/** Keep the historical Date representation; the civil marker is an in-process edit receipt. */
		@java.io.Serial
		private Object writeReplace() { return new java.util.Date(getTime()); }
	}

	private transient CivilFinishDay civilFinishDay;

	public CivilFinishDay getCivilFinishDay() {
		CivilFinishDay marker = civilFinishDay;
		return marker != null && !isForward() && getFinishDate() == marker.anchor() ? marker : null;
	}

	/** Restore optional native provenance only for the same backward scheduling anchor. */
	public void restoreCivilFinishDay(CivilFinishDay value) {
		civilFinishDay = value != null && !isForward() && getFinishDate() == value.anchor() ? value : null;
	}
	public Long getNativeScheduleInput() { return nativeScheduleInput; }
	public void recordNativeScheduleInput(long input) { nativeScheduleInput = input; }

	/** Initializes file-backed projects from file defaults, rather than the desktop's New Project template. */
	public static Project createImportedProject(ResourcePool resourcePool, DataFactoryUndoController undo,
			DurationDefaults importedDefaults) {
		return initializeProject(new Project(resourcePool, undo, null,
			java.util.Objects.requireNonNull(importedDefaults)), undo);
	}

	private static Project initializeProject(Project project, DataFactoryUndoController undo) {
		project.initializeProject();
		project.setUndoController(undo); //undo not properly initialized in new Project(resourcePool,undo)
		return project;
	}

	public void initializeOutlines(){
		bindAssignmentOutlines();
		initializeDefaultOutline();
	}

	private void bindAssignmentOutlines() {
		int count=Settings.numHierarchies();
		for (int i=0;i<count;i++){
			NodeModel model=(NodeModel) taskOutlines.getOutline(i);
			if (model==null) continue;
			if (model instanceof AssignmentNodeModel assignmentModel){
				assignmentModel.setContainsLeftObjects(true);
				assignmentModel.setDocument(this);
			}
			model.setUndoController(undoController);
		}
	}

	public void disconnectOutlines(){
		int count=Settings.numHierarchies();
		for (int i=0;i<count;i++){
			NodeModel model=(NodeModel) taskOutlines.getOutline(i);
			if (model instanceof AssignmentNodeModel assignmentModel){
				assignmentModel.setDocument(null); //remove ObjectListener
			}
		}
		disconnectDefaultOutline();
	}


	public long getStartConstraint() {
		long result;
	    long constraint = getReferringSubprojectTaskDependencyDate();
	   	if (constraint > getStart())
	   		result = getEffectiveWorkCalendar().adjustInsideCalendar(constraint,false);
	   	else
	   		result = getStart();
	   	return result;
	}

	public void initialize(final boolean subproject,boolean updateDistribution) {
	    initialized = true;
	    repairTasks();
	    if (!subproject)
	    	schedulingAlgorithm.initialize(this);
	    if (getStart() == 0L) {
	    	logger.fine("no start so using earliest");
        UiDispatch.invokeLater(() -> {
            recalculate();
            setStart(getEarliestStartingTaskOrStart());
        });
	    }
	    initializeDefaultOutline();
	    if (TimesheetOption.getInstance().isAutomaticallyIntegrateTimecardData())
	    	applyTimesheet(TimesheetOption.getInstance().getTimesheetFieldArray());
	    setAllTasksAsUnchangedFromPersisted(false);

	    if (updateDistribution) updateDistributionMap();
	}

/**
 * This will set the start and end date of a project to the earliest starting task and the latest finishing
 * Its purpose is for use in handling subprojects, when we'd like the subproject's external constraints to determine its start and end, and also
 * have it the subproject show up with correct start and end dates when shown upopened in another project
 *
 */
	void setEarliestAndLatestDatesFromSchedule() {
		long s = Long.MAX_VALUE;
		long e = 0;
		for (Task t : tasks) {
			if (t.isExternal() || t.getOwningProject() != this)
				continue;
			s = Math.min(s,t.getStart());
			e = Math.max(e,t.getEnd());
		}
		if (s != Long.MAX_VALUE)
			earliestStartingTask = s;
		else
			earliestStartingTask = getStart();

		if (e != 0 )
			latestFinishingTask = e;
		else
			latestFinishingTask = getEnd();
	}





	public void initializeProject(){
		setSchedulingAlgorithm(new CriticalPath(this));
		initializeOutlines();

	}

	public void disconnect(){
	    disconnectOutlines();
	    removeObjectListener(getSchedulingAlgorithm());
	    schedulingAlgorithm = null; // help with gc
	}


	private void initializeDefaultOutline() {
		taskOutlines.getDefaultOutline().getHierarchy().addHierarchyListener(this);
	}
	private void disconnectDefaultOutline() {
		taskOutlines.getDefaultOutline().getHierarchy().removeHierarchyListener(this);
	}


	public NormalTask newNormalTaskInstance() {
		return newNormalTaskInstance(true);
	}

	public void initializeId(Task task) {
		taskLifecycleFacade.initializeId(task);
	}


	public NormalTask newNormalTaskInstance(boolean userCreated) {
		return taskLifecycleFacade.newNormalTaskInstance(userCreated);
	}


	public void setLocalParent(Task child, Task parent) {
		Node childNode = getTaskModel().search(child);
		Node parentNode = parent == null ? null : getTaskModel().search(parent);
		setLocalParent(childNode,parentNode);
	}

	public void setLocalParent(Node childNode, Node parentNode) {
		Task child = (Task) childNode.getImpl();
		Task parent = (Task) (parentNode == null ? null : parentNode.getImpl());
		if (child.getWbsParentTask() == parent)
			return;
		ArrayList<Node> temp = new ArrayList<>(1);
		temp.add(childNode);
		int position = parentNode == null ? getTaskModel().getChildren(null).size() : parentNode.getChildCount();
		getTaskModel().relocate(temp, parentNode, position, NodeModel.NORMAL);
		setDefaultRelationship(parentNode,childNode);
	}

	public Node createLocalTaskNode(Node parentNode) {
		return createLocalTaskNode(parentNode, true);
	}

	public Node createLocalTaskNode(Node parentNode, boolean userCreated) {
		if (!userCreated || !canPublishUnbatched()) return createLocalTaskNodeInBatch(parentNode, userCreated);
		Node[] created = new Node[1];
		runModelMutation(markApplied -> {
			created[0] = createLocalTaskNodeInBatch(parentNode, true);
			return true;
		});
		return created[0];
	}

	private Node createLocalTaskNodeInBatch(Node parentNode, boolean userCreated) {
		NormalTask task=new NormalTask(this);
		Node childNode = NodeFactory.getInstance().createNode(task); // get a node for this task
		connectTask(task);
		if (userCreated && newTasksManual && !Environment.isImporting())
			task.setManuallyScheduledWithoutRecalculation(true); // "New tasks created" (#1841)
		addToDefaultOutline(parentNode,childNode);
		getSchedulingAlgorithm().addObject(task);
		return childNode;
	}


	/**
	 * Used when creating a task on spreadsheet that may not be valid
	 * @return
	 */
	public NormalTask newStandaloneNormalTaskInstance() {
		return taskLifecycleFacade.newStandaloneNormalTaskInstance();
	}
	public NormalTask createScriptedTask() {
		return taskLifecycleFacade.createScriptedTask();
	}

   public void connectTask(Task task) {
	   taskLifecycleFacade.connectTask(task);
	}


	/**
	 * @return Returns the statusDate.
	 */
	public long getStatusDate() {
		if (statusDate == 0) // if date not set, then use last instant of this day incude all of today
			return workCalendar.adjustInsideCalendar(DateTime.midnightTomorrow() -1,true);

		return statusDate;
	}

	public boolean isStatusDateSet() {
		return statusDate != 0;
	}

	/** Project-level Gantt progress-line display options, persisted by MPO sidecar settings. */
	public ProgressLineSettings getProgressLineSettings() {
		return progressLineSettings;
	}

	public void setProgressLineSettings(ProgressLineSettings settings) {
		progressLineSettings = settings;
	}

	/** Per-category sheet text styles, persisted by MPO sidecar (not POD). Returns a detached copy. */
	public SheetTextStyles getSheetTextStyles() {
		if (sheetTextStyles == null)
			sheetTextStyles = SheetTextStyles.empty();
		return sheetTextStyles.copy();
	}

	/** Replaces sheet text styles; callers must set a changed copy to mark the project dirty. */
	public void setSheetTextStyles(SheetTextStyles styles) {
		SheetTextStyles replacement = SheetTextStyles.copyOf(styles);
		if (replacement.equals(getSheetTextStyles()))
			return;
		this.sheetTextStyles = replacement;
		setDirty(true);
	}

	/** Clears an explicitly configured status date (used by undo). */
	public void clearStatusDate() {
		this.statusDate = 0L;
	}

	/**
	 * @param statusDate The statusDate to set.
	 */
	public void setStatusDate(long statusDate) {
		statusDate = DateTime.midnightNextDay(statusDate) -1; // last instant of today
		statusDate = workCalendar.adjustInsideCalendar(statusDate, true);
		this.statusDate = statusDate;
	}

	/**
	 * Restores an already-normalized status date from persisted project state.
	 * Unlike {@link #setStatusDate(long)}, this preserves the exact stored instant
	 * instead of reapplying day and work-calendar normalization.
	 *
	 * @param persistedStatusDate the persisted status date, or zero when unset
	 * @throws IllegalArgumentException if the value is negative or outside the supported date range
	 */
	public void restoreStatusDate(long persistedStatusDate) {
		validatePersistedStatusDate(persistedStatusDate);
		this.statusDate = persistedStatusDate;
	}

	/** Validates a persisted status date without requiring a project instance. */
	public static void validatePersistedStatusDate(long persistedStatusDate) {
		if (persistedStatusDate < 0L)
			throw new IllegalArgumentException("Persisted status date cannot be negative");
		if (persistedStatusDate > 0L) {
			long lastSupportedInstant = DateTime.midnightNextDay(DateTime.getMaxDate().getTime()) - 1L;
			if (persistedStatusDate > lastSupportedInstant)
				throw new IllegalArgumentException("Persisted status date is outside the supported date range");
		}
	}
	


	public final int getPriority() {
		return priority;
	}
	public final void setPriority(int priority) {
		this.priority = HasPriority.clampPriority(priority);
	}
	public void add(Task task) {
		tasks.add(task);
	}
	/**
	 * @return Returns the tasks.
	 */
	public LinkedList<Task> getTasks() {
		return tasks;
	}
	public List<Task> getTaskList() {
		return tasks;
	}

	/**
	 * @return Returns the resourcePool.
	 */
	public ResourcePool getResourcePool() {
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> resourcePool);
	}
    public void setResourcePool(ResourcePool resourcePool) {
        com.microproject.transaction.ProjectMutationState.coordinated(() -> this.resourcePool = resourcePool);
    }

	/** Publishes a committed resource-pool binding change, never an intermediate assignment. */
	public void publishResourcePoolBindingChange(ResourcePool previous, ResourcePool expected) {
		if (previous == expected) return;
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			// Only the original pool's exact history owner may retire its detached
			// resource edits. Capture before publication so a subsequent edit is never
			// removed, and let rollback withdraw the receipt with the event.
			if (previous != null && undoController != null && undoController.getDataFactory() == this
					&& previous.getUndoController() == undoController)
				com.microproject.transaction.ProjectMutationState.publishAfterAllScopes(
					undoController.prepareDetachedResourceHistoryRetirement(previous));
			com.microproject.transaction.ProjectMutationState.publishAfterAllScopes(() -> {
				if (getResourcePool() != expected) return;
				ProjectEvent event = new ProjectEvent(this, ProjectEvent.Kind.RESOURCE_POOL_CHANGED, this, previous);
				for (ProjectListener listener : projectListenerList) listener.resourcePoolChanged(event);
			});
		});
	}

	/** Shared-pool metadata snapshot used only while atomically resolving a stored pool reference. */
	public SharedPoolState captureSharedPoolState() {
		return new SharedPoolState(resourcePool, sharedResourcePoolFile, sharedResourcePoolProjectId,
			sharedResourcePoolUnresolved, resourcePoolTakesPrecedence);
	}
	public void restoreSharedPoolState(SharedPoolState state) {
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			resourcePool = state.resourcePool();
			sharedResourcePoolFile = state.file();
			sharedResourcePoolProjectId = state.projectId();
			sharedResourcePoolUnresolved = state.unresolved();
			resourcePoolTakesPrecedence = state.poolTakesPrecedence();
		});
	}
	public record SharedPoolState(ResourcePool resourcePool, String file, long projectId, boolean unresolved,
		boolean poolTakesPrecedence) { }

	public String getSharedResourcePoolFile() {
		return sharedResourcePoolFile;
	}

	public void setSharedResourcePoolFile(String sharedResourcePoolFile) {
		this.sharedResourcePoolFile = sharedResourcePoolFile;
		this.sharedResourcePoolUnresolved = sharedResourcePoolFile != null && !sharedResourcePoolFile.isBlank();
	}
	public long getSharedResourcePoolProjectId() { return sharedResourcePoolProjectId; }
	public void setSharedResourcePoolProjectId(long sharedResourcePoolProjectId) {
		this.sharedResourcePoolProjectId = sharedResourcePoolProjectId;
	}

	public boolean isSharedResourcePoolUnresolved() {
		return sharedResourcePoolUnresolved;
	}

	public void setSharedResourcePoolUnresolved(boolean unresolved) {
		this.sharedResourcePoolUnresolved = unresolved;
	}

	public boolean isResourcePoolTakesPrecedence() {
		return resourcePoolTakesPrecedence;
	}

	public void setResourcePoolTakesPrecedence(boolean resourcePoolTakesPrecedence) {
		this.resourcePoolTakesPrecedence = resourcePoolTakesPrecedence;
	}

	public void accept(NodeVisitor visitor) {
		visitor.accept(this);
	}

	public Class<?> getType() throws NodeException {
		return getClass();
	}

	public boolean isVirtual() {
		return false;
	}

	public void setVirtual(boolean virtual) {
	}

	private transient OutlineCollection taskOutlines = new OutlineCollectionImpl(Settings.numHierarchies(),this);

	public NodeModel getTaskOutline() {
		return (NodeModel) taskOutlines.getOutline();
	}
	public NodeModel getTaskOutline(int outlineNumber) {
		return (NodeModel) taskOutlines.getOutline(outlineNumber);
	}

	public void addToDefaultOutline(Node parentNode, Node childNode) {
		taskOutlines.addToDefaultOutline(parentNode,childNode);
		if (parentNode == null)
			return;
		setDefaultRelationship(parentNode,childNode);
	}
	public void addToDefaultOutline(Node parentNode, Node childNode, int position,boolean event) {
		taskOutlines.addToDefaultOutline(parentNode,childNode,position,event);
		if (parentNode == null||childNode.isVoid())
			return;
		setDefaultRelationship(parentNode,childNode);
	}
	public OutlineCollection getTaskOutlines() {
		return taskOutlines;
	}
	private void setDefaultRelationship(Node parentNode, Node childNode) {
		Task childTask = (Task)childNode.getImpl();
		if (parentNode == null) {
			childTask.setWbsParent(null);
		} else {
			Task parentTask = (Task)parentNode.getImpl();
			childTask.setWbsParent(parentTask);
			if (parentTask != null)
				parentTask.setWbsChildrenNodes(taskOutlines.getDefaultOutline().getHierarchy().getChildren(parentNode));
		}
	}

	public long getStart() {
		return start;
	}

	public long getEnd() {
		return end;
	}
	/**
	 * @return
	 */
	public long getDuration() {
		return getEffectiveWorkCalendar().compare(end,start,false);
	}


	WorkCalendar workCalendar = null;
	/**
	 * @return
	 */
	public WorkCalendar getWorkCalendar() {
		return workCalendar;
	}

	/**
	 * @param workCalendar
	 */
	public void setWorkCalendar(WorkCalendar workCalendar) {
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			if (this.workCalendar != null)
				((WorkingCalendar)this.workCalendar).removeObjectUsing(this);
			this.workCalendar = workCalendar;
			((WorkingCalendar)this.workCalendar).addObjectUsing(this);
		});
	}

	public WorkCalendar getEffectiveWorkCalendar() {
		return workCalendar;
	}

	public HasCalendar getHasCalendar() {
		return this;
	}
	/**
	 * @param end
	 */
	public void setEnd(long end) {
		scheduleFacade.setEnd(end);
	}
	public void setEnd(long end, FieldContext fieldContext) {
		if (FieldContext.isTaskSheetUpdate(fieldContext)) {
			TaskSheetScheduleWorkflow.applyProjectFinish(this, end);
			return;
		}
		setEnd(end);
	}
	/**
	 * @param start
	 */
	public void setStart(long start) {
		scheduleFacade.setStart(start);
	}
	public void setStart(long start, FieldContext fieldContext) {
		if (FieldContext.isTaskSheetUpdate(fieldContext)) {
			TaskSheetScheduleWorkflow.applyProjectStart(this, start);
			return;
		}
		setStart(start);
	}



	/**
	 * Quick function to find a task by id.  Should probably replaced with hash table
	 * @param idObject
	 * @param project
	 * @return
	 */
	public static Task findTaskById(Object idObject, Collection<?> taskList) {
		return findTaskById(taskList, ((Number)idObject).intValue());
	}
	public Task findByUniqueId(long id) {
		return findTaskByUniqueId(getTaskOutlineIterator(), id);
	}

	private static Task findTaskById(Collection<?> taskList, int id) {
		for (Object taskObject : taskList) {
			Task task = (Task) taskObject;
			if (task.getId() == id) {
				return task;
			}
		}
		return null;
	}

	private static Task findTaskByUniqueId(Iterator<Task> tasks, long id) {
		while (tasks.hasNext()) {
			Task task = tasks.next();
			if (task.getUniqueId() == id) {
				return task;
			}
		}
		return null;
	}
	/**
	 * @return Returns the initialized.
	 */
	public boolean isInitialized() {
		return initialized;
	}
	/**
	 * @return Returns the manager.
	 */
	public String getManager() {
		return manager;
	}
	/**
	 * @param manager The manager to set.
	 */
	public void setManager(String manager) {
		this.manager = manager;
	}
	/**
	 * @return Returns the notes.
	 */
	public String getNotes() {
		return notes;
	}
	/**
	 * @param notes The notes to set.
	 */
	public void setNotes(String notes) {
		this.notes = notes;
	}
	/**
	 * @return
	 */
	public Date getCreated() {
		return created;
	}
	public synchronized String getDocumentId() {
		if (documentId == null || documentId.isBlank())
			documentId = java.util.UUID.randomUUID().toString();
		return documentId;
	}
	public synchronized void setDocumentId(String documentId) {
		if (documentId == null || documentId.isBlank()) {
			this.documentId = java.util.UUID.randomUUID().toString();
			return;
		}
		this.documentId = java.util.UUID.fromString(documentId).toString();
	}
	/**
	 * @return
	 */
	public long getId() {
		return identityFacade.getId();
	}
	/**
	 * @return
	 */
	public String getName() {
		return identityFacade.getName();
	}
	/**
	 * @return
	 */
	public long getUniqueId() {
		return identityFacade.getUniqueId();
	}
	/**
	 * @param created
	 */
	public void setCreated(Date created) {
		this.created = created;
		identityFacade.setCreated(created);
	}
	/**
	 * @param id
	 */
	public void setId(long id) {
		identityFacade.setId(id);
	}

	/**
	 * @param name
	 */
	public void setName(String name) {
		if (name == null || name.length() == 0)
			return;
		String oldName=getName();
		identityFacade.setName(name);
		if ((oldName==null&&name!=null)||(!oldName.equals(name))) fireNameChanged(this, oldName);
		if (getWorkCalendar() == null)
			logger.warning("error work calendar is null on project");
	}

	@CommandState protected transient CopyOnWriteArrayList<ProjectListener> projectListenerList = new CopyOnWriteArrayList<>();

	public void addProjectListener(ProjectListener l) {
		if (l != null)
			projectListenerList.add(l);
	}
	public void removeProjectListener(ProjectListener l) {
		if (l != null)
			projectListenerList.remove(l);
	}
	public ProjectListener[] getProjectListeners() {
		List<ProjectListener> listeners = new ArrayList<>(projectListenerList);
		Collections.reverse(listeners);
		return listeners.toArray(ProjectListener[]::new);
	}
	public EventListener[] getProjectListeners(Class<? extends EventListener> listenerType) {
		Objects.requireNonNull(listenerType, "listenerType");
		if (listenerType == ProjectListener.class)
			return getProjectListeners();
		return (EventListener[]) java.lang.reflect.Array.newInstance(listenerType, 0);
	}

 	protected void fireNameChanged(Object source,String oldName) {
		ProjectEvent e = null;
		for (ProjectListener listener : projectListenerList) {
			if (e == null) {
				e = new ProjectEvent(source, ProjectEvent.Kind.NAME_CHANGED, this, oldName);
			}
			listener.nameChanged(e);
		}
	}
 	protected void fireGroupDirtyChanged(Object source,boolean oldName) {
		ProjectEvent e = null;
		for (ProjectListener listener : projectListenerList) {
			if (e == null) {
				e = new ProjectEvent(source, ProjectEvent.Kind.GROUP_DIRTY_CHANGED, this, oldName);
			}
			listener.groupDirtyChanged(e);
		}
	}




	/**
	 * @param id
	 */
	public void setUniqueId(long id) {
		identityFacade.setUniqueId(id);
	}

	public Object createUnvalidatedObject(NodeModel nodeModel, Object parent) {
		return taskLifecycleFacade.createUnvalidatedObject(nodeModel, parent);
	}
	public void addUnvalidatedObject(Object object, NodeModel nodeModel, Object parent) {
		taskLifecycleFacade.addUnvalidatedObject(object, nodeModel, parent);

	}
	public NodeModelDataFactory getFactoryToUseForChildOfParent(Object parent) {
		if (!(parent instanceof Task task))
			return this;
		return task.getEnclosingProject();
	}
	public void validateObject(Object newlyCreated, NodeModel nodeModel, Object eventSource, Object hierarchyInfo,boolean isNew) {
		taskLifecycleFacade.validateObject(newlyCreated, nodeModel, eventSource, hierarchyInfo, isNew);

	}
	public void updateScheduling(Object source,Object newlyCreated,int type){
		ObjectEvent evt = ObjectEvent.getInstance(source,newlyCreated,type,null);
		getSchedulingAlgorithm().objectChanged(evt);
	}
	public void updateScheduling(Object source,Object newlyCreated,int type,Field field){
		ObjectEvent evt = ObjectEvent.getInstance(source,newlyCreated,type,null);
		evt.setField(field);
		getSchedulingAlgorithm().objectChanged(evt);
	}
	public void remove(Object toRemove, NodeModel nodeModel,boolean deep,boolean undo,boolean cleanDependencies){
		if (toRemove instanceof Task task) removeGanttDrawingsForTask(task, undo);
		taskLifecycleFacade.remove(toRemove, nodeModel, deep, undo, cleanDependencies);
	}

	/** Drawings anchored to a deleted task go with it, inside the same undoable user operation. */
	private void removeGanttDrawingsForTask(Task task, boolean undo) {
		GanttDrawings ganttDrawings = findTransientDocumentState(GanttDrawings.class);
		if (ganttDrawings == null) return;
		if (undo) ganttDrawings.removeForTask(this, task.getUniqueId());
		else ganttDrawings.removeForTaskSilently(task.getUniqueId());
	}

	/** The project's Gantt drawings, created on first use. */
	public GanttDrawings getGanttDrawings() {
		return getOrCreateTransientDocumentState(GanttDrawings.class, GanttDrawings::new);
	}

	/** The project's Gantt drawings when the document has any. */
	public GanttDrawings findGanttDrawings() {
		return findTransientDocumentState(GanttDrawings.class);
	}

	private transient boolean workBoardUnreadable;

	public boolean isWorkBoardUnreadable() {
		return workBoardUnreadable;
	}

	/** Restore the optional board without creating an edit. Only a missing entry permits a fresh board. */
	public void restoreWorkBoardData(WorkBoardData data, boolean entryPresent) {
		requireReadableWorkBoard();
		removeTransientDocumentState(WorkBoardData.class);
		workBoardUnreadable = entryPresent && data == null;
		if (data != null) getOrCreateTransientDocumentState(WorkBoardData.class, () -> data);
	}

	private void requireReadableWorkBoard() {
		if (workBoardUnreadable) throw new IllegalStateException("Cannot edit an unreadable work board");
	}

	/** The project's daily-management data, empty until first use. */
	public WorkBoardData getWorkBoardData() {
		requireReadableWorkBoard();
		WorkBoardData current = findTransientDocumentState(WorkBoardData.class);
		if (current != null) return current;
		return getOrCreateTransientDocumentState(WorkBoardData.class,
				() -> WorkBoardData.empty(getUniqueId()));
	}

	/** The project's daily-management data when the document has any. */
	public WorkBoardData findWorkBoardData() {
		return findTransientDocumentState(WorkBoardData.class);
	}

	/** Replaces the project's daily-management data; null removes it. Only a real change needs saving.
	 * The data of another project is refused: its task and person IDs mean something else here. */
	public void setWorkBoardData(WorkBoardData data) {
		requireReadableWorkBoard();
		WorkBoardData empty = WorkBoardData.empty(getUniqueId());
		WorkBoardData current = findWorkBoardData();
		if (data != null && data.projectId() != 0L && !isKnownByUniqueId(data.projectId())
				&& (current == null || current.projectId() != data.projectId()))
			throw new IllegalArgumentException("The work board belongs to another project");
		if ((current == null ? empty : current.withProjectId(getUniqueId()))
				.equals(data == null ? empty : data.withProjectId(getUniqueId()))) return;
		removeTransientDocumentState(WorkBoardData.class);
		if (data != null) getOrCreateTransientDocumentState(WorkBoardData.class, () -> data);
		setGroupDirty(true);
	}

	public void removeExternal(Task toRemove) {
		tasks.remove(toRemove);
		taskOutlines.removeFromAll(toRemove,null); // update all node models except the one passed in
		objectEventManager.fireDeleteEvent(this,toRemove);
	}

	/** Removes an external placeholder and returns a rollback action for an enclosing open-time transaction. */
	public Runnable removeExternalForResolution(Task toRemove) {
		int taskIndex = tasks.indexOf(toRemove);
		List<ExternalOutlineEntry> outlineEntries = new ArrayList<>();
		for (NodeModel model : ((OutlineCollectionImpl) taskOutlines).getOutlines()) {
			if (model == null) continue;
			Node node = model.search(toRemove);
			if (node == null) continue;
			Node parent = model.getParent(node);
			int position = parent == null ? -1 : parent.getIndex(node);
			outlineEntries.add(new ExternalOutlineEntry(model, node, parent, position));
		}
		Runnable rollback = () -> {
			if (taskIndex >= 0 && !tasks.contains(toRemove))
				tasks.add(Math.min(taskIndex, tasks.size()), toRemove);
			for (ExternalOutlineEntry entry : outlineEntries) {
				if (entry.model().search(toRemove) == null)
					entry.model().add(entry.parent(), entry.node(), entry.position(), NodeModel.SILENT);
			}
		};
		try {
			removeExternal(toRemove);
		} catch (RuntimeException | Error failure) {
			try { rollback.run(); }
			catch (RuntimeException | Error rollbackFailure) { failure.addSuppressed(rollbackFailure); }
			throw failure;
		}
		return rollback;
	}

	private record ExternalOutlineEntry(NodeModel model, Node node, Node parent, int position) { }



	public ReversibleModelChange saveCurrentToSnapshot(Object snapshotId, boolean entireProject, List<?> selection) {
		return saveCurrentToSnapshot(snapshotId, entireProject, selection, BaselineRollupOptions.NONE);
	}

	/** Saves selected task baselines and, when requested, recomputes affected summary baselines. */
	public ReversibleModelChange saveCurrentToSnapshot(Object snapshotId, boolean entireProject,
		List<?> selection, BaselineRollupOptions rollupOptions) {
		BaselineRollupOptions options = rollupOptions == null ? BaselineRollupOptions.NONE : rollupOptions;
		BaselineMutationScope scope = resolveBaselineMutationScope(snapshotId, entireProject, selection, options);
		List<NormalTask> selectedTasks = scope.selectedTasks();
		List<NormalTask> affectedTasks = scope.affectedTasks();
		SnapshotState before = captureSnapshotState(snapshotId, false, affectedTasks);
		boolean rollsUp = !entireProject && isBaselineSlot(snapshotId)
			&& (options.toSummaryTasks() || options.fromSubtasks());
		List<PreparedBaselineRollup> preparedRollups = List.of();
		Map<NormalTask, TaskSnapshot> selectedSnapshots = Map.of();
		if (rollsUp) {
			selectedSnapshots = prepareSelectedBaselineSnapshots(selectedTasks);
			preparedRollups = prepareBaselineRollups(snapshotId, selectedTasks, scope.rollupSummaries(), selectedSnapshots);
		}
		Map<NormalTask, TaskSnapshot> stagedSelectedSnapshots = selectedSnapshots;
		List<PreparedBaselineRollup> stagedRollups = preparedRollups;
		Map<NormalTask, Boolean> dirtyBefore = new java.util.IdentityHashMap<>();
		for (NormalTask task : affectedTasks) dirtyBefore.put(task, task.isDirty());
		return runAtomicModelCommand(markApplied -> {
			markApplied.run();
			try {
				if (entireProject) selectedTasks.forEach(new SnapshottableImpl.SaveCurrentToSnapshotClosure(snapshotId));
				else if (rollsUp) {
					for (NormalTask task : selectedTasks) {
						task.setSnapshot(snapshotId, stagedSelectedSnapshots.get(task));
						task.markTaskAsNeedingRecalculation();
						task.setDirty(true);
					}
					for (PreparedBaselineRollup prepared : stagedRollups) {
						prepared.summary().setSnapshot(snapshotId, prepared.snapshot());
						for (Assignment assignment : prepared.assignments())
							prepared.snapshot().addBaselineRollupAssignment(prepared.summary(),
								((Integer) snapshotId).intValue(), assignment);
						prepared.summary().markTaskAsNeedingRecalculation();
						prepared.summary().setDirty(true);
					}
				} else selection.iterator().forEachRemaining(new SnapshottableImpl.SaveCurrentToSnapshotClosure(snapshotId));
				// Summary snapshots changed by roll-up must be included in the redo state too.
				SnapshotState after = entireProject || !affectedTasks.isEmpty()
					? captureSnapshotState(snapshotId, false, new ArrayList<>(affectedTasks))
					: captureSnapshotState(snapshotId, entireProject, selection);
				fireCurrentBaselineRowState(snapshotId);
				return ReversibleModelChange.changed(
					() -> restoreSnapshotState(snapshotId, before),
					() -> restoreSnapshotState(snapshotId, after));
			} catch (RuntimeException | Error failure) {
				try {
					restoreSnapshotState(snapshotId, before);
					dirtyBefore.forEach(NormalTask::setDirty);
				} catch (RuntimeException | Error rollbackFailure) {
					if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
				}
				throw failure;
			}
		}, ReversibleModelChange::hasChanged, change -> change);
	}

	private BaselineMutationScope resolveBaselineMutationScope(Object snapshotId, boolean entireProject,
		Collection<?> selection, BaselineRollupOptions options) {
		List<NormalTask> selectedTasks = snapshotTasks(snapshotId, entireProject, selection);
		LinkedHashSet<NormalTask> selectedSummaries = new LinkedHashSet<>();
		LinkedHashSet<NormalTask> ancestorSummaries = new LinkedHashSet<>();
		if (!entireProject && isBaselineSlot(snapshotId)
				&& (options.toSummaryTasks() || options.fromSubtasks())) {
			for (NormalTask task : selectedTasks) {
				if (options.fromSubtasks() && hasWbsChildren(task)) selectedSummaries.add(task);
				if (options.toSummaryTasks())
					for (Task parent = task.getWbsParentTask(); parent != null; parent = parent.getWbsParentTask())
						if (parent instanceof NormalTask summary && hasWbsChildren(summary))
							ancestorSummaries.add(summary);
			}
		}
		LinkedHashSet<NormalTask> affected = new LinkedHashSet<>(selectedTasks);
		affected.addAll(selectedSummaries);
		affected.addAll(ancestorSummaries);
		LinkedHashSet<NormalTask> rollups = new LinkedHashSet<>(selectedSummaries);
		rollups.addAll(ancestorSummaries);
		return new BaselineMutationScope(selectedTasks, List.copyOf(selectedSummaries),
			List.copyOf(ancestorSummaries), List.copyOf(affected), deepestFirst(rollups));
	}

	private Map<NormalTask, TaskSnapshot> prepareSelectedBaselineSnapshots(List<NormalTask> selectedTasks) {
		Map<NormalTask, TaskSnapshot> snapshots = new java.util.IdentityHashMap<>();
		for (NormalTask task : selectedTasks) {
			if (!(task.getCurrentSnapshot() instanceof TaskSnapshot current)) continue;
			TaskSnapshot snapshot = (TaskSnapshot) task.cloneSnapshot(current);
			snapshot.setFixedCostCalendar(task.getEffectiveWorkCalendar());
			snapshots.put(task, snapshot);
		}
		return snapshots;
	}

	private List<PreparedBaselineRollup> prepareBaselineRollups(Object snapshotId, List<NormalTask> selectedTasks,
		List<NormalTask> summaries, Map<NormalTask, TaskSnapshot> stagedSnapshots) {
		ArrayList<PreparedBaselineRollup> prepared = new ArrayList<>(summaries.size());
		for (NormalTask summary : summaries) {
			ArrayList<BaselineContribution> contributions = new ArrayList<>();
			collectBaselineContributions(summary, snapshotId, stagedSnapshots, contributions);
			TaskSnapshot previous = (TaskSnapshot) summary.getSnapshot(snapshotId);
			TaskSnapshot template = previous;
			if (template == null) template = (TaskSnapshot) summary.getCurrentSnapshot();
			TaskSnapshot rolled = (TaskSnapshot) template.deepCloneWithTask(summary);
			// The rolled assignment and fixed-cost profiles become the new authority.
			// A scalar imported from MSPDI describes the old aggregate and must not mask them.
			rolled.setImportedBaselineCost(null);
			TaskSchedule schedule = rolled.getCurrentSchedule();
			long start = Long.MAX_VALUE;
			long finish = Long.MIN_VALUE;
			rolled.getAssignments().clear();
			ArrayList<Assignment> assignments = new ArrayList<>();
			Set<Long> profileIds = new java.util.HashSet<>();
			for (BaselineContribution contribution : contributions) {
				TaskSchedule childSchedule = contribution.snapshot().getCurrentSchedule();
				if (childSchedule.getStart() != 0L) start = Math.min(start, childSchedule.getStart());
				if (childSchedule.getFinish() != 0L) finish = Math.max(finish, childSchedule.getFinish());
				for (Object value : contribution.snapshot().getAssignments())
					if (value instanceof Assignment childAssignment && !childAssignment.isDefault()) {
						Assignment clone = (Assignment) childAssignment.cloneWithTask(summary);
						if (!clone.isBaselineAssignment() || clone.getTask() != summary || clone.isDefault()
								|| !profileIds.add(Long.valueOf(clone.getUniqueId())))
							throw new IllegalArgumentException("Invalid or duplicate baseline roll-up assignment profile");
						assignments.add(clone);
					}
			}
			long rolledStart = start == Long.MAX_VALUE ? 0L : start;
			long rolledFinish = finish == Long.MIN_VALUE ? 0L : finish;
			schedule.setStart(rolledStart);
			schedule.setFinish(rolledFinish);
			schedule.setRawDuration(rolledStart == 0L || rolledFinish == 0L ? 0L
				: summary.getEffectiveWorkCalendar().compare(rolledFinish, rolledStart, false));
			double ownFixedCost = selectedTasks.contains(summary)
				? ((TaskSnapshot) summary.getCurrentSnapshot()).getFixedCost()
				: previous == null ? 0.0d : previous.getFixedCost();
			rolled.setFixedCost(ownFixedCost);
			if (selectedTasks.contains(summary) || previous == null)
				rolled.setFixedCostCalendar(summary.getEffectiveWorkCalendar());
			ArrayList<TaskSnapshot.FixedCostProfile> fixedCostProfiles = new ArrayList<>();
			collectBaselineFixedCostProfiles(summary, snapshotId, stagedSnapshots, fixedCostProfiles);
			rolled.setRolledUpFixedCostProfiles(fixedCostProfiles);
			stagedSnapshots.put(summary, rolled);
			prepared.add(new PreparedBaselineRollup(summary, rolled, assignments));
		}
		return List.copyOf(prepared);
	}

	private record BaselineMutationScope(List<NormalTask> selectedTasks, List<NormalTask> selectedSummaries,
		List<NormalTask> ancestorSummaries, List<NormalTask> affectedTasks, List<NormalTask> rollupSummaries) { }
	private record PreparedBaselineRollup(NormalTask summary, TaskSnapshot snapshot, List<Assignment> assignments) { }

	private List<NormalTask> snapshotTasks(Object snapshotId, boolean entireProject, Collection<?> selection) {
		ArrayList<NormalTask> result = new ArrayList<>();
		Iterator<?> tasks = getSnapshotIterator(snapshotId, entireProject, selection);
		if (tasks == null) return result;
		while (tasks.hasNext())
			if (tasks.next() instanceof NormalTask task) result.add(task);
		return result;
	}

	private static boolean hasWbsChildren(Task task) {
		Collection<Node> children = task.getWbsChildrenNodes();
		return children != null && !children.isEmpty();
	}

	private List<NormalTask> deepestFirst(Collection<NormalTask> tasks) {
		ArrayList<NormalTask> result = new ArrayList<>(tasks);
		result.sort((left, right) -> Integer.compare(wbsDepth(right), wbsDepth(left)));
		return result;
	}

	private static int wbsDepth(Task task) {
		int depth = 0;
		for (Task parent = task.getWbsParentTask(); parent != null; parent = parent.getWbsParentTask()) depth++;
		return depth;
	}

	private void collectBaselineContributions(NormalTask task, Object snapshotId,
		Map<NormalTask, TaskSnapshot> stagedSnapshots, List<BaselineContribution> contributions) {
		TaskSnapshot snapshot = stagedSnapshots.containsKey(task) ? stagedSnapshots.get(task)
			: (TaskSnapshot) task.getSnapshot(snapshotId);
		Collection<?> rollupChildren = task.childrenToRollup();
		boolean assignedDirectly = false;
		if (rollupChildren != null)
			for (Object child : rollupChildren)
				if (child instanceof Assignment assignment && !assignment.isDefault()) {
					assignedDirectly = true;
					break;
				}
		if (assignedDirectly) {
			if (snapshot != null) contributions.add(new BaselineContribution(task, snapshot));
			return;
		}
		if (rollupChildren != null && !rollupChildren.isEmpty()) {
			for (Object child : rollupChildren)
				if (child instanceof NormalTask normalChild)
					collectBaselineContributions(normalChild, snapshotId, stagedSnapshots, contributions);
			return;
		}
		if (snapshot != null) contributions.add(new BaselineContribution(task, snapshot));
	}

	private void collectBaselineFixedCostProfiles(NormalTask summary, Object snapshotId,
		Map<NormalTask, TaskSnapshot> stagedSnapshots, List<TaskSnapshot.FixedCostProfile> profiles) {
		Collection<Node> children = summary.getWbsChildrenNodes();
		if (children == null) return;
		for (Node childNode : children) {
			if (!(childNode.getImpl() instanceof NormalTask child)) continue;
			TaskSnapshot childSnapshot = stagedSnapshots.containsKey(child) ? stagedSnapshots.get(child)
				: (TaskSnapshot) child.getSnapshot(snapshotId);
			if (childSnapshot != null) {
				TaskSnapshot.FixedCostProfile profile = childSnapshot.captureOwnFixedCostProfile(
					child.getEffectiveWorkCalendar());
				if (profile != null) profiles.add(profile);
			}
			collectBaselineFixedCostProfiles(child, snapshotId, stagedSnapshots, profiles);
		}
	}

	private record BaselineContribution(NormalTask task, TaskSnapshot snapshot) { }

	public ReversibleModelChange clearSnapshot(final Object snapshotId, boolean entireProject, List<?> selection) {
		// Capture a single scope for the mutation, its inverse and its redo.
		List<?> scope = entireProject ? snapshotTasks(snapshotId, true, selection) : selection;
		SnapshotState before = captureSnapshotState(snapshotId, false, scope);

		clearSnapshotState(snapshotId, scope);
		if (!before.hasRestorableState()) {
			return ReversibleModelChange.unchanged();
		}
		return ReversibleModelChange.changed(
			() -> restoreSnapshotState(snapshotId, before),
			() -> clearSnapshotState(snapshotId, scope));

	}

	/**
	 * Checks whether saving the requested baseline would replace data in its scope.
	 * This is a read-only preflight; it does not create snapshots or change imported
	 * assignment values. Imported assignment-only baselines count even when no task
	 * snapshot is present.
	 */
	public boolean hasBaselineData(int baselineNumber, boolean entireProject, Collection<?> selection) {
		return hasBaselineData(baselineNumber, entireProject, selection, BaselineRollupOptions.NONE);
	}

	public boolean hasBaselineData(int baselineNumber, boolean entireProject, Collection<?> selection,
		BaselineRollupOptions rollupOptions) {
		if (baselineNumber < 0 || baselineNumber > 10)
			throw new IllegalArgumentException("Baseline number must be between 0 and 10");
		BaselineMutationScope scope = resolveBaselineMutationScope(Integer.valueOf(baselineNumber), entireProject,
			selection, rollupOptions == null ? BaselineRollupOptions.NONE : rollupOptions);
		Integer slot = Integer.valueOf(baselineNumber);
		for (NormalTask task : scope.affectedTasks()) {
			if (task.getSnapshot(slot) != null
					|| !ImportedBaselinePeriod.ofSlot(task.getImportedBaselinePeriods(), baselineNumber).isEmpty()) return true;
			for (Object association : task.getAssignments()) {
				if (association instanceof Assignment assignment
						&& (assignment.getImportedBaselineValues(baselineNumber) != null
							|| assignment.getResource() instanceof ResourceImpl resource
								&& !ImportedBaselinePeriod.ofSlot(resource.getImportedBaselinePeriods(), baselineNumber).isEmpty()))
					return true;
			}
		}
		return false;
	}

	private void clearSnapshotState(Object snapshotId, List<?> selection) {
		selection.iterator().forEachRemaining(new SnapshottableImpl.ClearSnapshotClosure(snapshotId));
		fireCurrentBaselineRowState(snapshotId);
	}

	private SnapshotState captureSnapshotState(Object snapshotId, boolean entireProject, List<?> selection) {
		Iterator<?> tasks = getSnapshotIterator(snapshotId, entireProject, selection);
		ArrayList<SnapshotTaskState> taskStates = new ArrayList<>();
		Map<ResourceImpl, List<ImportedBaselinePeriod>> resourcePeriods = new IdentityHashMap<>();
		boolean capturesImportedBaselineValues = isBaselineSlot(snapshotId);
		if (tasks != null) {
			while (tasks.hasNext()) {
				Object value = tasks.next();
				if (!(value instanceof NormalTask task)) continue;
				DataSnapshot snapshot = task.getSnapshot(snapshotId);
				Map<Assignment, Assignment.BaselineValues> importedValues = new HashMap<>();
				List<ImportedBaselinePeriod> taskPeriods = List.of();
				if (capturesImportedBaselineValues) {
					int slot = (Integer) snapshotId;
					taskPeriods = ImportedBaselinePeriod.ofSlot(task.getImportedBaselinePeriods(), slot);
					for (Object assignmentValue : task.getAssignments()) {
						Assignment assignment = (Assignment) assignmentValue;
						Assignment.BaselineValues baselineValues = assignment.getImportedBaselineValues(slot);
						if (baselineValues != null) importedValues.put(assignment, baselineValues);
						if (assignment.getResource() instanceof ResourceImpl resource) {
							List<ImportedBaselinePeriod> periods =
								ImportedBaselinePeriod.ofSlot(resource.getImportedBaselinePeriods(), slot);
							if (!periods.isEmpty()) resourcePeriods.put(resource, periods);
						}
					}
				}
				taskStates.add(new SnapshotTaskState(task,
					snapshot == null ? null : task.cloneSnapshot(snapshot), importedValues, taskPeriods));
			}
		}
		return new SnapshotState(taskStates, resourcePeriods);
	}

	private void restoreSnapshotState(Object snapshotId, SnapshotState state) {
		for (SnapshotTaskState taskState : state.tasks) {
			NormalTask task = taskState.task;
			if (taskState.snapshot == null) task.clearSnapshot(snapshotId);
			else {
				task.setSnapshot(snapshotId, task.cloneSnapshot(taskState.snapshot));
				task.markTaskAsNeedingRecalculation();
				task.setDirty(true);
			}
			if (isBaselineSlot(snapshotId)) {
				taskState.importedBaselineValues.forEach((assignment, values) ->
					assignment.restoreImportedBaselineValues((Integer) snapshotId, values));
				task.setImportedBaselinePeriods(ImportedBaselinePeriod.replaceSlot(task.getImportedBaselinePeriods(),
					(Integer) snapshotId, taskState.baselinePeriods));
			}
		}
		// After every task: replacing a task baseline drops the rows of its resources.
		state.resourcePeriods.forEach((resource, periods) -> resource.setImportedBaselinePeriods(
			ImportedBaselinePeriod.replaceSlot(resource.getImportedBaselinePeriods(), (Integer) snapshotId, periods)));
		fireCurrentBaselineRowState(snapshotId);
	}

	private record SnapshotTaskState(NormalTask task, DataSnapshot snapshot,
		Map<Assignment, Assignment.BaselineValues> importedBaselineValues,
		List<ImportedBaselinePeriod> baselinePeriods) {
	}

	private static final class SnapshotState {
		private final List<SnapshotTaskState> tasks;
		private final Map<ResourceImpl, List<ImportedBaselinePeriod>> resourcePeriods;

		private SnapshotState(List<SnapshotTaskState> tasks,
				Map<ResourceImpl, List<ImportedBaselinePeriod>> resourcePeriods) {
			this.tasks = tasks;
			this.resourcePeriods = resourcePeriods;
		}

		private boolean hasRestorableState() {
			return !resourcePeriods.isEmpty() || tasks.stream().anyMatch(task -> task.snapshot != null
				|| !task.importedBaselineValues.isEmpty() || !task.baselinePeriods.isEmpty());
		}

	}

	private void fireCurrentBaselineRowState(Object snapshotId) {
		fireSnapshotBaselineChanged(snapshotId, hasProjectBaselineSnapshot(snapshotId));
	}

	private boolean hasProjectBaselineSnapshot(Object snapshotId) {
		if (!isBaselineSlot(snapshotId)) return false;
		for (Iterator<Task> tasks = getTaskOutlineIterator(); tasks.hasNext();) {
			Task task = tasks.next();
			if (!task.isExternal() && task.getSnapshot(snapshotId) != null) return true;
		}
		return false;
	}

	private static boolean isBaselineSlot(Object snapshotId) {
		return snapshotId instanceof Integer slot && slot.intValue() >= 0 && slot.intValue() <= 10;
	}

	private Iterator<?> getSnapshotIterator(Object snapshotId, boolean entireProject, Collection<?> selection) {
		if (entireProject) {
			if (!isBaselineSlot(snapshotId)) return getTaskOutlineIterator();
			// External predecessor rows belong to another document, even when their
			// read-only placeholder is visible in this project outline.
			List<Task> local = new ArrayList<>();
			getTaskOutlineIterator().forEachRemaining(task -> {
				if (!task.isExternal()) local.add(task);
			});
			return local.iterator();
		}
		return selection == null ? null : selection.iterator();
	}

	private void fireSnapshotBaselineChanged(Object snapshotId, boolean save) {
		fireBaselineChanged(this, null, (Integer)snapshotId, save);
	}
	/**
	 * @param context
	 * @return
	 */
	public String getName(FieldContext context) {
		return identityFacade.getName(context);
	}

	public String toString() {
		return getName();
	}
	/**
	 * @param listener
	 */
	public void addScheduleListener(ScheduleEventListener listener) {
		scheduleEventManager.addListener(listener);
	}
	/**
	 * @param listener
	 */
	public void removeScheduleListener(ScheduleEventListener listener) {
		scheduleEventManager.removeListener(listener);
	}

	/**
	 * @param listener
	 */
	public void addObjectListener(ObjectEvent.Listener listener) {
		objectEventManager.addListener(listener);
	}
	/**
	 * @param listener
	 */
	public void removeObjectListener(ObjectEvent.Listener listener) {
		objectEventManager.removeListener(listener);
	}

	public ObjectEventManager getObjectEventManager() {
		return objectEventManager;
	}


	public void fireScheduleChanged(Object source, String type) {
		scheduleEventManager.fire(source,type);
	}
	public void fireScheduleChanged(Object source, String type, Object object) {
		scheduleEventManager.fire(source,type,object);
	}
	/**
	 * Announces a hierarchy change with a committed revision: in the active observer batch, or as a
	 * command of its own when no command is running. Only an uninitialized project returns false.
	 */
	public boolean deferHierarchyRefresh() {
		if (!getMutationState().hasActiveScopeForCurrentThread())
			return publishUnbatched(() -> scheduleEventManager.fire(this, ScheduleEvent.SCHEDULE));
		synchronized (this) {
			if (eventBatchDepth == 0) return false;
			if (scheduleEventManager.pendingEventCount() == 0)
				scheduleEventManager.fire(this, ScheduleEvent.SCHEDULE);
			return true;
		}
	}
	/** Starts a project-local observer batch for an atomic model transaction. */
	public void beginEventBatch() {
		beginEventBatch(List.of());
	}

	private ObjectEventManager newObjectEventManager() {
		ObjectEventManager manager = new ObjectEventManager();
		manager.setUnbatchedPublication(this::publishUnbatched);
		return manager;
	}

	private ScheduleEventManager newScheduleEventManager() {
		ScheduleEventManager manager = new ScheduleEventManager();
		manager.setUnbatchedPublication(this::publishUnbatched);
		return manager;
	}

	/**
	 * Runs a scheduler entry with the mutation barrier already held. Commands take the barrier first
	 * and the scheduler's monitor second, so a pass started anywhere else has to use the same order.
	 */
	public void runSchedulingPass(Runnable pass) {
		if (!canPublishUnbatched()) {
			pass.run();
			return;
		}
		assert barrierComesFirst() : "the mutation barrier must be taken before the scheduler's monitor";
		runModelMutation(markApplied -> {
			unbatchedPublication = true;
			pass.run();
			return false;
		});
	}

	private boolean barrierComesFirst() {
		return com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread()
			|| !Thread.holdsLock(this) && !Thread.holdsLock(schedulingAlgorithm);
	}

	private synchronized boolean ownsEventBatch() {
		return eventBatchDepth > 0 && eventBatchOwner == Thread.currentThread();
	}

	/** Before initialization there is no schedule or view to keep consistent, so facts stay plain callbacks. */
	private boolean canPublishUnbatched() {
		return isInitialized() && schedulingAlgorithm != null && !ownsEventBatch();
	}

	/**
	 * Gives a notification fired outside every command a revision of its own (#409). A writer that
	 * does not use the command boundary therefore still publishes one committed state, and a view
	 * never receives a fact whose revision it cannot compare.
	 */
	private boolean publishUnbatched(Runnable notification) {
		if (!canPublishUnbatched()) return false;
		assert barrierComesFirst() : "the mutation barrier must be taken before the scheduler's monitor";
		runModelMutation(markApplied -> {
			unbatchedPublication = true;
			notification.run();
			return true;
		});
		return true;
	}

	/**
	 * Lets assignment rows follow the facts of the outermost batch before its commit. When that fails
	 * the facts stay open; publication then offers them again and reports the failure.
	 */
	private void settleModelListeners() {
		try {
			settleModelListenersOrFail();
		} catch (RuntimeException | Error failure) {
			logger.log(java.util.logging.Level.FINE, "A model listener failed before commit", failure);
		}
	}

	private void settleModelListenersOrFail() {
		objectEventManager.settleModelListeners();
		for (AdditionalObjectEventManager participant : additionalEventManagers) participant.manager().settleModelListeners();
	}

	/**
	 * Lets the schedule consume the facts of the outermost batch while the mutation barrier is still
	 * held, so the dates belong to the revision that announces the edit. When a calculation fails the
	 * facts stay unreconciled; publication then offers them again and reports the failure.
	 */
	private void settleSchedule() {
		try {
			settleScheduleOrFail();
		} catch (RuntimeException | Error failure) {
			logger.log(java.util.logging.Level.FINE, "Schedule calculation failed before commit", failure);
		}
	}

	private void settleScheduleOrFail() {
		SchedulingAlgorithm scheduler = schedulingAlgorithm;
		boolean transaction = !unbatchedPublication;
		unbatchedPublication = false;
		if (scheduler == null || !objectEventManager.needsScheduling(scheduler)) return;
		int settled = 0;
		int id = transaction ? fireMultipleTransaction(0, true) : 0;
		try {
			if (transaction && multipleTransactionDepth == 1) flushDeferredHierarchyParentUpdates();
			for (int end; (end = objectEventManager.pendingEventCount()) > settled; settled = end)
				objectEventManager.replayForScheduling(settled, scheduler);
		} finally {
			if (transaction) fireMultipleTransaction(id, false);
		}
		objectEventManager.markReconciled(0, settled, scheduler);
	}

	private synchronized void beginEventBatch(Collection<AdditionalObjectEventManager> requestedManagers) {
		int previousDepth = eventBatchDepth;
		EditSupport.Activation previousActivation = undoBatchActivation;
		List<EditSupport.Checkpoint> previousCheckpoints = new ArrayList<>(undoBatchCheckpoints);
		List<AdditionalObjectEventManager> previousAdditional = new ArrayList<>(additionalEventManagers);
		List<ObjectEventManager> begunAdditional = new ArrayList<>();
		boolean objectBatchBegun = false;
		boolean scheduleBatchBegun = false;
		try {
			if (eventBatchDepth == 0 && undoController != null)
				undoBatchActivation = undoController.getEditSupport().beginCommand();
			if (undoBatchActivation != null)
				undoBatchCheckpoints.add(undoController.getEditSupport().checkpoint(undoBatchActivation.group()));
			objectEventManager.beginBatch();
			objectBatchBegun = true;
			scheduleEventManager.beginBatch();
			scheduleBatchBegun = true;
			for (AdditionalObjectEventManager participant : additionalEventManagers) {
				participant.manager().beginBatch();
				begunAdditional.add(participant.manager());
			}
			if (eventBatchDepth++ == 0) eventBatchOwner = Thread.currentThread();
			for (AdditionalObjectEventManager participant : requestedManagers) {
				int existingIndex = -1;
				for (int index = 0; index < additionalEventManagers.size(); index++)
					if (additionalEventManagers.get(index).manager() == participant.manager()) {
						existingIndex = index;
						break;
					}
				if (existingIndex < 0) {
					for (int depth = 0; depth < eventBatchDepth; depth++) {
						participant.manager().beginBatch();
						begunAdditional.add(participant.manager());
					}
					additionalEventManagers.add(participant);
				} else {
					AdditionalObjectEventManager existing = additionalEventManagers.get(existingIndex);
					List<Object> refreshObjects = new ArrayList<>(existing.refreshObjects());
					for (Object refreshObject : participant.refreshObjects())
						if (refreshObjects.stream().noneMatch(existingObject -> existingObject == refreshObject))
							refreshObjects.add(refreshObject);
					additionalEventManagers.set(existingIndex, new AdditionalObjectEventManager(existing.manager(),
						existing.revisionOwner(), existing.refreshObjects().isEmpty() ? participant.source() : existing.source(), refreshObjects));
				}
			}
		} catch (RuntimeException | Error failure) {
			for (int index = begunAdditional.size() - 1; index >= 0; index--) {
				try { begunAdditional.get(index).endBatch(true); }
				catch (Throwable cleanupFailure) { if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure); }
			}
			if (scheduleBatchBegun) try { scheduleEventManager.endBatch(true); }
			catch (Throwable cleanupFailure) { if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure); }
			if (objectBatchBegun) try { objectEventManager.endBatch(true); }
			catch (Throwable cleanupFailure) { if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure); }
			eventBatchDepth = previousDepth;
			if (previousDepth == 0) eventBatchOwner = null;
			additionalEventManagers.clear();
			additionalEventManagers.addAll(previousAdditional);
			undoBatchCheckpoints.clear();
			undoBatchCheckpoints.addAll(previousCheckpoints);
			EditSupport.Activation failedActivation = undoBatchActivation;
			undoBatchActivation = previousActivation;
			if (previousActivation == null && failedActivation != null) {
				try { failedActivation.close(); }
				catch (Throwable cleanupFailure) { if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure); }
			}
			throw failure;
		}
	}
	/** Number of deferred observer facts in the current nested transaction batches. */
	public int pendingEventCount() {
		int pending = objectEventManager.pendingEventCount() + scheduleEventManager.pendingEventCount();
		for (AdditionalObjectEventManager participant : additionalEventManagers)
			pending += participant.manager().pendingEventCount();
		return pending;
	}
	/** Completes the current observer batch, publishing only when the model committed. */
	public void endEventBatch(boolean publish) {
		publishEventBatch(detachEventBatch(publish));
	}
	/** Detaches both observer batches so a committed revision cannot mix with a later mutation. */
	public PendingEventBatch detachEventBatch(boolean publish) {
		com.microproject.document.ObjectEventManager.PendingBatch objectEvents = objectEventManager.detachBatch(publish);
		com.microproject.schedule.ScheduleEventManager.PendingBatch scheduleEvents = scheduleEventManager.detachBatch(publish);
		List<AdditionalPendingBatch> additionalEvents = new ArrayList<>();
		com.microproject.undo.EditSupport.Group undoGroup = null;
		synchronized (this) {
			if (undoBatchActivation != null) {
				EditSupport.Checkpoint checkpoint = undoBatchCheckpoints.removeLast();
				if (!publish) undoController.getEditSupport().discardSince(undoBatchActivation.group(), checkpoint);
			}
			for (AdditionalObjectEventManager participant : additionalEventManagers) {
				ObjectEventManager.PendingBatch events = participant.manager().detachBatch(publish);
				if (events != null) additionalEvents.add(new AdditionalPendingBatch(participant, events,
					additionalPublicationRevision(participant)));
			}
			if (--eventBatchDepth == 0) {
				eventBatchOwner = null;
				unbatchedPublication = false;
				if (undoBatchActivation != null) {
					undoGroup = undoBatchActivation.group();
					undoBatchActivation.close();
					undoBatchActivation = null;
				}
				additionalEventManagers.clear();
			}
		}
		return new PendingEventBatch(getMutationState().revision(), objectEvents, scheduleEvents,
			List.copyOf(additionalEvents), undoGroup, false);
	}
	private long additionalPublicationRevision(AdditionalObjectEventManager participant) {
		return participant.revisionOwner().getCoordinationRevision();
	}
	/** Atomically detaches notifications and commits the revision before releasing the mutation barrier. */
	public PendingEventBatch commitEventBatch(com.microproject.transaction.ProjectMutationState.Scope mutation,
		boolean changed) {
		// Validate before detaching events: a stale or out-of-order scope must not
		// consume notifications that cannot be committed to a project revision.
		mutation.validateActive();
		try {
			return commitEventBatchInternal(mutation, changed);
		} catch (RuntimeException | Error failure) {
			// A failed commit must not retain the process-wide mutation barrier.
			try { mutation.close(); }
			catch (Throwable cleanupFailure) {
				if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
			}
			throw failure;
		}
	}
	private PendingEventBatch commitEventBatchInternal(com.microproject.transaction.ProjectMutationState.Scope mutation,
		boolean changed) {
		boolean outermost;
		synchronized (this) {
			outermost = eventBatchDepth == 1;
		}
		if (outermost && changed) {
			settleModelListeners();
			settleSchedule();
		}
		PendingEventBatch detached = detachEventBatch(true);
		com.microproject.document.ObjectEventManager.PendingBatch objectEvents = detached.objectEvents();
		com.microproject.schedule.ScheduleEventManager.PendingBatch scheduleEvents = detached.scheduleEvents();
		if (changed && ((objectEvents != null && !objectEvents.isPublishable())
				|| (scheduleEvents != null && !scheduleEvents.isPublishable()))) {
			// A nested operation rolled back its accumulated facts. Do not publish
			// potentially stale pooled facts; the committed outer state needs a fresh
			// schedule invalidation instead.
			objectEvents = null;
			scheduleEventManager.beginBatch();
			scheduleEventManager.fire(this, com.microproject.schedule.ScheduleEvent.SCHEDULE);
			scheduleEvents = scheduleEventManager.detachBatch(true);
		}
		List<AdditionalPendingBatch> additionalEvents = new ArrayList<>(detached.additionalEvents());
		if (changed) {
			for (int index = 0; index < additionalEvents.size(); index++) {
				AdditionalPendingBatch additional = additionalEvents.get(index);
				if (!additional.events().isPublishable()) {
					ObjectEventManager manager = additional.participant().manager();
					manager.beginBatch();
					for (Object refreshObject : additional.participant().refreshObjects())
						manager.fireUpdateEvent(additional.participant().source(), refreshObject);
					additionalEvents.set(index, new AdditionalPendingBatch(additional.participant(), manager.detachBatch(true)));
				}
			}
		}
		for (int index = 0; index < additionalEvents.size(); index++) {
			AdditionalPendingBatch additional = additionalEvents.get(index);
			if (additional.events().isPublishable() && additional.events().hasEvents())
				additionalEvents.set(index, new AdditionalPendingBatch(additional.participant(), additional.events(),
					additional.participant().revisionOwner().advanceCoordinationRevision()));
		}
		mutation.commit(changed);
		if (changed && detached.undoGroup() != null)
			undoController.getEditSupport().reserveCommit(detached.undoGroup());
		long revision = mutation.projectedRevision();
		boolean coordinatedPublication = com.microproject.transaction.ProjectMutationState.shouldDeferPublication();
		boolean hasPublication = objectEvents != null || scheduleEvents != null || !additionalEvents.isEmpty()
			|| detached.undoGroup() != null;
		PendingEventBatch pending = new PendingEventBatch(revision, objectEvents, scheduleEvents,
			List.copyOf(additionalEvents), detached.undoGroup(), coordinatedPublication);
		if (hasPublication && coordinatedPublication) {
			if (detached.undoGroup() != null)
				mutation.onWithdrawal(() -> undoController.getEditSupport().withdraw(detached.undoGroup()));
			mutation.afterCommitRevision(committedRevision -> {
				if (committedRevision != revision)
					throw new IllegalStateException("Project publication revision changed before commit");
				return () -> publishEventBatchNow(pending);
			});
		}
		mutation.closeAndGetRevision();
		return pending;
	}
	/** Dispatches events after the mutation barrier is released. */
	public void publishEventBatch(PendingEventBatch batch) {
		if (batch == null) return;
		if (batch.coordinatedPublication()) return;
		publishEventBatchNow(batch);
	}
	@FunctionalInterface
	public interface ExternalTaskRefresh {
		boolean finish(List<Node> changes, boolean restoreClean);
	}

	/** Capture the project-local fact range before applying an external row update. */
	public ExternalTaskRefresh beginExternalTaskRefresh(TaskDurationBatchService durations) {
		if (!getMutationState().hasActiveScopeForCurrentThread())
			throw new IllegalStateException("External refresh requires an atomic model command");
		int objects = objectEventManager.pendingEventCount();
		int schedules = scheduleEventManager.pendingEventCount();
		return (changes, restoreClean) -> {
			if (!getMutationState().hasActiveScopeForCurrentThread())
				throw new IllegalStateException("External refresh requires an active model command");
			Node[] rows = changes.stream().filter(java.util.Objects::nonNull).toArray(Node[]::new);
			if (!schedulingAlgorithm.tryReconcileExternalRefresh(() -> {
				if (rows.length > 0)
					nodesChanged(new HierarchyEvent(getTaskOutline().getHierarchy(), HierarchyEvent.NODES_CHANGED, rows), false);
				if (durations.finish() == 0 && !changes.isEmpty()) recalculate();
			})) return false;
			if (changes.isEmpty()) return true;
			// The complete WBS/schedule has been reconciled. Only public observers remain.
			objectEventManager.markReconciledAfter(objects, schedulingAlgorithm);
			List<Long> ids = java.util.Arrays.stream(rows).map(row -> ((Task) row.getImpl()).getUniqueId()).toList();
			scheduleEventManager.reconcileAfter(schedules, schedulingAlgorithm, this, ids);
			if (restoreClean) clearGroupDirtyCoordinated();
			return true;
		};
	}

	private void publishExternalRows(List<Long> ids, long revision) {
		if (ids.isEmpty() || getMutationState().revision() != revision) return;
		var outline = getTaskOutline();
		Node[] rows = ProjectMutationState.coordinated(() -> {
			Map<Long, Task> local = new java.util.HashMap<>();
			for (Task task : getTaskList())
				if (task.getOwningProject() == this) local.put(task.getUniqueId(), task);
			return ids.stream().map(local::get).filter(java.util.Objects::nonNull)
				.map(outline::search).filter(java.util.Objects::nonNull).toArray(Node[]::new);
		});
		if (rows.length == 0 || getMutationState().revision() != revision) return;
		var hierarchy = outline.getHierarchy();
		var event = new HierarchyEvent(hierarchy, HierarchyEvent.NODES_CHANGED, rows);
		event.consume();
		for (HierarchyListener listener : hierarchy.getHierarchyListeners()) {
			if (getMutationState().revision() != revision) break;
			if (listener != this) listener.nodesChanged(event);
		}
	}

	private void publishEventBatchNow(PendingEventBatch batch) {
		if (batch == null) return;
		com.microproject.undo.EditSupport support = batch.undoGroup() == null ? null : undoController.getEditSupport();
		com.microproject.undo.EditSupport.Activation activation = support == null ? null
			: support.activatePublication(batch.undoGroup());
		Throwable failure = null;
		com.microproject.document.DomainChangeSet changeSet = changeSetOf(batch);
		try {
			int schedulingTransaction = 0;
			boolean schedulingTransactionStarted = false;
			try {
				if (batch.objectEvents() != null && batch.objectEvents().needsScheduling(schedulingAlgorithm)) {
					schedulingTransaction = fireMultipleTransaction(0, true);
					schedulingTransactionStarted = true;
				}
				objectEventManager.publishBatch(batch.objectEvents(), batch.revision(), changeSet);
			} catch (Throwable current) {
				failure = current;
			} finally {
				if (schedulingTransactionStarted) {
					try { fireMultipleTransaction(schedulingTransaction, false); }
					catch (Throwable current) {
						if (failure == null) failure = current;
						else failure.addSuppressed(current);
					}
				}
			}
			try {
				scheduleEventManager.publishBatch(batch.scheduleEvents(), batch.revision(), changeSet,
					ids -> publishExternalRows(ids, batch.revision()));
			} catch (Throwable current) {
				if (failure == null) failure = current;
				else failure.addSuppressed(current);
			}
			for (AdditionalPendingBatch additional : batch.additionalEvents()) {
				try {
				additional.participant().manager().publishBatch(additional.events(), additional.revision());
				} catch (Throwable current) {
					if (failure == null) failure = current;
					else failure.addSuppressed(current);
				}
			}
			} finally {
			if (activation != null) {
				activation.close();
				try { support.completePublication(batch.undoGroup()); }
				catch (Throwable current) {
					if (failure == null) failure = current; else failure.addSuppressed(current);
				}
			}
		}
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
		if (failure != null) throw new IllegalStateException("Project event publication failed", failure);
	}

	private static com.microproject.document.DomainChangeSet changeSetOf(PendingEventBatch batch) {
		ObjectEventManager.PendingBatch objects = batch.objectEvents();
		com.microproject.schedule.ScheduleEventManager.PendingBatch schedule = batch.scheduleEvents();
		return new com.microproject.document.DomainChangeSet(batch.revision(),
			objects == null ? List.of() : objects.changes(), schedule != null && schedule.hasEvents());
	}

	public record PendingEventBatch(
		long revision,
		com.microproject.document.ObjectEventManager.PendingBatch objectEvents,
		com.microproject.schedule.ScheduleEventManager.PendingBatch scheduleEvents,
		List<AdditionalPendingBatch> additionalEvents,
		com.microproject.undo.EditSupport.Group undoGroup,
		boolean coordinatedPublication) { }
	public record AdditionalPendingBatch(AdditionalObjectEventManager participant,
		ObjectEventManager.PendingBatch events, long revision) {
		public AdditionalPendingBatch(AdditionalObjectEventManager participant, ObjectEventManager.PendingBatch events) {
			this(participant, events, 0L);
		}
	}
	public void fireBaselineChanged(Object source, Object object, Integer baselineNumber, boolean save) {
		scheduleEventManager.fireBaselineChanged(source, null, baselineNumber, save);
	}
	public Document getDocument() {
		return this;
	}
	public void buildReverseQuery(ReverseQuery reverseQuery) {
		for (Task task : tasks)
			task.buildReverseQuery(reverseQuery);
	}

	public void forEachWorkingInterval(Consumer<Object> visitor, boolean mergeWorking, WorkCalendar workCalendar) {
		for (Task task : tasks)
			task.forEachWorkingInterval(visitor,mergeWorking, workCalendar);
	}

	public double acwp(long start, long end) {
		return TimeDistributedDataConsolidator.acwp(start,end,childrenToRollup());
	}

	public double bac(long start, long end) {
		return TimeDistributedDataConsolidator.bac(start,end,childrenToRollup());
	}

	public double bcwp(long start, long end) {
		return TimeDistributedDataConsolidator.bcwp(start,end,childrenToRollup());
	}

	public double bcws(long start, long end) {
		return TimeDistributedDataConsolidator.bcws(start,end,childrenToRollup());
	}

	public double baselineCost(long start, long end) {
		return TimeDistributedDataConsolidator.baselineCost(start,end,childrenToRollup());
	}

	public long baselineWork(long start, long end) {
		return TimeDistributedDataConsolidator.baselineWork(start,end,childrenToRollup(),true);
	}

	public double cost(long start, long end) {
		return TimeDistributedDataConsolidator.cost(start,end,activeTasksForRollup());
	}

	public double actualCost(long start, long end) {
		return TimeDistributedDataConsolidator.actualCost(start,end,childrenToRollup());
	}

	public double fixedCost(long start, long end) {
		return TimeDistributedDataConsolidator.fixedCost(start,end,activeTasksForRollup());
	}

	public double actualFixedCost(long start, long end) {
		return TimeDistributedDataConsolidator.actualFixedCost(start,end,childrenToRollup());
	}

	public boolean fieldHideActualFixedCost(FieldContext fieldContext) {
		return false;
	}
	public long work(long start, long end) {
		return TimeDistributedDataConsolidator.work(start,end,activeTasksForRollup(),true);
	}

	public long actualWork(long start, long end) {
		return TimeDistributedDataConsolidator.actualWork(start,end,childrenToRollup(),true);
	}
	public long remainingWork(long start, long end) {
		return TimeDistributedDataConsolidator.remainingWork(start,end,activeTasksForRollup(),true);
	}
	boolean isInRange(long start, long finish) {
		long s = getStart();
		return (finish > s && start < getEnd());
	}

	private boolean isFieldHidden(FieldContext fieldContext) {
		return fieldContext != null && !isInRange(fieldContext.getStart(),fieldContext.getEnd());
	}

	private boolean isBaselineFieldHidden(int numBaseline, FieldContext fieldContext) {
		return TimeDistributedFieldVisibility.isBaselineFieldHidden(childrenToRollup(), numBaseline, fieldContext);
	}

	public boolean fieldHideCost(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || TimeDistributedFieldVisibility.hasUnknownManualCost(activeTasksForRollup(), fieldContext, false, false);
	}
	public boolean fieldHideRemainingCost(FieldContext fieldContext) {
		return fieldHideCost(fieldContext);
	}
	@Override
	public boolean fieldHideAcwp(FieldContext context) {
		return isFieldHidden(context) || TimeDistributedFieldVisibility.hasUnknownManualCost(childrenToRollup(), context, true, true);
	}
	public boolean fieldHideWork(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || hasImportedAggregateWork() && TimeDistributedFieldVisibility.hasUnknownAggregate(activeTasksForRollup(), fieldContext, false);
	}
	public boolean fieldHideActualCost(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || TimeDistributedFieldVisibility.hasUnknownManualCost(childrenToRollup(), fieldContext, true, false);
	}
	public boolean fieldHideActualWork(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || hasImportedAggregateWork() && TimeDistributedFieldVisibility.hasUnknownAggregate(childrenToRollup(), fieldContext, true);
	}
	public boolean fieldHideRemainingWork(FieldContext fieldContext) {
		return hasImportedAggregateWork() && (isFieldHidden(fieldContext) || TimeDistributedFieldVisibility.hasUnknownRemaining(activeTasksForRollup(), fieldContext));
	}	public boolean fieldHideBaselineCost(int numBaseline,FieldContext fieldContext) {
		return isBaselineFieldHidden(numBaseline,fieldContext);
	}
	public boolean fieldHideBaselineWork(int numBaseline,FieldContext fieldContext) {
		return isBaselineFieldHidden(numBaseline,fieldContext);
	}
	@Override
	public boolean hideEarnedValueFields(FieldContext context) {
		return isFieldHidden(context);
	}

	public double getCost(FieldContext fieldContext) {
		return getFixedCost(fieldContext) +
		cost(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getFixedCost(FieldContext fieldContext) {
		return fixedCost(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getActualFixedCost(FieldContext fieldContext) {
		return actualFixedCost(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}

	public long getWork(FieldContext fieldContext) {
		return work(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getActualCost(FieldContext fieldContext) {
		return getActualFixedCost(fieldContext) +
			actualCost(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public long getActualWork(FieldContext fieldContext) {
		return actualWork(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public long getRemainingWork(FieldContext fieldContext) {
		return remainingWork(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getRemainingCost(FieldContext fieldContext) {
		return getCost(fieldContext) - getActualCost(fieldContext);
	}

	public double getBaselineCost(FieldContext fieldContext) {
		return baselineCost(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public long getBaselineWork(FieldContext fieldContext) {
		return baselineWork(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}

	public void nodeRemoved(HierarchyEvent e) {

	}


	public Collection childrenToRollup() {
		return tasks;
	}
	private Collection<Task> activeTasksForRollup() {
		return tasks.stream().filter(task -> !task.isInactiveTask()).toList();
	}
	public String getSchedulingMethod() {
		return schedulingAlgorithm.getName();
	}
	public double getBaselineCost(int numBaseline, FieldContext fieldContext) {
		return baselineCost(FieldContext.start(fieldContext),FieldContext.end(fieldContext));	}
	public long getBaselineWork(int numBaseline, FieldContext fieldContext) {
		return baselineWork(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	/**
	 * @param initialized The initialized to set.
	 */
	public void setInitialized(boolean initialized) {
		this.initialized = initialized;
	}




	public void nodesChanged(HierarchyEvent e) {
		nodesChanged(e, true);
	}

	private void nodesChanged(HierarchyEvent e, boolean schedule) {
		Node node, previousParentNode, newParentNode;
		Task previousParentTask, newParentTask;
		ArrayList<LeafScheduleTransition> transitionedToLeaf = new ArrayList<>();
		Map<Task, Node> changedChildrenByParent = new IdentityHashMap<>();
		int count=e.getNodes().length;
		if (count==0) return;
		boolean taskNodeChanged = false;
		for (int i=0;i<count;i++){
			node=(Node)e.getNodes()[i];
			if (!(node.getImpl() instanceof Task task)) continue;
			taskNodeChanged = true;

			previousParentTask=task.getWbsParentTask();
			previousParentNode=taskOutlines.getDefaultOutline().search(previousParentTask);

			if (previousParentTask!=null) {
				previousParentTask.markAllDependentTasksAsNeedingRecalculation(true); // flag this and dependent tasks as dirty
				boolean wasSummary = previousParentTask.isWbsParent();
				RollupSpan previousSummarySpan = wasSummary ? previousParentTask.calculateRollupSpan() : null;
				double previousSummaryPercentComplete = previousParentTask.getPercentComplete();
				Map<Object, Object[]> previousParentChildren = e.getPreviousParentChildren();
				Object[] previousChildren = previousParentChildren == null ? null : previousParentChildren.get(previousParentTask);
				if (previousChildren != null) {
					SummaryRollup eventPreviousRollup = calculateSummaryRollup(previousParentTask, previousChildren);
					if (eventPreviousRollup != null) {
						wasSummary = true;
						previousSummarySpan = eventPreviousRollup.span();
						previousSummaryPercentComplete = eventPreviousRollup.percentComplete();
					}
				}
				previousParentTask.setWbsChildrenNodes(taskOutlines.getDefaultOutline().getHierarchy().getChildren(previousParentNode));
				if (wasSummary && !previousParentTask.isWbsParent() && previousParentTask instanceof NormalTask normalTask)
					transitionedToLeaf.add(new LeafScheduleTransition(normalTask, previousSummarySpan, previousSummaryPercentComplete));
			}

			OutlineModel.Hierarchy hierarchy=taskOutlines.getDefaultOutline().getHierarchy();
			newParentNode = hierarchy.getParent(node);
			newParentTask = null;
			if (newParentNode!=hierarchy.root()) {
				newParentTask=(Task)newParentNode.getImpl();
			}

			task.setWbsParent(newParentTask);
			if (newParentTask != null)
				changedChildrenByParent.put(newParentTask, newParentNode);
		}
		if (multipleTransactionDepth > 0) {
			for (Map.Entry<Task, Node> entry : changedChildrenByParent.entrySet()) {
				deferredHierarchyParentUpdates.put(entry.getKey(), new HierarchyParentUpdate(entry.getValue(), e.getSource()));
				if (!transitionedToLeaf.isEmpty())
					entry.getKey().setWbsChildrenNodes(taskOutlines.getDefaultOutline().getHierarchy().getChildren(entry.getValue()));
			}
		} else {
			applyHierarchyParentUpdates(changedChildrenByParent, e.getSource());
		}
		if (!e.isVoid()) { // if the event was not the promotion of a void node
			e.consume();
			for (LeafScheduleTransition transition : transitionedToLeaf) {
				initializeFormerSummaryLeaf(transition.task(), true, transition.span(), transition.percentComplete());
			}
			// Assignment-only (or other non-task) nodes leave the task structure unchanged;
			// their own object events already request the recalculation they need.
			if (taskNodeChanged && schedule)
				updateScheduling(e.getSource(),this,ObjectEvent.CREATE); // calculate final leaf state before publishing schedule events
		}
	}
	public void nodesInserted(HierarchyEvent e) {
		nodesChanged(e);
	}
	public void nodesRemoved(HierarchyEvent e) {
	}

	private record SummaryRollup(RollupSpan span, double percentComplete) { }

	private SummaryRollup calculateSummaryRollup(Task task, Object[] previousChildren) {
		RollupSpan span = task.calculateRollupSpan(previousChildren);
		if (span.getStart() == 0L || span.getFinish() == 0L || span.getFinish() < span.getStart()) return null;
		return new SummaryRollup(span, task.taskDurationPercentRollup(previousChildren));
	}

	private void initializeFormerSummaryLeaf(Task task, boolean wasSummary, RollupSpan span, double percentComplete) {
		if (wasSummary && task != null && !task.isWbsParent() && task instanceof NormalTask normalTask)
			normalTask.initializeLeafScheduleFromSummarySpan(span, percentComplete);
	}

    public void structureChanged(HierarchyEvent e) {
    }

    public List<Node> getRootNodes(List<Task> tasks){
        List<Node> roots=new LinkedList<>();
        for (Task task : tasks){
            if (task.getWbsParentTask()==null) roots.add(taskOutlines.getDefaultOutline().search(task));
        }
        return roots;
    }

    public void dump(Collection<?> tasks,String indent){
        if (tasks!=null)
        for (Object candidate : tasks){
            Node node=(Node)candidate;
            Task task=(Task)node.getImpl();
            logger.fine(indent + task.getWbsParentTask() + "->" + task);
            dump(task.getWbsChildrenNodes(),indent+"-");
        }
    }

	private transient BarClosure barClosureInstance = new BarClosure();
	public void moveInterval(Object eventSource, long start, long end, ScheduleInterval oldInterval) {
		moveInterval(eventSource, start, end, oldInterval, false);
	}
	public void consumeIntervals(IntervalConsumer consumer) {
		consumer.consumeInterval(new ScheduleInterval(getStart(),getEnd()));
	}


	public boolean equals(Object obj){
	    if (obj instanceof DataObject dataObject){
	        return getName().equals(dataObject.getName());
	    }
	    return false;
	}

	@Override
	public int hashCode() {
		// consistent with the name-only equals above
		String name = getName();
		return name == null ? 0 : name.hashCode();
	}
	Workspace workspace;
	private void writeObject(ObjectOutputStream s) throws IOException {
		workspace = (Workspace) createWorkspace(SavableToWorkspace.PERSIST);
	    s.defaultWriteObject();
	    hasKey.serialize(s);
	}
	private void readObject(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    s.defaultReadObject();
	    hasKey=HasKeyImpl.deserialize(s,this);
	    initializeFacades();
	    tasks = new LinkedList<>();
		objectEventManager = newObjectEventManager();
		objectSelectionEventManager = new ObjectSelectionEventManager();
		scheduleEventManager = newScheduleEventManager();
		eventBatchDepth = 0;
		eventBatchOwner = null;
		unbatchedPublication = false;
		additionalEventManagers = new ArrayList<>();
		undoBatchActivation = null;
		undoBatchCheckpoints = new ArrayList<>();
		multipleTransactionManager = new MultipleTransactionManager();
		multipleTransactionDepth = 0;
		deferredHierarchyParentUpdates = new IdentityHashMap<>();
		projectListenerList=new CopyOnWriteArrayList<>();
	    taskOutlines=new OutlineCollectionImpl(Settings.numHierarchies(),this);
	    barClosureInstance = new BarClosure();

	    // Issue #227: old .pod files deserialize `created` as null; keep the
	    // previous regenerated behavior so they still load.
	    if (created == null) created = new Date();
	    identityFacade.setCreated(created);

	}
	private void initializeFacades() {
		identityFacade = new IdentityFacade();
		baselineFacade = new BaselineFacade();
		subprojectFacade = new SubprojectFacade();
		scheduleFacade = new ScheduleFacade();
		taskAggregationFacade = new TaskAggregationFacade();
		taskLifecycleFacade = new TaskLifecycleFacade();
	}

	private void initSubprojectHandler() {
		try {
			subprojectHandler = (SubprojectHandler) Class.forName(Messages.getMetaString("SubprojectHandler")).getConstructor(Project.class).newInstance(this);
		} catch (Exception e) {
			ErrorLogger.log("SubprojectHandler initialization failed", e);
			logger.warning("SubprojectHandler not valid in meta.properties");
			throw new IllegalStateException("SubprojectHandler could not be initialized from meta.properties", e);
		}
	}
	public void postDeserialization(){
		lastDeserialized = this;
		initSubprojectHandler();	    //this is created transiently
	    setSchedulingAlgorithm(new CriticalPath(this)); // Critical path needs objectEventManager

		bindAssignmentOutlines();

		initializeDefaultOutline();
		setInitialized(true);
		setGroupDirty(false);
	    if (workspace != null)
	    	restoreWorkspace(workspace, SavableToWorkspace.PERSIST);
	    if (calendarOption == null)
			calendarOption = CalendarOption.getDefaultInstance().copy();
		if (durationDefaults == null)
			durationDefaults = DurationDefaults.PRODUCT_DEFAULTS;

	}

	public void addEndSentinelDependency(Task task) {
		if (!task.isInSubproject())  // subprojects have fixed dates, and their children do not depend on master project's sentinels
			schedulingAlgorithm.addEndSentinelDependency(task);
	}
	public boolean removeEndSentinelDependency(Task task) {
		if (!task.isInSubproject())  // subprojects have fixed dates, and their children do not depend on master project's sentinels
			return schedulingAlgorithm.removeEndSentinelDependency(task);
		return false;
	}
	public void addStartSentinelDependency(Task task) {
		if (!task.isInSubproject())  // subprojects have fixed dates, and their children do not depend on master project's sentinels
			schedulingAlgorithm.addStartSentinelDependency(task);
	}
	public boolean removeStartSentinelDependency(Task task) {
		if (!task.isInSubproject())  // subprojects have fixed dates, and their children do not depend on master project's sentinels
			return schedulingAlgorithm.removeStartSentinelDependency(task);
		return false;
	}

	/**
	 * @param date
	 */
	public void setEndConstraint(long date) {
		if (civilFinishDay != null && civilFinishDay.anchor() != date) civilFinishDay = null;
		schedulingAlgorithm.setEndConstraint(date);
	}
	/**
	 * @param date
	 */
	public void setStartConstraint(long date) {
		schedulingAlgorithm.setStartConstraint(date);
	}
	/**
	 * @return Returns the forward.
	 */
	public boolean isForward() {
		return forward;
	}

	/** True when tasks the user creates in this project start manually scheduled. */
	@Override
	public boolean isNewTasksManual() {
		return newTasksManual;
	}

	@Override
	public void setNewTasksManual(boolean newTasksManual) {
		if (this.newTasksManual == newTasksManual)
			return;
		this.newTasksManual = newTasksManual;
		setGroupDirty(true);
	}

	/** Restores the saved "New tasks created" option while opening a file, without dirtying the document. */
	public void restoreNewTasksManual(boolean newTasksManual) {
		this.newTasksManual = newTasksManual;
	}
	/**
	 * @param forward The forward to set.
	 */
	public void setForward(boolean forward) {
		if (forward) civilFinishDay = null;
		if (forward == this.forward)
			return;
		this.forward = forward;
		for (Task task : tasks)
			task.setForward(forward);
		markAllTasksAsNeedingRecalculation(false);
		schedulingAlgorithm.setForward(forward);
		schedulingAlgorithm.reset();
		schedulingAlgorithm.calculate(true);
	}

	public void fireUpdateEvent(Object source, Object object) {
		if (isInitialized())
			objectEventManager.fireUpdateEvent(source,object);
	}

	int getCalculationStateCount() {
		if (schedulingAlgorithm == null)
			return 0;
		return schedulingAlgorithm.getCalculationStateCount();
	}
	/**
	 * @return Returns the multipleTransactionManager.
	 */
	public final MultipleTransactionManager getMultipleTransactionManager() {
		return multipleTransactionManager;
	}
	public int fireMultipleTransaction(int id, boolean begin) {
		if (begin) {
			int transactionId = multipleTransactionManager.fire(this, id, true);
			multipleTransactionDepth++;
			return transactionId;
		}
		if (multipleTransactionDepth == 1 && canPublishUnbatched()) {
			// The final end recalculates; take the mutation barrier before the scheduler's monitor.
			runModelMutation(markApplied -> {
				unbatchedPublication = true;
				endMultipleTransaction(id);
				return false;
			});
			return id;
		}
		return endMultipleTransaction(id);
	}

	private int endMultipleTransaction(int id) {
		Throwable failure = null;
		if (multipleTransactionDepth == 1) {
			try { flushDeferredHierarchyParentUpdates(); }
			catch (Throwable current) { failure = current; }
		}
		try { multipleTransactionManager.fire(this, id, false); }
		catch (Throwable current) {
			if (failure == null) failure = current;
			else failure.addSuppressed(current);
		} finally {
			if (multipleTransactionDepth > 0) multipleTransactionDepth--;
		}
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
		if (failure != null) throw new IllegalStateException("Project transaction completion failed", failure);
		return id;
	}

	private void flushDeferredHierarchyParentUpdates() {
		if (deferredHierarchyParentUpdates.isEmpty()) return;
		Map<Task, HierarchyParentUpdate> updates = new IdentityHashMap<>(deferredHierarchyParentUpdates);
		deferredHierarchyParentUpdates.clear();
		for (Map.Entry<Task, HierarchyParentUpdate> entry : updates.entrySet())
			applyHierarchyParentUpdate(entry.getKey(), entry.getValue());
	}

	private void applyHierarchyParentUpdates(Map<Task, Node> changedParents, Object eventSource) {
		for (Map.Entry<Task, Node> entry : changedParents.entrySet())
			applyHierarchyParentUpdate(entry.getKey(), new HierarchyParentUpdate(entry.getValue(), eventSource));
	}

	private void applyHierarchyParentUpdate(Task parentTask, HierarchyParentUpdate update) {
		Node parentNode = update.node();
		parentTask.setWbsChildrenNodes(taskOutlines.getDefaultOutline().getHierarchy().getChildren(parentNode));
		parentTask.restrictToValidConstraintType();
		parentTask.markAllDependentTasksAsNeedingRecalculation(true);
		taskOutlines.getDefaultOutline().getHierarchy().visitAll(parentNode, arg -> {
			Node visitedNode = (Node) arg;
			if (visitedNode.getImpl() instanceof Task visitedTask)
				DependencyService.getInstance().removeAnyDependencies(visitedTask, parentTask, update.eventSource());
		});
	}

	private record HierarchyParentUpdate(Node node, Object eventSource) { }


	private void repairTasks() {
		int repairedAssignments = 0;
		for (Task candidate : tasks) {
			NormalTask task = (NormalTask) candidate;
			if (task.validateConstraints())
				addRepaired(task);
			if (task.getAssignments().isEmpty()) {
				Assignment ass = task.addDefaultAssignment();
				ass.setDirty(true);
				task.setDirty(true);
				// Missing assignments are a recoverable legacy/import condition: the
				// default assignment restores a schedulable task.  Keep this visible
				// as a warning rather than reporting a simulated exception at SEVERE,
				// which made valid POD/MPO repair look like data loss.
				repairedAssignments++;
				logger.fine("added default ass for " + task);
				addRepaired(task);
			}
		}
		if (repairedAssignments > 0)
			logger.log(java.util.logging.Level.WARNING,
					"Repaired {0} task(s) with no assignments during project initialization",
					repairedAssignments);
	}
	public void setAllTasksAsUnchangedFromPersisted(boolean justSaved) {
		getTaskOutline().getHierarchy().visitAll(o -> {
			Node node=(Node)o;
			if (node.getImpl() instanceof NormalTask task){
				task.setDirty(false);
				task.setLastSavedStart(task.getStart());
				task.setLastSavedFinish(task.getEnd());
				for (Association association : task.getAssignments())
					((Assignment) association).setDirty(false);

				for (Association association : task.getDependencyList(true))
					((Dependency) association).setDirty(false);

				Node parent=(Node)node.getParent();
				if (parent==null||parent.isRoot()) task.setLastSavedParentId(-1L);
				else task.setLastSavedParentId(((Task)parent.getImpl()).getUniqueId());
				task.setLastSavedPosistion(parent.getIndex(node));
			}
		});


		if (!justSaved && repaired != null) {
			for (Task repairedTask : repaired) {
				NormalTask task = (NormalTask) repairedTask;
				task.setTaskAssignementAndPredsDirty();
			}
		    repaired = null;
		}
	}
	void addRepaired(Task t) {
		if (repaired == null)
			repaired = new LinkedList<>();
		repaired.add(t);
	}
	public void markAllTasksAsNeedingRecalculation(boolean invalidateSchedules) {
		int nextStateCount = getCalculationStateCount()+1;
		for (Object obj : tasks) {
			Task task = (Task) obj;
			task.setCalculationStateCount(nextStateCount);
			if (invalidateSchedules)
				task.invalidateSchedules();
		}
		getSchedulingAlgorithm().initEarliestAndLatest();
	}
	public void setAllChildrenDirty(boolean dirty) { // used when changing field dirties all tasks
		for (Object obj : tasks) {
			((Task) obj).setDirty(dirty);
		}
	}
	public void setAllDirty() {
		setDirty(true);
		setGroupDirty(true);
		for (Object obj : tasks) {
			NormalTask task = (NormalTask) obj;
			task.setDirty(false);
			for (Object aObj : task.getAssignments())
				((Assignment) aObj).setDirty(true);
			for (Object dObj : task.getDependencyList(true))
				((Dependency) dObj).setDirty(true);
		}
	}

	ConstraintType.Kind getDefaultConstraintTypeKind(){
		return isForward() ? ConstraintType.Kind.ASAP : ConstraintType.Kind.ALAP;
	}
	public WorkCalendar getDefaultCalendar() {
		return getWorkCalendar();
	}

	public void setWork(long work, FieldContext fieldContext) {
	}
	public void setRemainingWork(long work, FieldContext fieldContext) {
	}
	public void setActualWork(long work, FieldContext fieldContext) {
	}
    public SchedulingAlgorithm getSchedulingAlgorithm() {
        return schedulingAlgorithm;
    }
	public void setSchedulingAlgorithm(SchedulingAlgorithm schedulingAlgorithm) {
		if (this.schedulingAlgorithm != null) {
			removeObjectListener(this.schedulingAlgorithm);
			getMultipleTransactionManager().removeListener(this.schedulingAlgorithm);
		}
		this.schedulingAlgorithm = schedulingAlgorithm;
		addObjectListener(schedulingAlgorithm);
		getMultipleTransactionManager().addListener(schedulingAlgorithm);
	}
	public boolean isReadOnlyWork(FieldContext fieldContext) {
		return true;
	}
	public boolean isReadOnlyActualWork(FieldContext fieldContext) {
		return true;
	}
	public boolean isReadOnlyRemainingWork(FieldContext fieldContext) {
		return true;
	}

	public void setFixedCost(double fixedCost, FieldContext fieldContext) {
	}

	public boolean isReadOnlyFixedCost(FieldContext fieldContext) {
		return true;
	}

		public boolean isLabor() {
			return true;
		}

	public final long getStartDate() {
		return getStart();
	}

	public final void setStartDate(long start) {
		applyStartDate(start, true);
	}

	/** File projection, not a user-entered project date. */
	public final void setImportedStartDate(long start) {
		applyStartDate(start, false);
	}

	private void applyStartDate(long start, boolean authored) {
		start = getEffectiveWorkCalendar().adjustInsideCalendar(start,false);
		long newStart = start;
		runAtomicModelCommand(markApplied -> {
			Object projectState = backupDetail();
			List<TaskScheduleState> taskStates = captureTaskScheduleStates();
			try {
				markApplied.run();
				setStart(newStart);
				getSchedulingAlgorithm().setStartConstraint(newStart);
				// Project Information edits recalculate immediately after changing the boundary.
				recalculate();
				if (authored) recordNativeScheduleInput(newStart);
				return null;
			} catch (RuntimeException | Error failure) {
				restoreScheduleState(projectState, taskStates, failure);
				throw failure;
			}
		}, ignored -> true, value -> value);
	}

	public final boolean isReadOnlyStartDate(FieldContext fieldContext) {
		return getSchedulingAlgorithm() == null || !getSchedulingAlgorithm().isForward();
	}

	/** Editable backward planning boundary, or the calculated finish of a forward project. */
	public final long getFinishDate() {
		return !isForward() && schedulingAlgorithm != null ? schedulingAlgorithm.getEndConstraint() : getEnd();
	}
	public void setFinishDate(long finish) {
		setFinishDate(finish, null);
	}

	public void setFinishDate(long finish, CivilFinishDay marker) {
		if (marker != null && (isForward() || marker.anchor() != finish))
			throw new IllegalArgumentException("Civil finish provenance does not match the backward finish");
		finish = getEffectiveWorkCalendar().adjustInsideCalendar(finish,true);
		long newFinish = finish;
		runAtomicModelCommand(markApplied -> {
			Object projectState = backupDetail();
			List<TaskScheduleState> taskStates = captureTaskScheduleStates();
			try {
				markApplied.run();
				setEnd(newFinish);
				getSchedulingAlgorithm().setEndConstraint(newFinish);
				restoreCivilFinishDay(marker);
				recalculate();
				return null;
			} catch (RuntimeException | Error failure) {
				restoreScheduleState(projectState, taskStates, failure);
				throw failure;
			}
		}, ignored -> true, value -> value);
	}

	private List<TaskScheduleState> captureTaskScheduleStates() {
		List<TaskScheduleState> states = new ArrayList<>(tasks.size());
		for (Task task : tasks) {
			TaskSchedule schedule = task.getCurrentSchedule();
			states.add(new TaskScheduleState(task, task.backupDetail(), task.isDirty(),
				schedule.getStart(), schedule.getFinish(), schedule.isForward()));
		}
		return states;
	}

	private void restoreScheduleState(Object projectState, List<TaskScheduleState> taskStates, Throwable failure) {
		try {
			restoreDetail(this, projectState, false);
			for (TaskScheduleState state : taskStates) {
				state.task().restoreDetail(this, state.detail(), false);
				TaskSchedule schedule = state.task().getCurrentSchedule();
				schedule.setForward(state.forward());
				schedule.setStart(state.start());
				schedule.setFinish(state.finish());
				state.task().setDirty(state.dirty());
			}
		} catch (RuntimeException | Error rollbackFailure) {
			if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
		}
	}

	private record TaskScheduleState(Task task, Object detail, boolean dirty, long start, long finish, boolean forward) { }

	public boolean isReadOnlyFinishDate(FieldContext fieldContext) {
		return getSchedulingAlgorithm() == null || getSchedulingAlgorithm().isForward();
	}
	/** The current date of the project: the chosen one, or else today, as in Microsoft Project. */
	public final long getCurrentDate() {
		return currentDate != 0 ? currentDate : today();
	}
	/**
	 * Today's date is not stored: choosing it, or writing the shown default back (an unchanged dialog field, an
	 * undo), lets the project keep following today.
	 */
	public final void setCurrentDate(long currentDate) {
		this.currentDate = DateTime.dayFloor(currentDate) == today() ? 0 : currentDate;
	}
	/** Replaces the clock that tells today's date, for tests. */
	public final void setCurrentDateClock(java.time.Clock clock) {
		currentDateClock = clock;
	}
	/** Capture the owning document's values before dispatching work to another thread. */
	public final ProjectContext context() {
		CalendarOption option = calendarOption == null ? CalendarOption.getDefaultInstance() : calendarOption;
		return ProjectContext.capture(option, getDurationDefaults(), java.util.Locale.getDefault(),
			currentDateClock == null ? java.time.Clock.systemDefaultZone() : currentDateClock);
	}

	private long today() {
		return currentDateClock == null ? DateTime.midnightToday() : DateTime.midnightToday(currentDateClock);
	}

	public long getBaselineStart(int numBaseline) {
		return baselineFacade.getBaselineStart(numBaseline);
	}

	public long getBaselineFinish(int numBaseline) {
		return baselineFacade.getBaselineFinish(numBaseline);
	}

	public long getBaselineDuration(int numBaseline) {
		return baselineFacade.getBaselineDuration(numBaseline);
	}

	public long getActualStart() {
		return taskAggregationFacade.getActualStart();
	}

	public void setActualStart(long actualStart) {
	}

	public long getActualFinish() {
		return taskAggregationFacade.getActualFinish();
	}

	public long getStop() {
		return taskAggregationFacade.getStop();
	}

	public long getEarliestStop() {
		return taskAggregationFacade.getEarliestStop();
	}

	public void setActualFinish(long actualFinish) {
	}

	/** Actual duration = duration * percent complete, as for a summary task. */
	public long getActualDuration() {
		return DateTime.closestDate(getDuration() * getPercentComplete());
	}

	public void setActualDuration(long actualDuration) {
	}

	public long getRemainingDuration() {
		return getDuration() - getActualDuration();
	}

	public void setRemainingDuration(long remainingDuration) {
	}
	public double getPercentComplete() {
		return taskAggregationFacade.getPercentComplete();
	}
	public void setPercentComplete(double percentComplete) {
	}

	public void setDuration(long duration) {
		scheduleFacade.setDuration(duration);
	}
	public void setDuration(long duration, FieldContext fieldContext) {
		if (FieldContext.isTaskSheetUpdate(fieldContext)) {
			TaskSheetScheduleWorkflow.applyProjectDuration(this, duration);
			return;
		}
		setDuration(duration);
	}
	public long getElapsedDuration() {
		return Math.round(getEffectiveWorkCalendar().compare(getEnd(), getStart(),true) * context().workingDayFraction());
	}

	public long getDependencyStart() {
		return 0;
	}

	public void setDependencyStart(long dependencyStart) {
	}

	public long getResume() {
		return 0;
	}

	public void setResume(long resume) {
	}

	public void setStop(long stop) {
	}

	public void clearDuration() {
	}

	public void moveRemainingToDate(long date) {
	}

	public void moveInterval(Object eventSource, long start, long end, ScheduleInterval oldInterval, boolean isChild) {
		scheduleFacade.moveInterval(eventSource, start, end, oldInterval, isChild);
	}
	public void split(Object eventSource, long from, long to) {
	}
	public final boolean isDirty() {
		return isDirty;
	}
	public final void setDirty(boolean dirty) {
		this.isDirty = dirty;
		if (dirty)
			setGroupDirty(true);
	}

	public final boolean isGroupDirty() {
		return isGroupDirty;
	}

	/** The two flags that decide whether the project looks edited. */
	public record DirtyState(boolean dirty, boolean groupDirty) { }

	/** Captures the flags before an edit so a rollback can put both back. */
	public final DirtyState captureDirtyState() {
		return new DirtyState(isDirty, isGroupDirty);
	}

	/** Restores both flags; {@link #setDirty} alone cannot clear the group flag. */
	public final void restoreDirtyState(DirtyState state) {
		java.util.Objects.requireNonNull(state, "state");
		this.isDirty = state.dirty();
		setGroupDirty(state.groupDirty());
	}

	/** The one transition to the saved (clean) state. */
	public final void markSaved() {
		restoreDirtyState(new DirtyState(false, false));
	}

	/**
	 * Acknowledges a completed save only while its short, non-mutating witness
	 * still holds. Listener callbacks must not run under the mutation coordinator.
	 */
	public final boolean markSavedIfCurrent(java.util.function.BooleanSupplier isCurrent) {
		java.util.Objects.requireNonNull(isCurrent, "isCurrent");
		return ProjectMutationState.coordinated(() -> {
			if (!isCurrent.getAsBoolean()) return false;
			isDirty = false;
			clearGroupDirtyCoordinated();
			return true;
		});
	}

	private void clearGroupDirtyCoordinated() {
		if (!isGroupDirty) return;
		isGroupDirty = false;
		long publication = dirtyPublicationRevision;
		ProjectMutationState.publishAfterAllScopes(() -> {
			if (publication == dirtyPublicationRevision && !isGroupDirty)
				fireGroupDirtyChanged(this, true);
		});
	}

	// Some legacy field commands signal dirtiness without opening a model-mutation scope.
	private static final AtomicLongFieldUpdater<Project> DIRTY_PUBLICATION_REVISION =
		AtomicLongFieldUpdater.newUpdater(Project.class, "dirtyPublicationRevision");
	private transient volatile long dirtyPublicationRevision;

	final long getDirtyPublicationRevision() {
		return dirtyPublicationRevision;
	}

	/** Publishes one projected field command to its exact persisted owner, alongside the display document. */
	final void commitProjectedTaskFields(boolean revisionCovered) {
		DirtyState previous = captureDirtyState();
		long previousPublication = dirtyPublicationRevision;
		CommandRollback.beforeRestore(() -> {
			// No transient dirty notification may escape a rollback of the enclosing command.
			isDirty = previous.dirty();
			isGroupDirty = previous.groupDirty();
			DIRTY_PUBLICATION_REVISION.set(this, previousPublication);
		});
		if (revisionCovered) {
			markGroupDirtyCoordinated();
		} else {
			try (var mutation = getMutationState().begin()) {
				markGroupDirtyCoordinated();
				mutation.commit(true);
			}
		}
	}

	/** Publishes verified selected-assignment dirtiness after the model mutation coordinator releases. */
	final void markGroupDirtyAfterAssignmentValidation() {
		markGroupDirtyCoordinated();
	}

	/** Marks the group dirty inside the mutation coordinator; notifies listeners after release. */
	private void markGroupDirtyCoordinated() {
		boolean wasDirty = isGroupDirty;
		isGroupDirty = true;
		long revision = DIRTY_PUBLICATION_REVISION.incrementAndGet(this);
		if (!wasDirty) ProjectMutationState.publishAfterAllScopes(() -> {
			if (revision == dirtyPublicationRevision && isGroupDirty)
				fireGroupDirtyChanged(this, false);
		});
	}

	public final void setGroupDirty(boolean isGroupDirty) {
		boolean old=this.isGroupDirty;
		this.isGroupDirty = isGroupDirty;
		if (isGroupDirty) DIRTY_PUBLICATION_REVISION.incrementAndGet(this);
		if (old!=isGroupDirty){
			fireGroupDirtyChanged(this, old);
		}
	}

	protected transient DataFactoryUndoController undoController;
	public DataFactoryUndoController getUndoController() {
		return undoController;
	}


	public void setUndoController(DataFactoryUndoController undoController) {
		this.undoController = undoController;
		if (undoController!=null) undoController.setDataFactory(this);
	}

	public static Predicate<Object> instanceofPredicate() {
		return Project.class::isInstance;
	}


	public void addPastedTask(Task task) {
		getSchedulingAlgorithm().addObject(task);
	}
	public Document invalidateCalendar() {
		markAllTasksAsNeedingRecalculation(false);
		return this;
	}
	@Override
	public Document getCalendarOwnerDocument() {
		return this;
	}

	public WorkCalendar getBaseCalendar() {
		return getWorkCalendar();
	}

	public void setBaseCalendar(WorkCalendar baseCalendar) throws CircularDependencyException {
		setWorkCalendar(baseCalendar);
	}

	public boolean fieldHideBaseCalendar(FieldContext fieldContext) {
		return false;
	}

	public boolean isJustModified(){
		return true;
	}

	public void setComplete(boolean complete) {
		ScheduleUtil.setComplete(this,complete);
	}
	public boolean isComplete() {
		return getPercentComplete() == 1.0D;
	}


	protected boolean master=false;
	protected boolean resourcePoolProject;
	public boolean isMaster() {
		return master;
	}

	public void setMaster(boolean master) {
		this.master = master;
	}

	public boolean isResourcePoolProject() {
		return resourcePoolProject;
	}

	public void setResourcePoolProject(boolean resourcePoolProject) {
		this.resourcePoolProject = resourcePoolProject;
	}

	public boolean isLocal() {
		return identityFacade.isLocal();
	}

	public void setLocal(boolean local) {
		identityFacade.setLocal(local);
	}

	public boolean isSavable() {
		return true;
	}


	protected transient boolean temporaryLocal;

	public boolean isTemporaryLocal() {
		return temporaryLocal;
	}

	public void setTemporaryLocal(boolean temporaryLocal) {
		this.temporaryLocal = temporaryLocal;
	}

	public boolean isLockable() {
		return !(temporaryLocal||isLocal());
	}

	public boolean applyTimesheet(Collection<?> fieldArray) {
		return applyTimesheet(fieldArray,System.currentTimeMillis());
	}
	public boolean applyTimesheet(Collection<?> fieldArray, long timesheetUpdateDate) {
		return TimesheetHelper.applyTimesheet(getTaskList(),fieldArray,timesheetUpdateDate);
	}
	public long getLastTimesheetUpdate() {
		return TimesheetHelper.getLastTimesheetUpdate(getTaskList());
	}

	public boolean isPendingTimesheetUpdate() {
		return TimesheetHelper.isPendingTimesheetUpdate(getTaskList());
	}

	public int getTimesheetStatus() {
		return TimesheetHelper.getTimesheetStatus(getTaskList());
	}
	public TimesheetStatus.Kind getTimesheetStatusKind() {
		return TimesheetHelper.getTimesheetStatusKind(getTaskList());
	}
	public String getTimesheetStatusName() {
		return TimesheetHelper.getStatusName(getTimesheetStatusKind());
	}

	public void rollbackUnvalidated(NodeModel nodeModel, Object object) {
	}

	public void initOutline(NodeModel nodeModel){}

	public final long getCompletedThrough	() {
		long start = getStart();
		if (start == 0)
			return 0;
		return getEffectiveWorkCalendar().add(start,getActualDuration(),true);
	}
	public final void setCompletedThrough(long completedThrough) {
	}

	public final boolean isOpenedAsSubproject() {
		return subprojectFacade.isOpenedAsSubproject();
	}

	public final void setOpenedAsSubproject(boolean openedAsSubproject) {
		subprojectFacade.setOpenedAsSubproject(openedAsSubproject);
	}

	private transient ExternalTaskManager externalTaskManager = null;
	private ExternalTaskManager getExternalTaskManager() {
		if (externalTaskManager == null)
			externalTaskManager = new ExternalTaskManager();
		return externalTaskManager;
	}
	int beginExternalTaskResolutionTransaction() { return getExternalTaskManager().beginResolutionTransaction(); }
	void commitExternalTaskResolutionTransaction(int checkpoint) { getExternalTaskManager().commitResolutionTransaction(checkpoint); }
	void rollbackExternalTaskResolutionTransaction(int checkpoint) { getExternalTaskManager().rollbackResolutionTransaction(checkpoint); }
	int retainedExternalTaskResolutionCount() { return getExternalTaskManager().retainedResolutionCount(); }
	public void addExternalTask(Task task) {
		getExternalTaskManager().add(task);
		task.markTaskAsNeedingRecalculation();
	}
	void collectExternalCloseInputs(Project other, List<ExternalTaskManager.CloseInput> inputs,
			Map<Project, Map<Long, Task>> taskIndex) {
		getExternalTaskManager().collectCloseInputs(this, other, inputs, taskIndex);
		other.getExternalTaskManager().collectCloseInputs(other, this, inputs, taskIndex);
	}

	public void handleExternalTasks(Project project, boolean opening, boolean saving) {
		getExternalTaskManager().handleExternalTasks(project,opening, saving);
		project.getExternalTaskManager().handleExternalTasks(this, opening,saving);

	}
	public boolean needsSaving() {
		return (isSavable() && isGroupDirty());
	}
	public long getEarliestStartingTask() {
		return subprojectFacade.getEarliestStartingTask();
	}
	public long getEarliestStartingTaskOrStart() {
		return subprojectFacade.getEarliestStartingTaskOrStart();
	}
	public long getLatestFinishingTask() {
		return subprojectFacade.getLatestFinishingTask();
	}

	public final Map<String, Object> getExtraFields() {
		if (extraFields == null)
			// LinkedHashMap preserves insertion order for stable POD serialization (issue #227)
			extraFields = new LinkedHashMap<>();
		return extraFields;
	}

	public final void setExtraFields(Map<String, Object> extraFields) {
		this.extraFields = extraFields;
	}

	public final Map<String, String> getCustomReportPresets() {
		if (customReportPresets == null)
			customReportPresets = new LinkedHashMap<>();
		return customReportPresets;
	}

	/** Detached snapshot of the exact editable report-preset values for the save receipt. */
	public Map<String, String> snapshotCustomReportPresets() {
		return ProjectMutationState.coordinated(() -> customReportPresets == null ? Map.of()
			: java.util.Collections.unmodifiableMap(new LinkedHashMap<>(customReportPresets)));
	}

	/** Runtime identity of one saved report, never written to MPO. */
	public static final class CustomReportPresetIdentity {
		private volatile boolean active = true;
		private CustomReportPresetIdentity() { }
		/** UndoManager queries significance under its own monitor: no model lock here. */
		public boolean isActive() { return active; }
	}

	public record CustomReportPresetVersion(CustomReportPresetIdentity identity, String encoded) { }

	private Map<String, CustomReportPresetIdentity> customReportPresetIdentities() {
		if (customReportPresetIdentities == null) customReportPresetIdentities = new LinkedHashMap<>();
		return customReportPresetIdentities;
	}

	public CustomReportPresetVersion customReportPresetVersion(String name) {
		return ProjectMutationState.coordinated(() -> {
			String value = getCustomReportPresets().get(name);
			return value == null ? null : new CustomReportPresetVersion(
				customReportPresetIdentities().computeIfAbsent(name, key -> new CustomReportPresetIdentity()), value);
		});
	}

	/** Edit an existing report, not a later report which happens to have its name. */
	public boolean replaceCustomReportPreset(String name, CustomReportPresetVersion expected, String encoded) {
		Objects.requireNonNull(encoded, "encoded");
		return ProjectMutationState.coordinated(() -> {
			CustomReportPresetVersion current = customReportPresetVersion(name);
			if (expected == null || current == null || current.identity() != expected.identity()
				|| !current.encoded().equals(expected.encoded())) return false;
			if (!encoded.equals(current.encoded())) {
				getCustomReportPresets().put(name, encoded);
				isDirty = true;
				markGroupDirtyCoordinated();
			}
			return true;
		});
	}

	private void retireCustomReportPresetIdentity(String name) {
		if (customReportPresetIdentities == null) return;
		CustomReportPresetIdentity retired = customReportPresetIdentities.remove(name);
		if (retired != null) retired.active = false;
	}

	/** Applies an authored new/replaced report preset. Importers restore the map without dirtying the document. */
	public void putCustomReportPreset(String name, String encoded) {
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(encoded, "encoded");
		ProjectMutationState.coordinated(() -> {
			Map<String, String> presets = getCustomReportPresets();
			if (!encoded.equals(presets.get(name))) {
				presets.put(name, encoded);
				retireCustomReportPresetIdentity(name);
				isDirty = true;
				markGroupDirtyCoordinated();
			}
		});
	}

	public void removeCustomReportPreset(String name) {
		ProjectMutationState.coordinated(() -> {
			Map<String, String> presets = getCustomReportPresets();
			if (presets.containsKey(name)) {
				presets.remove(name);
				retireCustomReportPresetIdentity(name);
				isDirty = true;
				markGroupDirtyCoordinated();
			}
		});
	}

	public GanttBarFormatOverrides getGanttBarFormatOverrides() {
		if (ganttBarFormatOverrides == null)
			ganttBarFormatOverrides = new GanttBarFormatOverrides();
		return ganttBarFormatOverrides;
	}

	public void setGanttBarFormatOverrides(GanttBarFormatOverrides ganttBarFormatOverrides) {
		this.ganttBarFormatOverrides = ganttBarFormatOverrides == null
				? new GanttBarFormatOverrides()
				: ganttBarFormatOverrides;
	}

	public final Hyperlink getDocumentFolderUrl() {
		return documentFolderUrl;
	}

	public final void setDocumentFolderUrl(Hyperlink documentFolderUrl) {
		this.documentFolderUrl = documentFolderUrl;
	}

	public final boolean isReadOnly() {
		return readOnly || contentUncertain;
	}

	/** Records a problem found while loading this project that the user should be told about. */
	public final void addLoadWarning(String message) {
		if (loadWarnings == null)
			loadWarnings = new ArrayList<>();
		loadWarnings.add(message);
	}

	/** Returns the unreported load warnings and clears them. */
	public final List<String> takeLoadWarnings() {
		if (loadWarnings == null)
			return new ArrayList<>();
		List<String> warnings = new ArrayList<>(loadWarnings);
		loadWarnings.clear();
		return warnings;
	}

	public final void setReadOnly(boolean readOnly) {
		this.readOnly = readOnly;
	}

	public final Collection<Object> getReferringSubprojectTasks() {
		return subprojectFacade.getReferringSubprojectTasks();
	}

	public final void setReferringSubprojectTasks(Collection<?> referringSubprojectTasks) {
		subprojectFacade.setReferringSubprojectTasks(referringSubprojectTasks);
	}

	public final Task getContainingSubprojectTask() {
		return subprojectFacade.getContainingSubprojectTask();
	}

	public final void setContainingSubprojectTask(Task subprojectTask) {
		subprojectFacade.setContainingSubprojectTask(subprojectTask);
	}

	public long getFinishOffset() {
		return EarnedValueCalculator.getInstance().getFinishOffset(this);
	}

	public long getStartOffset() {
		return EarnedValueCalculator.getInstance().getStartOffset(this);
	}

	public double getRisk() {
		return risk;
	}

	public void setRisk(double risk) {
		this.risk = risk;
	}

	/** @deprecated use {@link #getProjectTypeKind()} for typed access. */
	@Deprecated
	public int getProjectType() {
		return projectType;
	}

	/** @deprecated use {@link #setProjectTypeKind(ProjectType.Kind)} for typed access. */
	@Deprecated
	public void setProjectType(int projectType) {
		this.projectType = projectType;
	}

	/** @deprecated use {@link #getExpenseKind()} for domain logic. */
	@Deprecated
	public int getExpenseType() {
		return expenseType;
	}

	/** @deprecated use {@link #setExpenseKind(ExpenseType.Kind)} for domain logic. */
	@Deprecated
	public void setExpenseType(int budgetType) {
		this.expenseType = budgetType;
	}

	@Override
	public ExpenseType.Kind getEffectiveExpenseKind() {
		return getExpenseKind();
	}

	/** @deprecated use {@link #getEffectiveExpenseKind()} for typed access. */
	@Deprecated
	public int getEffectiveExpenseType() {
		return getExpenseType();
	}

	public String getDivision() {
		return division;
	}

	public void setDivision(String division) {
		this.division = division;
	}

	public String getGroup() {
		return group;
	}

	public void setGroup(String group) {
		this.group = group;
	}

	/** @deprecated use {@link #getProjectStatusKind()} for typed access. */
	@Deprecated
	public int getProjectStatus() {
		return projectStatus;
	}

	/** @deprecated use {@link #setProjectStatusKind(ProjectStatus.Kind)} for typed access. */
	@Deprecated
	public void setProjectStatus(int projectStatus) {
		this.projectStatus = projectStatus;
	}
	public ImageLink getBudgetStatusIndicator() {
		return EarnedValueCalculator.getInstance().getBudgetStatusIndicator(getCpi(null));
	}

	public ImageLink getScheduleStatusIndicator() {
		return EarnedValueCalculator.getInstance().getScheduleStatusIndicator(getSpi(null));
	}

	public Object backupDetail() {
		return scheduleFacade.backupDetail();
	}

	public void restoreDetail(Object source,Object detail,boolean isChild) {
		scheduleFacade.restoreDetail(source, detail, isChild);
	}

	public boolean containsAssignments(){return true;}

	public static final class ProjectBackup {
		private final long start;
		private final long end;

		private final Long nativeScheduleInput;

		private final long endConstraint;

		private final CivilFinishDay civilFinishDay;

		private ProjectBackup(long start, long end, long endConstraint, Long nativeScheduleInput,
				CivilFinishDay civilFinishDay) {
			this.civilFinishDay = civilFinishDay;
			this.endConstraint = endConstraint;
			this.nativeScheduleInput = nativeScheduleInput;
			this.start = start;
			this.end = end;
		}

		public long getStart() {
			return start;
		}

		public long getEnd() {
			return end;
		}
	}


	public void beginUndoUpdate(){
		if (undoController!=null) undoController.beginUpdate();
	}
	public void endUndoUpdate(){
		if (undoController!=null) undoController.endUpdate();
	}

	public boolean renumber(boolean localOnly){
		boolean r=false;
		long uniqueId=getUniqueId();
        for (Iterator<Task> i=getTaskOutlineIterator();i.hasNext();){
            NormalTask task=(NormalTask)i.next(); //ResourceImpl to have the EnterpriseResource link
            if (task.getProjectId() != uniqueId) // skip if in another project
            	continue;

            r|=task.renumber(localOnly);
        }
		r|=identityFacade.renumber(localOnly);
		if (!r) return false;
		uniqueId=getUniqueId();
        for (Iterator<Task> i=getTaskOutlineIterator();i.hasNext();){
            NormalTask task=(NormalTask)i.next();
            task.setProjectId(uniqueId);
        }
        return true;
	}

	protected transient int accessControlPolicy;
	public int getAccessControlPolicy() {
		return accessControlPolicy;
	}

	public void setAccessControlPolicy(int accessControlPolicy) {
		this.accessControlPolicy = accessControlPolicy;
	}


	public Date getCreationDate() {
		return creationDate;
	}

	public void setCreationDate(Date creationDate) {
		this.creationDate = creationDate;
	}

	public Date getLastModificationDate() {
		return lastModificationDate;
	}

	public void setLastModificationDate(Date lastModificationDate) {
		this.lastModificationDate = lastModificationDate;
	}

/**
 * Automatically link all siblings at all levels
 * A condition can be applied. The condition tests the task and sees whether it can be a successor task ornot
 * @param parent - should be null if whole project
 */
	public void linkAllSiblings(Node parent, Predicate<Object> canBeSuccessorCondition, Object eventSource) {
		List<Node> children = getTaskModel().getChildren(parent);

		if (children == null)
			return;
		try {
			DependencyService.getInstance().connect(NodeList.nodeListToImplList(children, NotAssignmentFilter.getInstance()),eventSource,canBeSuccessorCondition);
		} catch (InvalidAssociationException e) {
			ErrorLogger.log("Invalid association while linking siblings", e);
		}
		for (Node n : children) // recursively do children
			linkAllSiblings(n,canBeSuccessorCondition,eventSource);

	}
	public List<NormalTask> getRootTasks() {
		List<Node> children = getTaskModel().getChildren(null);
		List<Object> impls = NodeList.nodeListToImplList(children);
		List<NormalTask> tasks = new ArrayList<>(impls.size());
		for (Object impl : impls) {
			tasks.add((NormalTask) impl);
		}
		return tasks;
	}
	public boolean hasSummaryEnvelope() {
		return summaryEnvelope != null && summaryEnvelope.hasAnyManualValue();
	}
	public SummaryEnvelope getSummaryEnvelope() {
		if (summaryEnvelope == null)
			summaryEnvelope = new SummaryEnvelope();
		return summaryEnvelope;
	}
	public void clearSummaryEnvelopePart(SummaryEnvelopePart part) {
		getSummaryEnvelope().clearPart(part);
	}
	public RollupSpan calculateRollupSpan() {
		return scheduleFacade.calculateRollupSpan();
	}

	public List<Resource> getRootResources() {
		List<Node> children = getResourceModel().getChildren(null);
		List<Object> impls = NodeList.nodeListToImplList(children);
		List<Resource> resources = new ArrayList<>(impls.size());
		for (Object impl : impls) {
			resources.add((Resource) impl);
		}
		return resources;
	}

	public boolean isCriticalPathJustChanged() {
		return ((CriticalPath)getSchedulingAlgorithm()).isCriticalPathJustChanged();
	}

	public int getBenefit() {
		return benefit;
	}

	public void setBenefit(int benefit) {
		this.benefit = benefit;
	}

	public double getNetPresentValue() {
		return netPresentValue;
	}

	public void setNetPresentValue(double netPresentValue) {
		this.netPresentValue = netPresentValue;
	}

	// A chooser filename is allowed to be an alias; never re-resolve it to identify the model already on screen.
	private record OpenedFileBinding(OpenProjectFileIdentity identity, SelectedSidecarIdentity selectedSidecar) { }
	private transient volatile OpenedFileBinding openedFileBinding;
	protected transient String fileName;

	public OpenProjectFileIdentity getOpenedFileIdentity() {
		OpenedFileBinding binding = openedFileBinding;
		return binding == null ? null : binding.identity();
	}

	public SelectedSidecarIdentity getOpenedSelectedSidecarIdentity() {
		OpenedFileBinding binding = openedFileBinding;
		return binding == null ? null : binding.selectedSidecar();
	}

	public void setOpenedFileIdentity(OpenProjectFileIdentity identity) {
		setOpenedFileIdentity(identity, null);
	}

	public void setOpenedFileIdentity(OpenProjectFileIdentity identity, SelectedSidecarIdentity selectedSidecar) {
		this.openedFileBinding = identity == null ? null : new OpenedFileBinding(identity, selectedSidecar);
	}
	/** The UID the opened file was saved with; the running document may use one derived from its path instead. */
	private transient long savedUniqueId;

	public void setSavedUniqueId(long savedUniqueId) {
		this.savedUniqueId = savedUniqueId;
	}

	/** Whether {@code uid}, recorded earlier by another document, can mean this one. Zero means no UID was recorded. */
	public boolean isKnownByUniqueId(long uid) {
		return uid != 0L && (uid == getUniqueId() || uid == savedUniqueId);
	}
	protected transient CollaborationSession collaborationSession;
	protected transient WorkspaceSetting collaborationWorkspace;
	public String getFileName(){
		return fileName;
	}
	public String getGuessedFileName(){
		if (fileName!=null) return fileName;
		String name=getName();
		if (name==null) return null;
		return getName()+"."+FileHelper.getFileExtension(fileType);
	}
	public void setFileName(String fileName){
		this.fileName=fileName;
		if (fileName!=null){
			setFileType(FileHelper.getFileType(fileName));
			refreshSubprojectReferenceMetadata();
		}
	}

	/** Rebase portable child paths once a formerly untitled master receives its save target. */
	private void refreshSubprojectReferenceMetadata() {
		if (getTaskOutline() == null)
			return;
		for (Iterator<?> tasks = getTaskOutlineIterator(); tasks.hasNext();) {
			Object value = tasks.next();
			if (value instanceof SubProj reference)
				SubprojectReferenceMetadata.record(this, reference, reference.getSubproject());
		}
	}
	public String getTitle(){
		return formatTitle(getName(), fileName);
	}

	static String formatTitle(String name, String fileName) {
		if (name == null || name.isBlank()) return fileName == null ? "" : fileName;
		if (fileName == null || fileName.isBlank()) return name;
		return name + " - " + fileName;
	}

	protected transient int fileType=FileHelper.MPO_FILE_TYPE;

	public int getFileType() {
		return fileType;
	}

	public void setFileType(int fileType) {
		this.fileType = fileType;
	}
	public CollaborationSession getCollaborationSession() {
		return collaborationSession;
	}
	public void setCollaborationSession(CollaborationSession collaborationSession) {
		this.collaborationSession = collaborationSession;
	}
	public WorkspaceSetting getCollaborationWorkspace() {
		return collaborationWorkspace;
	}
	public void setCollaborationWorkspace(WorkspaceSetting collaborationWorkspace) {
		this.collaborationWorkspace = collaborationWorkspace;
	}

	public void setBoundsAfterReadProject() {
		getSchedulingAlgorithm().setEarliestAndLatest(getStart(), getEnd());
		fireScheduleChanged(this,ScheduleEvent.SCHEDULE);
	}

	public void setAllTasksInSubproject(boolean b, Project masterProject) {
		if (masterProject == null)
			return;
		for (Task task : new ArrayList<>(tasks)) {
			task.setInSubproject(b);
			if (b) {
				task.setProject(masterProject);
				if (!masterProject.getTasks().contains(task))
					masterProject.add(task);
			} else {
				masterProject.getTasks().remove(task);
				task.setProject(this);
			}
		}
	}

	public void setAllNodesInSubproject(boolean b) {
		for (int outline = 0; outline < Settings.numHierarchies(); outline++) {
			NodeModel nodeModel = getTaskOutline(outline);
			if (nodeModel == null)
				continue;
			for (Iterator<Node> iterator = nodeModel.iterator(); iterator.hasNext();)
				iterator.next().setSubprojectLevel(b ? 1 : 0);
		}
	}

	public SubprojectHandler getSubprojectHandler() {
		return subprojectHandler;
	}

	public long getReferringSubprojectTaskDependencyDate() {
		return subprojectHandler.getReferringSubprojectTaskDependencyDate();
	}

	public String getSubprojectOf() {
		return subprojectFacade.getSubprojectOf();
	}
	public void resetRoles(boolean publicRoles) {
		try {
			Class.forName(Messages.getMetaString("ProjectRoleManager")).getDeclaredMethod("resetRoles", Project.class, Boolean.class).invoke(null, this, publicRoles);
		} catch (Exception e) {
			ErrorLogger.log("ProjectRoleManager initialization failed", e);
			logger.warning("ProjectRoleManager not valid in meta.properties");
			throw new IllegalStateException("ProjectRoleManager could not be reset from meta.properties", e);
		}
	}

	public class Workspace implements WorkspaceSetting {
		private static final long serialVersionUID = 6909144693873463556L;
		WorkspaceSetting spreadsheetWorkspace;
		HashMap<String, String> fieldAliasMap = new HashMap<>();
		// Frozen workspace payload for legacy files and sidecars; not used by printing.
		PrintSettings printSettings;
		CalendarOption calendarOption;

	}
	public transient SpreadSheetFieldArray fieldArray = null;
	// Keep the imported value opaque for legacy workspace round trips only.
	private transient PrintSettings legacyWorkspacePrintSettings;
	public transient CalendarOption calendarOption = null;
	// Persisted native projects carry these defaults in their MSPDI Project header.
	// Keep the object transient so the frozen POD serialization descriptor is unchanged.
	private transient DurationDefaults durationDefaults;
	// Stored in the MPO/MSPDI header; transient preserves the frozen POD descriptor.
	private transient java.time.LocalTime defaultStartTime;
	private transient java.time.LocalTime defaultFinishTime;

	public java.time.LocalTime getDefaultStartTime() { return defaultStartTime; }
	public java.time.LocalTime getDefaultFinishTime() { return defaultFinishTime; }
	public void setDefaultTimes(java.time.LocalTime start, java.time.LocalTime finish) {
		defaultStartTime = start;
		defaultFinishTime = finish;
		if (start != null || finish != null) {
			calendarOption = (calendarOption == null ? CalendarOption.getDefaultInstance() : calendarOption).copy();
			if (start != null)
				calendarOption.setDefaultStartTime(optionCalendar(calendarOption.getDefaultStartTime(), start));
			if (finish != null)
				calendarOption.setDefaultEndTime(optionCalendar(calendarOption.getDefaultEndTime(), finish));
		}
	}

	private static java.util.GregorianCalendar optionCalendar(java.util.GregorianCalendar original, java.time.LocalTime time) {
		java.util.GregorianCalendar result = original == null ? new java.util.GregorianCalendar()
			: (java.util.GregorianCalendar) original.clone();
		result.set(java.util.Calendar.HOUR_OF_DAY, time.getHour());
		result.set(java.util.Calendar.MINUTE, time.getMinute());
		result.set(java.util.Calendar.SECOND, time.getSecond());
		result.set(java.util.Calendar.MILLISECOND, 0);
		return result;
	}

	public DurationDefaults getDurationDefaults() {
		if (durationDefaults == null)
			durationDefaults = DurationDefaults.PRODUCT_DEFAULTS;
		return durationDefaults;
	}

	public void setDurationDefaults(DurationDefaults durationDefaults) {
		this.durationDefaults = java.util.Objects.requireNonNull(durationDefaults, "durationDefaults");
	}

	/** Restores declared file units and keeps the activated compatibility converter source-owned. */
	public final void restoreImportedDurationDefaults(DurationDefaults defaults) {
		setDurationDefaults(defaults);
		CalendarOption option = calendarOption == null ? CalendarOption.getNewInstance() : calendarOption.copy();
		option.setCalendarHoursPerDay(defaults.minutesPerDay() / 60D);
		option.setHoursPerWeek(defaults.minutesPerWeek() / 60D);
		option.setDaysPerMonth(defaults.daysPerMonth());
		calendarOption = option;
	}

	public CalendarOption getCalendarOption() {
		return calendarOption;
	}

	/**
	 * Makes the calendar options of the project that is being opened the global ones, the way the
	 * application does when a document becomes current; without a project the defaults apply.
	 * The application and the tests' OpenedProjectContext both call this one method.
	 */
	public static void activateCalendarOption(Project project) {
		CalendarOption option = project == null ? CalendarOption.getDefaultInstance() : project.getCalendarOption();
		if (option != null) {
			CalendarOption.setInstance(option);
		}
	}

	public void setCalendarOption(CalendarOption calendarOption) {
		this.calendarOption = calendarOption;
		if (calendarOption != null) {
			durationDefaults = getDurationDefaults().withCalendar(calendarOption);
			defaultStartTime = optionTime(calendarOption.getDefaultStartTime());
			defaultFinishTime = optionTime(calendarOption.getDefaultEndTime());
		}
		setGroupDirty(true);
	}

	private static java.time.LocalTime optionTime(java.util.Calendar time) {
		return time == null ? null : java.time.LocalTime.of(time.get(java.util.Calendar.HOUR_OF_DAY),
			time.get(java.util.Calendar.MINUTE), time.get(java.util.Calendar.SECOND));
	}

	public void restoreWorkspace(WorkspaceSetting w, int context) {
		Workspace ws = (Workspace) w;
		if (ws.spreadsheetWorkspace != null) {
			fieldArray=SpreadSheetFieldArray.restore(ws.spreadsheetWorkspace, getName(), context);
		}
		if (ws.printSettings != null)
			legacyWorkspacePrintSettings = ws.printSettings;

		if (ws.fieldAliasMap != null)
			FieldDictionary.setAliasMap(ws.fieldAliasMap);
		if (ws.calendarOption != null) {
			calendarOption = ws.calendarOption;
			CalendarOption.setInstance(calendarOption);
		}

	}
	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
		if (Environment.isClientSide()){
			if (fieldArray != null)
				ws.spreadsheetWorkspace = fieldArray.createWorkspace(context);
			ws.printSettings = legacyWorkspacePrintSettings;
			if (calendarOption != null)
				ws.calendarOption = calendarOption;
		}
		ws.fieldAliasMap = FieldDictionary.getAliasMap();
		return ws;
	}

	public SpreadSheetFieldArray getFieldArray() {
		return fieldArray;
	}

	public void setFieldArray(SpreadSheetFieldArray fieldArray) {
		this.fieldArray = fieldArray;
	}

	public void forTasks(Consumer<Object> c){
		for (Iterator<Task> i=getTaskOutlineIterator();i.hasNext();){
			c.accept(i.next());
		}
	}

	private class TaskIterator implements Iterator<Task>{
		private Iterator<?> iterator;
		private Node outlineRoot;
		private Task next=null;
		private Task nextElement(){
			while (iterator.hasNext()) {
				Object element = iterator.next();
				if (element == outlineRoot) continue;
				if (element instanceof Node node && node.getImpl() instanceof Task task) {
					return next = task;
				}
			}
			return next = null;
		}

		TaskIterator(){
			outlineRoot = getTaskOutlineRoot();
			iterator=getTaskOutline().iterator(outlineRoot);
			nextElement();
		}
		public boolean hasNext() {
			return next!=null;
		}
		public Task next() {
			if (next == null) throw new NoSuchElementException();
			Task n=next;
			nextElement();
			return n;
		}
		public void remove() {
			throw new UnsupportedOperationException();
		}

	}

	public Iterator<Task> getTaskOutlineIterator(){
		return new TaskIterator();
	}

	public Node getTaskOutlineRoot(){
    	if (isOpenedAsSubproject()) { // when doing subprojects, we must treat the suproject parent as the root node
    		if (tasks.size() > 0) {
	    		NormalTask t = (NormalTask) tasks.get(0); // get any task in the project
	   			return t.getEnclosingSubprojectNode(); // this will fetch the enclosing subproject task which will be the hierarchy root
    		}
    	}
		return null;
	}

	private transient TreeMap<DistributionData,DistributionData> distributionMap;
	private transient TreeMap<DistributionData,DistributionData> newDistributionMap;
	public TreeMap<DistributionData,DistributionData> getDistributionMap() {
		return distributionMap;
	}

	public void setDistributionMap(TreeMap<DistributionData,DistributionData> distributionMap) {
		this.distributionMap = distributionMap;
	}

	public TreeMap<DistributionData, DistributionData> getNewDistributionMap() {
		return newDistributionMap;
	}

	public void setNewDistributionMap(TreeMap<DistributionData, DistributionData> newDistributionMap) {
		this.newDistributionMap = newDistributionMap;
	}

    public void updateDistributionMap(){
    	long t=System.currentTimeMillis();
		List<DistributionData> dist=(new DistributionConverter()).createDistributionData(this,false);
    	if (dist==null) return;
		TreeMap<DistributionData, DistributionData> distMap=new TreeMap<>(new DistributionComparator());
    	setDistributionMap(distMap);
    	long projectId=getUniqueId();
		for (DistributionData d : dist){
			if (d.getProjectId()==projectId) distMap.put(d,d);
	    }
	    logger.info("DistributionMap: " + dist.size() + " elements, updated in " + (System.currentTimeMillis() - t) + " ms");
    }
    public void validateNewDistributionMap(){
    	if (distributionMap!=null) distributionMap.clear();
    	setDistributionMap(getNewDistributionMap());
    	setNewDistributionMap(null);
    	setForceNonIncrementalDistributions(false);
    }

    protected transient boolean forceNonIncremental;

	public boolean isForceNonIncremental() {
		return forceNonIncremental;
	}

	public void setForceNonIncremental(boolean forceNonIncremental) {
		this.forceNonIncremental = forceNonIncremental;
	}

	protected transient boolean forceNonIncrementalDistributions;

	public boolean isForceNonIncrementalDistributions() {
		return forceNonIncrementalDistributions;
	}

	public void setForceNonIncrementalDistributions(
			boolean forceNonIncrementalDistributions) {
		this.forceNonIncrementalDistributions = forceNonIncrementalDistributions;
	}

	public static final float CURRENT_VERSION=1.2f;
	protected float version=CURRENT_VERSION;

	public float getVersion() {
		return version;
	}

	public void setVersion(float version) {
		this.version = version;
	}

	public void recalculate() {
		if (!canPublishUnbatched()) {
			recalculateInBatch();
			return;
		}
		// Take the mutation barrier before the scheduler's monitor, in the order every command uses.
		runModelMutation(markApplied -> {
			recalculateInBatch();
			return true;
		});
	}

	private void recalculateInBatch() {
		markAllTasksAsNeedingRecalculation(true);
		schedulingAlgorithm.reset();
		schedulingAlgorithm.calculate(true);
	}

	public ObjectSelectionEventManager getObjectSelectionEventManager() {
		return objectSelectionEventManager;
	}

	private final class IdentityFacade implements Serializable {
		private static final long serialVersionUID = 1L;
		long getId() {
			return hasKey.getId();
		}

		void setId(long id) {
			hasKey.setId(id);
		}

		Date getCreated() {
			return hasKey.getCreated();
		}

		void setCreated(Date created) {
			hasKey.setCreated(created);
		}

		String getName() {
			return hasKey.getName();
		}

		String getName(FieldContext context) {
			return hasKey.getName(context);
		}

		void setName(String name) {
			hasKey.setName(name);
		}

		boolean isLocal() {
			return hasKey.isLocal();
		}

		void setLocal(boolean local) {
			hasKey.setLocal(local);
		}

		long getUniqueId() {
			return hasKey.getUniqueId();
		}

		void setUniqueId(long id) {
			hasKey.setUniqueId(id);
		}

		boolean renumber(boolean localOnly) {
			return hasKey.renumber(localOnly);
		}
	}

	private final class BaselineFacade implements Serializable {
		private static final long serialVersionUID = 1L;
		long getBaselineStart(int numBaseline) {
			NormalTask task;
			long result = Long.MAX_VALUE;
			long val;
			for (Task candidate : tasks) {
				task = (NormalTask) candidate;
				val = task.getBaselineStart(numBaseline);
				if (val != 0 && val < result) {
					result = val;
				}
			}
			if (result == Long.MAX_VALUE) {
				result = 0;
			}
			return result;
		}

		long getBaselineFinish(int numBaseline) {
			NormalTask task;
			long result = 0;
			long val;
			for (Task candidate : tasks) {
				task = (NormalTask) candidate;
				val = task.getBaselineFinish(numBaseline);
				if (val > result) {
					result = val;
				}
			}
			return result;
		}

		long getBaselineDuration(int numBaseline) {
			return getEffectiveWorkCalendar().compare(getBaselineFinish(numBaseline), getBaselineStart(numBaseline), false);
		}
	}

	private final class SubprojectFacade implements Serializable {
		private static final long serialVersionUID = 1L;
		boolean isOpenedAsSubproject() {
			return openedAsSubproject;
		}

		void setOpenedAsSubproject(boolean value) {
			openedAsSubproject = value;
		}

		long getEarliestStartingTask() {
			return earliestStartingTask;
		}

		long getEarliestStartingTaskOrStart() {
			if (isOpenedAsSubproject()) {
				return earliestStartingTask;
			}
			long early = ((CriticalPath) getSchedulingAlgorithm()).getEarliestStart();
			if (early == 0) {
				early = getStart();
				logger.info("0 earliest start for project. Forward = " + isForward() + " using proj start " + new Date(early));
			}
			return early;
		}

		long getLatestFinishingTask() {
			if (isOpenedAsSubproject()) {
				return latestFinishingTask;
			}
			long late = ((CriticalPath) getSchedulingAlgorithm()).getLatestFinish();
			if (late == 0 || late == Long.MAX_VALUE) {
				late = getEnd();
				logger.info("" + late + " latest finish for project. Forward = " + isForward() + " using proj end " + new Date(end));
			}
			return late;
		}

		Collection<Object> getReferringSubprojectTasks() {
			return subprojectHandler.getReferringSubprojectTasks();
		}

		void setReferringSubprojectTasks(Collection<?> referringSubprojectTasks) {
			subprojectHandler.setReferringSubprojectTasks(referringSubprojectTasks);
		}

		Task getContainingSubprojectTask() {
			return subprojectHandler.getContainingSubprojectTask();
		}

		void setContainingSubprojectTask(Task subprojectTask) {
			subprojectHandler.setContainingSubprojectTask(subprojectTask);
		}

		String getSubprojectOf() {
			return subprojectHandler.getSubprojectOf();
		}
	}

	private final class ScheduleFacade implements Serializable {
		private static final long serialVersionUID = 1L;
		void setStart(long start) {
			Project.this.start = start;
		}

		void setEnd(long end) {
			Project.this.end = end;
		}

		void setDuration(long duration) {
		}

		void moveInterval(Object eventSource, long start, long end, ScheduleInterval oldInterval, boolean isChild) {
			long newStart = start;
			long newEnd = end;

			if (newEnd < newStart) {
				if (start != oldInterval.getStart()) {
					newEnd = newStart;
				} else {
					newStart = newEnd;
				}
			}

			boolean startChanged = newStart != getStart();
			boolean endChanged = newEnd != getEnd();
			if (!startChanged && !endChanged) {
				return;
			}

			if (startChanged) {
				setStart(newStart);
				if (nativeScheduleInput != null) recordNativeScheduleInput(newStart);
				if (getSchedulingAlgorithm() != null) {
					getSchedulingAlgorithm().setStartConstraint(newStart);
				}
			}
			if (endChanged) {
				setEnd(newEnd);
				if (getSchedulingAlgorithm() != null) {
					getSchedulingAlgorithm().setEndConstraint(newEnd);
				}
			}
		}

		Object backupDetail() {
			return new ProjectBackup(start, end, getFinishDate(), nativeScheduleInput, getCivilFinishDay());
		}

		void restoreDetail(Object source, Object detail, boolean isChild) {
			ProjectBackup backup = (ProjectBackup) detail;
			nativeScheduleInput = backup.nativeScheduleInput;
			setStart(backup.start);
			setEnd(backup.end);
			if (getSchedulingAlgorithm() != null) {
				getSchedulingAlgorithm().setStartConstraint(backup.start);
				getSchedulingAlgorithm().setEndConstraint(backup.endConstraint);
			}
			restoreCivilFinishDay(backup.civilFinishDay);
		}

		RollupSpan calculateRollupSpan() {
			return RollupSpanCalculator.forProject(Project.this);
		}
	}

	private final class TaskAggregationFacade implements Serializable {
		private static final long serialVersionUID = 1L;
		long getActualStart() {
			long result = Long.MAX_VALUE;
			for (Task task : tasks) {
				long actualStart = task.getActualStart();
				if (actualStart != 0 && actualStart < result) {
					result = actualStart;
				}
			}
			return result == Long.MAX_VALUE ? 0 : result;
		}

		/**
		 * The tasks that make up the progress of the project. Summary tasks only repeat their subtasks, inactive tasks
		 * are not part of the plan and external tasks belong to another project.
		 */
		private List<Task> progressTasks() {
			return tasks.stream().filter(task -> !task.isExternal() && !task.isInactiveTask()
				&& (!task.isWbsParent() || task.isSubproject())).toList();
		}

		/** Nothing until every task is finished, then the latest finish. */
		long getActualFinish() {
			long result = 0;
			for (Task task : progressTasks()) {
				long actualFinish = task.getActualFinish();
				if (actualFinish == 0) {
					return 0;
				}
				result = Math.max(result, actualFinish);
			}
			return result;
		}

		long getStop() {
			long result = 0;
			for (Task task : tasks) {
				long stop = task.getStop();
				if (stop == 0) {
					return 0;
				}
				if (stop > result) {
					result = stop;
				}
			}
			return result;
		}

		long getEarliestStop() {
			long result = Long.MAX_VALUE;
			for (Task task : tasks) {
				long earliestStop = task.getEarliestStop();
				if (earliestStop < result) {
					result = earliestStop;
				}
				if (earliestStop == 0) {
					break;
				}
			}
			return result == Long.MAX_VALUE ? 0 : result;
		}

		double getPercentComplete() {
			long actual = 0L;
			long total = 0L;
			for (Task task : progressTasks()) {
				actual += Duration.millis(task.getActualDuration());
				total += Duration.millis(task.getDuration());
			}
			if (total == 0L)
				return getActualFinish() == 0L ? 0D : 1D; // only milestones, or no task at all
			return ((double) actual) / total;
		}
	}

	private final class TaskLifecycleFacade implements Serializable {
		private static final long serialVersionUID = 1L;
		void initializeId(Task task) {
			long id = ++taskIdCounter;
			task.setId(id);
		}

		NormalTask newNormalTaskInstance(boolean userCreated) {
			NormalTask newOne = new NormalTask(Project.this);
			add(newOne);
			initializeId(newOne);
			if (userCreated)
				objectEventManager.fireCreateEvent(Project.this, newOne);
			return newOne;
		}

		NormalTask newStandaloneNormalTaskInstance() {
			NormalTask newOne = new NormalTask(Project.this);
			initializeId(newOne);
			return newOne;
		}

		NormalTask createScriptedTask() {
			NormalTask task = newStandaloneNormalTaskInstance();
			connectTask(task);
			taskOutlines.addToAll(task, null);
			task.markTaskAsNeedingRecalculation();
			updateScheduling(Project.this, task, ObjectEvent.CREATE);
			return task;
		}

		void connectTask(Task task) {
			if (!isOpenedAsSubproject() || !tasks.contains(task))
				add(task);

			if (task.getOwningProject() == null)
				task.setOwningProject(Project.this);
			if (task.getProjectId() == 0) {
				task.setProjectId(getUniqueId());
			}
			Project masterProject = (Project) task.getMasterDocument();
			if (masterProject == Project.this) {
				task.setProject(Project.this);
				if (task.getSuccessorList().size() == 0)
					addEndSentinelDependency(task);
				if (task.getPredecessorList().size() == 0)
					addStartSentinelDependency(task);
			} else {
				masterProject.add(task);
				task.setProject(masterProject);
			}
		}

		Object createUnvalidatedObject(NodeModel nodeModel, Object parent) {
			NormalTask task = newStandaloneNormalTaskInstance();
			task.setWbsParent((Task) parent);
			return task;
		}

		void addUnvalidatedObject(Object object, NodeModel nodeModel, Object parent) {
			if (!(object instanceof NormalTask))
				return;
			NormalTask task = (NormalTask) object;
			task.setWbsParent((Task) parent);
			task.setInSubproject(task.liesInSubproject());
		}

		void validateObject(Object newlyCreated, NodeModel nodeModel, Object eventSource, Object hierarchyInfo, boolean isNew) {
			if (!(newlyCreated instanceof Task))
				return;
			Task newTask = (Task) newlyCreated;
			newTask.setProject((Project) getSchedulingAlgorithm().getMasterDocument());
			newTask.setOwningProject(Project.this);
			connectTask(newTask);
			// A row the user just turned into a task follows the project's "New tasks created" option.
			if (isNew && newTasksManual && !Environment.isImporting())
				newTask.setManuallyScheduledWithoutRecalculation(true);
			taskOutlines.addToAll(newlyCreated, nodeModel);
			Task parentTask = newTask.getWbsParentTask();
			Node parentNode = (parentTask == null) ? null : nodeModel.search(newTask.getWbsParentTask());
			Node childNode = nodeModel.search(newTask);
			setDefaultRelationship(parentNode, childNode);
			newTask.markTaskAsNeedingRecalculation();
			updateScheduling(Project.this, newlyCreated, ObjectEvent.CREATE);
		}

		void remove(Object toRemove, NodeModel nodeModel, boolean deep, boolean undo, boolean cleanDependencies) {
			Object eventSource = nodeModel;
			if (toRemove instanceof SubProj && !(toRemove instanceof Task)) {
				Project subproject = ((SubProj) toRemove).getSubproject();
				if (subproject != null)
					ProjectFactory.getInstance().removeProject(subproject, false, false, true);
				objectEventManager.fireDeleteEvent(eventSource, toRemove);
				return;
			}
			if (!(toRemove instanceof Task))
				return;
			Task task = (Task) toRemove;
			Project owningProject = task.getOwningProject();
			if (owningProject != Project.this) {
				owningProject.taskOutlines.removeFromAll(toRemove, null);
				owningProject.tasks.remove(task);
			}
			task.cleanUp(eventSource, deep, undo, cleanDependencies);
			tasks.remove(task);
			taskOutlines.removeFromAll(task, nodeModel);
			if (task instanceof SubProj) {
				Project sub = ((SubProj) task).getSubproject();
				if (sub != null)
					ProjectFactory.getInstance().removeProject(sub, false, false, true);
			}
			objectEventManager.fireDeleteEvent(eventSource, task);
		}
	}


}
