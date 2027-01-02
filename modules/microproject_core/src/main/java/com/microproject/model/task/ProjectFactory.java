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

import java.io.File;
import java.io.FileNotFoundException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;



import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.SelectedSidecarIdentity;
import com.microproject.node.Node;
import com.microproject.node.NodeBridge;
import com.microproject.node.model.AssignmentNodeModel;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.node.summaries.DeepChildWalker;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.util.FilePathUtils;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.options.CalendarOption;
import com.microproject.session.CreateOptions;
import com.microproject.session.FileHelper;
import com.microproject.session.LoadOptions;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.session.Session;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.FailureDetail;
import com.microproject.workspace.WorkspaceSetting;

import com.microproject.util.UiDispatch;

/**
 *
 */
public class ProjectFactory {
	private static final Logger logger = Logger.getLogger(ProjectFactory.class.getName());
	private static int untitledCount = 0;
	private Runnable afterSubprojectProjection = () -> {};
	Portfolio portfolio; // for now just one portfolio.  Perhaps portfolio should reference project factory and not like this
	private final LocalProjectFileAdmission localProjectFileAdmission = new LocalProjectFileAdmission();
	private static ProjectFactory projectFactory;
	public static ProjectFactory getInstance() {
		if (projectFactory==null) projectFactory=new ProjectFactory();
		return projectFactory;
	}
	public static ProjectFactory createInstance() {
		return new ProjectFactory();
	}

	private ProjectFactory() {
		portfolio = new Portfolio(this);
	}

	void setAfterSubprojectProjection(Runnable hook) {
		afterSubprojectProjection = hook == null ? () -> {} : hook;
	}

	public Project createProject() {
		CreateOptions opt=new CreateOptions();
		opt.setLocal(true);
		opt.setName(Messages.format("Format.words", Messages.getString("Text.Untitled"), ++untitledCount));
		return createProject(opt);
	}
	private Project createProjectAsync(CreateOptions opt, CalendarOption.NewProjectDefaults defaults) {
		DataFactoryUndoController undoController=new DataFactoryUndoController();
		Project project;
		try (DocumentAdmission admission = DocumentAdmission.begin()) {
			ResourcePool resourcePool=opt.getResourcePool();
			if (resourcePool == null){
				resourcePool = ResourcePoolFactory.getInstance().createResourcePool(opt.getName(),undoController);
				resourcePool.setLocal(opt.isLocal());
			}
			project = admission.accept(Project.createProject(resourcePool, undoController, defaults));
		}
		undoController.setDataFactory(project);
		project.setName(opt.getName());
		if (opt.isLocal()) project.setMaster(true);

		project.setInitialized(true);
		//two following lines inverted to have a NodeModel with dataFactory set in DocumentFrame
		((DefaultNodeModel)project.getTaskOutline()).setDataFactory(project);
		if (!addProject(project,!opt.isSync(),opt.isVerify())) {
			DocumentAdmission.discard(project);
			return null; // The open project of this name stays; a second one would have no owner.
		}
		logger.fine("Project returned");
		return project;
	}

	public Project createProject(final CreateOptions opt) {
		CalendarOption.NewProjectDefaults selected = opt.getCalendarDefaults();
		CalendarOption.NewProjectDefaults defaults = selected == null ? CalendarOption.captureNewProjectDefaults() : selected;
		JobRunnable runnable=new JobRunnable("Local: create Project"){
			public Object run() throws Exception{
				return createProjectAsync(opt, defaults);
			}
		};
		if (opt.isSync()){
	    	Job job=new Job(SessionFactory.getInstance().getJobQueue(),"createProject","Creating project...",false);
	    	job.addRunnable(runnable);
			job.addSync();
			SessionFactory.getInstance().schedule(job);
			try {
				Project project=(Project)job.waitResult();
				logger.fine("Project returned end lock");
				return project;
			} catch (Exception e) {//Forward exception + Alert
				logger.log(Level.SEVERE, "Unexpected error", e);
				return null;
			}

		}else{
			try {
				return (Project)runnable.run();
			} catch (Exception e) {
				logger.log(Level.SEVERE, "Unexpected error", e);
				return null;
			}
		}
	}




	public void addProject(Project project,boolean verify) {
		addProject(project,true,verify);
	}
	/** @return false when the user kept an open project of the same name, so {@code project} was not added */
	public boolean addProject(Project project,boolean createJob,boolean verify) {
		return portfolio.addProject(project,createJob,verify);
	}
	protected Set<Long> loadingProjects = new HashSet<>();
	private final Map<Long, Integer> loadingProjectReferences = new HashMap<>();
	protected Set<Long> closingProjects = new HashSet<>();
	private final Map<Long, List<Runnable>> projectClosedCallbacks = new HashMap<>();
	public synchronized Set<Long> getOpenOrLoadingProjects(){
		Set<Long> projectIds = new HashSet<>();
		ProjectFactory.getInstance().getPortfolio().forProjects(project ->
				projectIds.add(Long.valueOf(project.getUniqueId())));
    	projectIds.addAll(loadingProjects);
    	projectIds.removeAll(closingProjects);
    	return projectIds;
	}
	public synchronized void addLoadingProject(long id){
		Long projectId = Long.valueOf(id);
		loadingProjectReferences.merge(projectId, 1, Integer::sum);
		loadingProjects.add(projectId);
	}
	public synchronized void removeLoadingProject(long id){
		Long projectId = Long.valueOf(id);
		Integer references = loadingProjectReferences.get(projectId);
		if (references == null || references <= 1) {
			loadingProjectReferences.remove(projectId);
			loadingProjects.remove(projectId);
		} else {
			loadingProjectReferences.put(projectId, references - 1);
		}
	}
	public synchronized void addClosingProjects(Collection<Long> ids){
		closingProjects.addAll(ids);
	}
	private synchronized boolean beginClosingProjects(Collection<Long> ids) {
		for (Long id : ids) {
			if (closingProjects.contains(id))
				return false;
		}
		closingProjects.addAll(ids);
		return true;
	}
	public synchronized void addClosingProject(long id){
		closingProjects.add(Long.valueOf(id));
	}
	public void removeClosingProject(long id){
		completeProjectClosing(id);
	}
	public synchronized boolean isProjectClosing(long id) {
		return closingProjects.contains(Long.valueOf(id));
	}
	public void runAfterProjectClosed(long id, Runnable callback) {
		boolean runNow;
		synchronized (this) {
			runNow = !closingProjects.contains(Long.valueOf(id));
			if (!runNow)
				projectClosedCallbacks.computeIfAbsent(Long.valueOf(id), ignored -> new ArrayList<>()).add(callback);
		}
		if (runNow)
			callback.run();
	}
	void completeProjectClosing(long id) {
		completeProjectClosings(java.util.Collections.singleton(Long.valueOf(id)));
	}
	void completeProjectClosings(Collection<Long> ids) {
		List<Runnable> callbacks = new ArrayList<>(ids.size());
		synchronized (this) {
			for (Long id : ids) {
				closingProjects.remove(id);
				List<Runnable> projectCallbacks = projectClosedCallbacks.remove(id);
				if (projectCallbacks != null)
					callbacks.addAll(projectCallbacks);
			}
		}
		for (Runnable callback : callbacks) {
			try {
				callback.run();
			} catch (RuntimeException e) {
				logger.log(Level.WARNING, "Project close callback failed for " + ids, e);
			}
		}
	}


	//OPEN PROJECTS


	public Project openProject(final LoadOptions opt) {
		Session session=SessionFactory.getInstance().getLocalSession();
		Job job=null;
		final boolean recover;
		// Explicit desktop opens can reject an already occupied alias before
		// constructing an importer. Recheck just before publication for delayed loads.
		final boolean occupiedAtRequest = UiDispatch.isDispatchThread() && wouldShareOpenSidecar(opt);
		final OpenProjectFileIdentity verifiedStandaloneFile = standaloneOpenIdentity(opt);
		final String localOpenPath = localProjectReadPath(opt);
		final LocalProjectFileAdmission.OpenRequest fileAdmission = localOpenPath == null
				? null : requestOpenPath(localOpenPath);
		final List<Project> alreadyOpen = occupiedAtRequest ? List.of() : standaloneOwners(verifiedStandaloneFile);
		if (occupiedAtRequest) {
			job = session.getEmptyJob("Local project sidecar in use", null);
			recover = true; // This job never registers a new loading identity.
		} else if (!alreadyOpen.isEmpty()) {
			job = session.getEmptyJob("Recover verified local project", null);
			job.addRunnable(new JobRunnable("Local: verify the selected project path") {
				@Override
				public Object run() throws java.io.IOException {
					if (!verifiedStandaloneFile.equals(OpenProjectFileIdentity.capture(opt.getFileName())))
						throw new java.io.IOException(Messages.getString("Message.openLocalProjectPathChanged"));
					if (alreadyOpen.size() != 1)
						throw openIdentityConflict();
					return alreadyOpen.getFirst();
				}
			});
			recover = true;
		} else if (opt.getId()>0){
			Project p = findFromId(opt.getId());
			if (p != null && !opt.isOpenAs() && verifiedStandaloneFile != null && opt.getFileName() != null
					&& !matchesOpenFileRequest(p, opt)) {
				// Save As keeps the original's runtime ID on the copy. A verified file that
				// no open document owns is a separate document: give this open its own
				// runtime ID instead of recovering or refusing because of the copy.
				long distinctId = distinctRuntimeId(verifiedStandaloneFile);
				if (distinctId > 0L) {
					opt.setId(distinctId);
					p = null;
				}
			}
			if (p != null && !opt.isOpenAs()){
				// A local numeric ID may be reused after Save As or collide with a distinct path.
				// Reuse the live model only when it is the file actually requested.
				if (opt.isLocal() && opt.getFileName() != null && opt.getFileInputStream() == null
						&& !matchesOpenFileRequest(p, opt)) {
					// This is an occupied runtime descriptor, not a parse result.
					// Capture the known open label now; the background job must not
					// look it up again or infer identity from its model name.
					String blockingName = distinctBlockingFileName(p.getOpenedFileIdentity(), verifiedStandaloneFile, opt.getFileName());
					job = session.getEmptyJob("Local project identity conflict", null);
					job.addRunnable(new JobRunnable("Local: reject different open project") {
						@Override
						public Object run() throws java.io.IOException {
							throw new OpenProjectIdentityConflict(true, blockingName);
						}
					});
				} else {
					job=session.getEmptyJob("Recover project",p);
				}
				recover=true;
			}else{
				addLoadingProject(opt.getId());
				recover=false;
			}
		}else recover=false;

		if (job==null) job=session.getLoadProjectJob(opt);
		Runnable terminalCleanup = () -> {
			if (!recover && opt.getId() > 0)
				removeLoadingProject(opt.getId());
		};
		AtomicReference<JobQueue.AdmissionTicket> admissionTicket = new AtomicReference<>();
		Consumer<Object> baseCompletion = registerOpenProjectCompletion(job, opt, terminalCleanup, () -> {
			JobQueue.AdmissionTicket ticket = admissionTicket.get();
			if (ticket != null)
				ticket.close();
			if (fileAdmission != null)
				fileAdmission.close();
		});
		Consumer<Object> completion = result -> {
			if (fileAdmission != null && result instanceof Project opened)
				fileAdmission.bindOwner(opened);
			baseCompletion.accept(result);
		};
		job.addSwingRunnable(new JobRunnable("Local: addProject"){
			public Object run() throws Exception{
				Project project=(Project)getPreviousResult();
				boolean checkedReuse = !alreadyOpen.isEmpty();
				if (occupiedAtRequest || (project != null && (!recover || checkedReuse) && wouldShareOpenSidecar(opt))) {
					if (project != null && !recover)
						discardUnpublishedOpen(project, opt.getImporter());
					completion.accept(null);
					UiDispatch.invokeLater(() -> Alert.warn(Messages.getString("Message.openLocalProjectSidecarConflict")));
					return null;
				}
				boolean reuse = recover;
				if (project != null && verifiedStandaloneFile != null) {
					// A Save As or another open may have attached a live owner while
					// this request was queued. Never register a second model of that file.
					List<Project> owners = standaloneOwners(verifiedStandaloneFile);
					if (checkedReuse && (owners.size() != 1 || owners.getFirst() != project
							|| hasPendingClose(project))) {
						throw openIdentityConflict();
					}
					if (!recover && !owners.isEmpty()) {
						if (owners.size() != 1 || hasPendingClose(owners.getFirst())
								|| !verifiedStandaloneFile.equals(project.getOpenedFileIdentity())) {
							discardUnpublishedOpen(project, opt.getImporter());
							throw openIdentityConflict();
						}
						Project existing = owners.getFirst();
						if (project != existing)
							discardUnpublishedOpen(project, opt.getImporter());
						project = existing;
						reuse = true;
					}
				}
				boolean alreadyRegistered = reuse;
				boolean verifiedChooserMpo = !alreadyRegistered && project != null && verifiedStandaloneFile != null
						&& opt.isExplicitFileChooserOpen() && FileHelper.isMpoFile(opt.getFileName())
						&& LocalSession.MPO_PROJECT_IMPORTER.equals(opt.getImporter()) && opt.getResourceMapping() == null;
				try {
					if (verifiedChooserMpo) {
						Project candidate = project;
						if (!verifiedStandaloneFile.equals(candidate.getOpenedFileIdentity())
								|| !portfolio.addVerifiedChooserMpo(candidate, getJob(),
									() -> canRegisterChooserMpo(candidate, opt, verifiedStandaloneFile))) {
							if (portfolio.exactAttachedProjectNode(candidate) == null) {
								// The load worker releases only this unpublished project's extracted artifacts.
								getJob().addCompletionRunnable(() ->
									discardUnpublishedOpen(candidate, LocalSession.MPO_PROJECT_IMPORTER));
							}
							completion.accept(null);
							return null;
						}
					}
					if (!alreadyRegistered && !verifiedChooserMpo && project != null && !registerOpened(project, opt, completion)) {
						discardUnpublishedOpen(project, opt.getImporter());
						completion.accept(null);
						return null;
					}
				} catch (RuntimeException | Error failure) {
					// A rejected attachment retains a reversible receipt for direct callers. This load
					// will not retry that model, so release the receipt and extracted files on the load worker.
					Project rejected = project;
					if (rejected != null && !alreadyRegistered && portfolio.exactAttachedProjectNode(rejected) == null)
						getJob().addCompletionRunnable(() -> discardUnpublishedOpen(rejected, opt.getImporter()));
					throw failure;
				}
				return finishProjectOpen(project, completion, loadedProject -> {
					// A canonical local file can be recovered from the portfolio instead
					// of imported again.  Both that recovery route and a first import must
					// reattach a master's persisted child references.
					if (loadedProject != null && !opt.isSubproject())
						restoreLinkedLocalSubprojects(loadedProject);

					if (loadedProject != null && opt.isOpenAs() && loadedProject.isMaster())
						loadedProject.setReadOnly(true); // don't allow copy of master

					if (loadedProject != null && opt.isOpenAs()) {
						loadedProject.setReadOnly(true);
						loadedProject.setLocal(true);
					}

					// Tell the user about data the importer had to replace with defaults.
					if (loadedProject != null)
						for (String warning : loadedProject.takeLoadWarnings())
							Alert.warn(warning);
				});
			}
		},false);
		// Keep the admission key reserved until project registration and linked
		// child scheduling have completed on the EDT. Child files use their own
		// canonical keys, so this does not reject nested loads.
		job.addRunnable(new JobRunnable("Local: finish project registration") {
			@Override public Object run() { return getPreviousResult(); }
		});
		// Local file import failures occur on the job before the project can be
		// registered.  Without an exception handler they were only logged, leaving
		// an asynchronous open with neither a visible explanation nor a cleared
		// loading identity.  Keep existing documents untouched and report the
		// failing path directly to the user.
		job.addExceptionRunnable(new JobRunnable("Local: report project load failure") {
			public Object run() throws Exception {
				Exception failure = job.getFailureException();
				logger.log(Level.WARNING, "Project could not be opened: " + opt.getFileName(), failure);
				completion.accept(null);
				Alert.error(projectLoadFailureMessage(opt.getFileName(), failure));
				return null;
			}
		});
		if (opt.isSync()) job.addSync();
		final Job admittedJob = job;
		Runnable scheduleOpen = () -> session.getJobQueue().scheduleOrJoinRetained(admittedJob,
				() -> {
					// A refused alias must not occupy Beta's verified data key and
					// coalesce an independent open of Beta's real file.
					if (occupiedAtRequest) return null;
					String key = openAdmissionKey(opt);
					if (opt.getFileInputStream() == null && FileHelper.isMpoFile(opt.getFileName()))
						LocalProjectClose.awaitFirstNativeWorkspace(key);
					return key;
				},
				ticket -> admissionTicket.set(ticket), (activeJob, ticket) -> {
					try {
						completion.accept(null);
					} finally {
						ticket.close();
					}
				});
		boolean synchronousEdtWait = opt.isSync() && fileAdmission != null
				&& !fileAdmission.ready().isDone() && UiDispatch.isDispatchThread();
		if (synchronousEdtWait) {
			// Preserve the synchronous API contract: refuse this unusual request
			// instead of returning before a background open later mutates the UI.
			fileAdmission.close();
			completion.accept(null);
			Alert.warn(Messages.getString("Message.openLocalProjectWaitForSave"));
		} else if (fileAdmission == null) {
			scheduleOpen.run();
		} else {
			fileAdmission.ready().whenComplete((lease, failure) -> {
				if (failure != null) {
					completion.accept(null);
					return;
				}
				scheduleOpen.run();
			});
		}
		if (synchronousEdtWait) return null;
		try {
			if (opt.isSync() && fileAdmission != null && !fileAdmission.ready().isDone()) {
				fileAdmission.ready().get();
			}
			return (opt.isSync())?(Project)job.waitResult():null;
		} catch (Exception e) {//Forward exception + Alert
			return null;
		}
	}

	private static OpenProjectFileIdentity standaloneOpenIdentity(LoadOptions options) {
		return options.isLocal() && !options.isSubproject() && !options.isOpenAs()
				&& options.shouldBindOpenedFileIdentity() && !options.isReloadFromCollaborationSync()
				&& options.getFileInputStream() == null ? options.getRequestedFileIdentity() : null;
	}

	/** Every local file-backed import shares admission, even when it will not bind document identity. */
	private static String localProjectReadPath(LoadOptions options) {
		String fileName = options.getFileName();
		return options.isLocal() && options.getFileInputStream() == null
				&& fileName != null && !fileName.isBlank() ? fileName : null;
	}

	private List<Project> standaloneOwners(OpenProjectFileIdentity identity) {
		if (identity == null) return List.of();
		return ProjectMutationState.coordinated(() -> {
			List<Project> owners = new ArrayList<>(1);
			portfolio.forProjects(project -> {
				if (project.isLocal() && !project.isOpenedAsSubproject() && identity.equals(project.getOpenedFileIdentity())
						&& owners.stream().noneMatch(owner -> owner == project))
					owners.add(project);
			});
			return owners;
		});
	}

	/** The modal can run other work after the first check. Compare cached identities only. */
	private boolean canRegisterChooserMpo(Project candidate, LoadOptions opt, OpenProjectFileIdentity file) {
		return opt.getId() > 0L && opt.getId() == candidate.getUniqueId() && findFromId(opt.getId()) == null
			&& file.equals(candidate.getOpenedFileIdentity()) && standaloneOwners(file).isEmpty()
			&& java.util.Objects.equals(opt.getSelectedSidecarIdentity(), candidate.getOpenedSelectedSidecarIdentity())
			&& !wouldShareOpenSidecar(opt);
	}

	private static String distinctBlockingFileName(OpenProjectFileIdentity opened, OpenProjectFileIdentity requested,
			String requestedPath) {
		if (opened == null || requested == null || opened.path().getFileName() == null
				|| requested.path().getFileName() == null) return null;
		String candidate = opened.path().getFileName().toString();
		// Alert also logs its message. Never add another document's directory,
		// and do not suggest closing a particular file if labels are ambiguous.
		return candidate.equalsIgnoreCase(requested.path().getFileName().toString())
				|| candidate.equalsIgnoreCase(new File(requestedPath).getName()) ? null : candidate;
	}

	private static java.io.IOException openIdentityConflict() {
		return new OpenProjectIdentityConflict(false, null);
	}

	/** Admission refusal, not evidence of a damaged or unsupported archive. */
	private static final class OpenProjectIdentityConflict extends java.io.IOException {
		@java.io.Serial private static final long serialVersionUID = 1L;
		private final boolean occupied;
		private final String blockingName;

		private OpenProjectIdentityConflict(boolean occupied, String blockingName) {
			super("Could not resolve a unique local project owner at open admission");
			this.occupied = occupied;
			this.blockingName = blockingName;
		}
	}

	private boolean wouldShareOpenSidecar(LoadOptions options) {
		OpenProjectFileIdentity requested = options.getRequestedFileIdentity();
		if (requested == null || !options.isLocal() || options.isSubproject() || !options.isCollaborationEnabled()
				|| !options.shouldBindOpenedFileIdentity() || options.getFileInputStream() != null
				|| options.getSelectedSidecarIdentity() == null)
			return false;
		SelectedSidecarIdentity sidecar = options.getSelectedSidecarIdentity();
		if (CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, requested))
			return true;
		// A registered load can be visible before its deferred UI completion starts
		// collaboration. Reserve that selected label as well, across desktop windows.
		AtomicBoolean occupied = new AtomicBoolean();
		portfolio.forProjects(open -> {
			OpenProjectFileIdentity identity = open.getOpenedFileIdentity();
			if (!occupied.get() && !open.isOpenedAsSubproject() && identity != null && !requested.equals(identity)
					&& sidecar.matches(open.getOpenedSelectedSidecarIdentity()))
				occupied.set(true);
		});
		return occupied.get();
	}

	/** @return false when the open document of the same name stays, so that this one must not be shown either */
	private boolean registerOpened(Project project, LoadOptions opt, Consumer<Object> completion) {
		// A child belongs to the master outline; it must not create a
		// separate top-level document frame while loading.
		if (opt.isSubproject()) project.setOpenedAsSubproject(true);
		try {
			return addProject(project, false, true) || opt.isSubproject();
		} catch (RuntimeException | Error failure) {
			completion.accept(null);
			throw failure;
		}
	}

	private static void discardUnpublishedOpen(Project project, String importer) {
		DocumentAdmission.discard(project);
		var artifacts = LocalSession.getPortRegistry().artifactLifecycle(importer);
		if (artifacts == null) return;
		try {
			artifacts.close(project);
		} catch (RuntimeException failure) {
			logger.log(Level.WARNING, "Could not discard a refused local project's extracted artifacts", failure);
		}
	}

	private static boolean matchesOpenFileRequest(Project project, LoadOptions options) {
		OpenProjectFileIdentity requested = options.getRequestedFileIdentity();
		if (requested == null)
			requested = OpenProjectFileIdentity.capture(options.getFileName());
		return requested != null && requested.equals(project.getOpenedFileIdentity());
	}

	/**
	 * Admission key of an open request. A request that carries its own input stream (the XML
	 * recovery of an unreadable file, started from inside the load of that same file) is a
	 * different load and must not join the active file load, which would never publish it.
	 */
	static String openAdmissionKey(LoadOptions opt) {
		OpenProjectFileIdentity captured = opt.getRequestedFileIdentity();
		if (captured != null && opt.isLocal() && !opt.isSubproject() && opt.getFileInputStream() == null)
			return LocalSession.capturedProjectLoadAdmissionKey(captured);
		String key = LocalSession.resolveProjectLoadAdmissionKey(opt.getFileName(), opt.getId());
		return key != null && opt.getFileInputStream() != null ? key + ":stream" : key;
	}

	/** A desktop may open other files while this exact first-save workspace is being published. */
	public java.util.concurrent.CompletionStage<Void> pendingFirstCloseWorkspace(OpenProjectFileIdentity file) {
		return file == null ? null : LocalProjectClose.pendingFirstNativeWorkspace(
			LocalSession.capturedProjectLoadAdmissionKey(file));
	}

	@FunctionalInterface
	interface OpenProjectRegistration {
		void register(Project project) throws Exception;
	}

	static Project finishProjectOpen(Project project, Consumer<Object> completion,
			OpenProjectRegistration registration) throws Exception {
		try {
			registration.register(project);
			completion.accept(project);
			return project;
		} catch (Exception | Error failure) {
			completion.accept(null);
			throw failure;
		}
	}

	/**
	 * Routes all open outcomes through one callback and supplies a null result if
	 * cancellation prevents either the success or failure runnable from running.
	 */
	static Consumer<Object> registerOpenProjectCompletion(Job job, LoadOptions options, Runnable terminalCleanup) {
		return registerOpenProjectCompletion(job, options, terminalCleanup, () -> { });
	}

	static Consumer<Object> registerOpenProjectCompletion(Job job, LoadOptions options, Runnable terminalCleanup,
			Runnable afterUiDelivery) {
		Consumer<Object> endSwingClosure = options.getEndSwingClosure();
		AtomicBoolean delivered = new AtomicBoolean();
		Consumer<Object> completion = project -> {
			if (!delivered.compareAndSet(false, true))
				return;
			try {
				if (terminalCleanup != null)
					terminalCleanup.run();
			} finally {
				Runnable callback = () -> {
					try {
						if (endSwingClosure != null)
							endSwingClosure.accept(project);
					} finally {
						afterUiDelivery.run();
					}
				};
				if (UiDispatch.isDispatchThread())
					callback.run();
				else {
					try {
						UiDispatch.invokeLater(callback);
					} catch (RuntimeException | Error e) {
						afterUiDelivery.run();
						throw e;
					}
				}
			}
		};
		job.addCompletionRunnable(() -> {
			if (job.isCanceled() || job.isInterrupted() || job.getFailureException() != null) {
				completion.accept(null);
				return;
			}
			if (delivered.get())
				return;
			// The final Swing runnable is free and may still be queued. Check after
			// it on the UI dispatcher so a later cancel or EDT-side registration error
			// cannot leave the open request without a terminal callback.
			UiDispatch.invokeLater(() -> {
				if (!delivered.get())
					completion.accept(null);
			});
		});
		return completion;
	}

	static boolean scheduleOpenProjectJob(JobQueue queue, Job job, Consumer<Object> completion) {
		if (queue.trySchedule(job))
			return true;
		completion.accept(null);
		return false;
	}

	/** Produces an actionable standalone-file error without exposing importer internals as the primary message. */
	public static String projectLoadFailureMessage(String fileName, Throwable cause) {
		if (cause instanceof OpenProjectIdentityConflict conflict) {
			if (fileName == null || fileName.isBlank())
				return Messages.getString("Message.openLocalProjectIdentityConflict");
			String requested = displayOpenConflictPath(fileName);
			if (!conflict.occupied)
				return MessageFormat.format(Messages.getString("Message.openLocalProjectIdentityConflictNamed"), requested);
			if (conflict.blockingName == null)
				return MessageFormat.format(Messages.getString("Message.openLocalProjectIdentityConflictOccupied"), requested);
			return MessageFormat.format(Messages.getString("Message.openLocalProjectIdentityConflictBlocking"),
				requested, displayOpenConflictPath(conflict.blockingName));
		}
		SubProj.LoadStatus status = subprojectLoadFailureStatus(cause);
		boolean unnamed = fileName == null || fileName.isBlank();
		String key = switch (status) {
		case ACCESS_DENIED -> unnamed ? "Message.selectedProjectAccessDenied" : "Message.projectAccessDenied";
		case MISSING -> unnamed ? "Message.selectedProjectNotFound" : "Message.projectNotFound";
		default -> unnamed ? "Message.selectedProjectInvalid" : "Message.projectInvalid";
		};
		return FailureDetail.paragraphs(Messages.format(key, fileName), failureDetail(cause),
			Messages.getString("Message.projectsUnchanged"));
	}

	private static String displayOpenConflictPath(String path) {
		return path.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
	}

	/** Reattaches path-persisted child references after a local master has loaded. */
	public void restoreLinkedLocalSubprojects(Project master) {
		if (master == null || master.isOpenedAsSubproject())
			return;
		LocalSession localSession = SessionFactory.getInstance().getLocalSession();
		// Loading a child attaches its nodes below the reference.  Do not iterate the
		// live master outline while those asynchronous loads are allowed to mutate it,
		// otherwise a later sibling reference can be skipped during master reopen.
		List<Node> references = new ArrayList<>(master.getTaskList().size());
		for (Iterator<Node> iterator = master.getTaskOutline().iterator(master.getTaskOutlineRoot()); iterator.hasNext();) {
			Node node = iterator.next();
			if (node.getImpl() instanceof SubProj subproject && !subproject.isSubprojectOpen()
					&& subproject.getLoadStatus() == SubProj.LoadStatus.NOT_LOADED)
				references.add(node);
		}
		for (Node node : references) {
			SubProj subproject = (SubProj) node.getImpl();
			Task task = (Task) subproject;
			String linkedFile = task.getSubprojectFile();
			if (linkedFile == null || linkedFile.isBlank())
				continue;
			LinkedFileRequest request = prepareLinkedFileRequest(master, subproject, LinkedOpenIntent.USER_RETRY);
			if (request == null)
				continue;
			// A path-persisted child is local even if an older reader lost that flag.
			master.setLocal(true);
			long localId = localSession.registerProjectFile(linkedFile, request.identity());
			if (localId <= 0L) {
				subproject.setLoadStatus(SubProj.LoadStatus.UNAVAILABLE);
				continue;
			}
			subproject.setSubprojectUniqueId(localId);
			openSubproject(master, node, false, request);
			// An asynchronous child resumes this scan on completion. A synchronous
			// refusal has no callback and must not strand the following references.
			if (!subproject.isSubprojectOpen() && subproject.getLoadStatus() == SubProj.LoadStatus.NOT_LOADED)
				return;
		}
	}

	private long distinctRuntimeId(OpenProjectFileIdentity identity) {
		Session session = SessionFactory.getInstance().getLocalSession();
		if (!(session instanceof LocalSession localSession))
			return -1L;
		return localSession.registerDistinctProjectFile(identity, id -> {
			synchronized (this) {
				if (loadingProjects.contains(Long.valueOf(id)))
					return true;
			}
			return findFromId(id) != null;
		});
	}

	public Project findFromId(long id) {
		return portfolio.findByUniqueId(id);
	}

	static boolean requiresLinkedFileIdentity(Project parent, String fileName) {
		return parent != null && (parent.isLocal() || parent.getOpenedFileIdentity() != null)
			&& fileName != null && !fileName.isBlank();
	}

	private record LinkedFileRequest(String selectedPath, OpenProjectFileIdentity identity) { }

	private enum LinkedOpenIntent { PASSIVE, USER_RETRY, PICKED_FILE }

	public Project openSubproject(final Project parent, final Node subprojectNode, final boolean creating) {
		return requestSubprojectOpen(parent, subprojectNode, creating,
			creating ? LinkedOpenIntent.PICKED_FILE : LinkedOpenIntent.PASSIVE);
	}

	/** A manual Refresh may confirm a persisted path; Locate has already obtained a file choice. */
	public Project openLinkedSubprojectFromUser(Project parent, Node node, boolean pickedFile) {
		return requestSubprojectOpen(parent, node, false,
			pickedFile ? LinkedOpenIntent.PICKED_FILE : LinkedOpenIntent.USER_RETRY);
	}

	/** Confirms a persisted link before the UI opens it in an independent document view. */
	public static OpenProjectFileIdentity verifyLinkedDocumentOpen(Project parent, SubProj reference) {
		if (reference == null || reference.getSubprojectFile() == null || reference.getSubprojectFile().isBlank())
			return null;
		LinkedFileRequest request = prepareLinkedFileRequest(parent, reference, LinkedOpenIntent.USER_RETRY);
		return request == null ? null : request.identity();
	}

	private Project requestSubprojectOpen(Project parent, Node node, boolean creating, LinkedOpenIntent intent) {
		SubProj reference = (SubProj)node.getImpl();
		if (!requiresLinkedFileIdentity(parent, reference.getSubprojectFile()))
			return openSubproject(parent, node, creating, null);
		LinkedFileRequest request = prepareLinkedFileRequest(parent, reference, intent);
		return request == null ? null : openSubproject(parent, node, creating, request);
	}

	private static LinkedFileRequest prepareLinkedFileRequest(Project parent, SubProj reference, LinkedOpenIntent intent) {
		if (intent == LinkedOpenIntent.PASSIVE && reference.getLoadStatus() != SubProj.LoadStatus.NOT_LOADED)
			return null;
		String path = reference.getSubprojectFile();
		// Persisted references can reach this route through both master load and
		// passive tree expansion. Apply the same policy before any filesystem I/O.
		if (intent != LinkedOpenIntent.PICKED_FILE) {
			LinkedSubprojectPathPolicy.Decision decision = LinkedSubprojectPathPolicy.classify(parent == null ? null : parent.getFileName(), path);
			if (decision == LinkedSubprojectPathPolicy.Decision.REFUSE) {
				reference.setLoadStatus(SubProj.LoadStatus.UNAVAILABLE);
				UiDispatch.invokeLater(() -> Alert.warn(Messages.format("Message.subprojectPathRefused", path)));
				return null;
			}
			if (decision == LinkedSubprojectPathPolicy.Decision.CONFIRM
					&& (intent == LinkedOpenIntent.PASSIVE
						|| Alert.confirmYesNo(Messages.format("Message.subprojectPathConfirm", path)) != Alert.YES_OPTION)) {
				reference.setLoadStatus(SubProj.LoadStatus.UNAVAILABLE);
				return null;
			}
		}
		if (!new File(path).isFile()) {
			reference.setLoadStatus(SubProj.LoadStatus.MISSING);
			UiDispatch.invokeLater(() -> Alert.warn(Messages.format("Message.subprojectMissing", path)));
			return null;
		}
		OpenProjectFileIdentity identity = OpenProjectFileIdentity.capture(path);
		if (identity == null) {
			refuseLinkedProjectFile(reference, path);
			return null;
		}
		return new LinkedFileRequest(path, identity);
	}

	private Project openSubproject(final Project parent, final Node subprojectNode, final boolean creating,
			LinkedFileRequest request) {
		final SubProj subprojectTask = (SubProj)subprojectNode.getImpl();
		final boolean requestedReadOnly = ((Task)subprojectTask).isSubprojectReadOnly();
		final long id = subprojectTask.getSubprojectUniqueId();
		Project openSubproject = portfolio.findByUniqueId(id);
		if (openSubproject != null) {
			if (request != null && !request.identity().equals(openSubproject.getOpenedFileIdentity())) {
				refuseLinkedProjectFile(subprojectTask, request.selectedPath());
				return null;
			}
			if (requiresStandalone(openSubproject)) {
				refuseStandaloneChild(subprojectTask);
				return null;
			}
			if (parent.getSubprojectHandler().wouldCreateCircularReference(openSubproject)) {
				subprojectTask.setLoadStatus(SubProj.LoadStatus.CYCLE);
				Alert.error(circularSubprojectReferenceMessage(parent, openSubproject));
				return null;
			}
			if (request == null && subprojectTask.getSubprojectFile() != null && !subprojectTask.getSubprojectFile().isBlank())
				openSubproject.setFileName(subprojectTask.getSubprojectFile());
			attachSubproject(parent, subprojectNode, subprojectTask, openSubproject, creating, true, request);
			portfolio.handleExternalTasks(openSubproject,true, false);  // resolve external links if any
			return openSubproject;
		}

		final Session session=SessionFactory.getInstance().getLocalSession();
		if (!session.projectExists(id)) {
			subprojectTask.setLoadStatus(SubProj.LoadStatus.MISSING);
			Alert.error(Messages.getString("Error.projectDoesNotExist"));
			return null;
		}

		addLoadingProject(id);

		LoadOptions opt=subprojectLoadOptions(parent, id);
		if (request != null) {
			opt.setFileName(request.selectedPath());
			opt.setRequestedFileIdentity(request.identity());
		}
		final LocalProjectFileAdmission.OpenRequest fileAdmission = request == null
				? null : requestOpenPath(request.selectedPath());
		Job job=session.getLoadProjectJob(opt);
		subprojectTask.setFetching(true);
		AtomicBoolean requestFinished = new AtomicBoolean();
		Consumer<JobQueue.AdmissionTicket> finishRequest = ticket -> {
			Runnable finishOnEdt = () -> {
				try {
					if (!requestFinished.compareAndSet(false, true))
						return;
					if (!subprojectTask.isSubprojectOpen()
							&& subprojectTask.getLoadStatus() == SubProj.LoadStatus.NOT_LOADED)
						subprojectTask.setLoadStatus(SubProj.LoadStatus.UNAVAILABLE);
					subprojectTask.setFetching(false);
					removeLoadingProject(id);
					if (!parent.isOpenedAsSubproject())
						restoreLinkedLocalSubprojects(parent);
				} finally {
					if (ticket != null) ticket.close();
					if (fileAdmission != null)
						fileAdmission.close();
				}
			};
			try {
				UiDispatch.invokeLater(finishOnEdt);
			} catch (RuntimeException | Error e) {
				if (ticket != null) ticket.close();
				if (fileAdmission != null) fileAdmission.close();
				throw e;
			}
		};

		job.addSwingRunnable(new JobRunnable("Local: insertProject"){
			public Object run() throws Exception{
				Project subproject = null;
				try {
					subproject = (Project)getPreviousResult();
					if (subproject == null)
						return null;
					if (!permitLoadedLinkedProject(subprojectTask, subproject, request, id, opt.getImporter(), true))
						return null;

					//add assignments in the outline, paste uses only assignments present in the nodeModel
					AssignmentNodeModel parentModel = (AssignmentNodeModel)subproject.getTaskOutline();
					parentModel.addAssignments(parentModel.iterator()); // assignments

					attachLoadedSubproject(parent, subprojectNode, creating, subproject, requestedReadOnly, request);
				} catch (Exception | Error e) {
					SubProj.LoadStatus status = subprojectLoadFailureStatus(e);
					subprojectTask.setLoadStatus(status);
					logger.log(Level.WARNING, "Linked subproject could not be loaded (" + status + ")", e);
					Alert.warn(subprojectLoadFailureMessage(status, e));
				}
				return subproject;
			}
		},false);

		Runnable scheduleLinkedOpen = () -> session.getJobQueue().scheduleOrJoinRetained(job,
			() -> request == null ? LocalSession.resolveProjectLoadAdmissionKey(opt.getFileName(), id)
				: LocalSession.capturedProjectLoadAdmissionKey(request.identity()), ticket ->
			job.addCompletionRunnable(() -> finishRequest.accept(ticket)), (activeJob, ticket) -> {
			UiDispatch.invokeLater(() -> {
				try {
					Project loaded = activeJob.isCanceled() || activeJob.isInterrupted()
							|| activeJob.getFailureException() != null
							? null : (Project) activeJob.getCompletionResult();
					if (loaded == null) {
						if (subprojectTask.getLoadStatus() == SubProj.LoadStatus.NOT_LOADED)
							subprojectTask.setLoadStatus(SubProj.LoadStatus.UNAVAILABLE);
					} else if (permitLoadedLinkedProject(subprojectTask, loaded, request, id, opt.getImporter(), false)) {
						attachLoadedSubproject(parent, subprojectNode, creating, loaded, requestedReadOnly, request);
					}
				} catch (Exception | Error e) {
					SubProj.LoadStatus status = subprojectLoadFailureStatus(e);
					subprojectTask.setLoadStatus(status);
					logger.log(Level.WARNING, "Linked subproject could not be attached (" + status + ")", e);
					Alert.warn(subprojectLoadFailureMessage(status, e));
				} finally {
					finishRequest.accept(ticket);
				}
			});
		});
		if (fileAdmission == null) {
			scheduleLinkedOpen.run();
		} else {
			fileAdmission.ready().whenComplete((lease, failure) -> {
				if (failure != null) {
					finishRequest.accept(null);
					return;
				}
				scheduleLinkedOpen.run();
			});
		}
		return ((Task)subprojectTask).getProject();
	}

	/** Optional, transient document rule provided by the importer; never persisted in a project. */
	@FunctionalInterface
	public interface SubprojectAdmission {
		boolean requiresStandalone(Project candidate);
	}

	private static boolean requiresStandalone(Project candidate) {
		var policy = candidate.findTransientDocumentState(SubprojectAdmission.class);
		return policy != null && policy.requiresStandalone(candidate);
	}

	private static void refuseStandaloneChild(SubProj reference) {
		reference.setLoadStatus(SubProj.LoadStatus.UNAVAILABLE);
		UiDispatch.invokeLater(() -> Alert.warn(Messages.getString("Message.externalAttachment")));
	}

	private boolean permitLoadedLinkedProject(SubProj reference, Project candidate, LinkedFileRequest request,
			long id, String importer, boolean ownsLoadedModel) {
		Project owner = request == null ? null : portfolio.findByUniqueId(id);
		boolean sameRequest = request != null && request.selectedPath().equals(reference.getSubprojectFile());
		boolean matches = request == null || sameRequest && candidate.getUniqueId() == id
			&& request.identity().equals(candidate.getOpenedFileIdentity()) && (owner == null || owner == candidate);
		if (matches && !requiresStandalone(candidate))
			return true;

		if (ownsLoadedModel) {
			// A joined result may belong to a different request. Only dispose of
			// extraction artifacts from this request's unpublished model.
			AtomicBoolean registered = new AtomicBoolean();
			portfolio.forProjects(project -> {
				if (project == candidate)
					registered.set(true);
			});
			if (!registered.get())
				discardUnpublishedOpen(candidate, importer);
		}
		if (matches)
			refuseStandaloneChild(reference);
		else if (sameRequest)
			refuseLinkedProjectFile(reference, request.selectedPath());
		return false;
	}

	private static void refuseLinkedProjectFile(SubProj reference, String path) {
		reference.setLoadStatus(SubProj.LoadStatus.UNAVAILABLE);
		UiDispatch.invokeLater(() -> Alert.warn(Messages.format("Message.subprojectFileIdentityConflict", path)));
	}

	private void attachLoadedSubproject(Project parent, Node subprojectNode, boolean creating,
			Project subproject, boolean requestedReadOnly, LinkedFileRequest request) {
		SubProj subprojectTask = (SubProj) subprojectNode.getImpl();
		if (subprojectTask.getSubproject() == subproject && subprojectTask.isSubprojectOpen())
			return;
		if (request == null && subprojectTask.getSubprojectFile() != null && !subprojectTask.getSubprojectFile().isBlank())
			subproject.setFileName(subprojectTask.getSubprojectFile());
		if (parent.getSubprojectHandler().wouldCreateCircularReference(subproject)) {
			subprojectTask.setLoadStatus(SubProj.LoadStatus.CYCLE);
			Alert.error(circularSubprojectReferenceMessage(parent, subproject));
			return;
		}
		if (requestedReadOnly)
			subproject.setReadOnly(true);
		attachSubproject(parent, subprojectNode, subprojectTask, subproject, creating, false, request);
		// The master already shows the child, so the portfolio has to own it, also beside an open project of its name.
		if (portfolio.findByUniqueId(subproject.getUniqueId()) == null && !portfolio.addLinkedProject(subproject, parent))
			addProject(subproject, false, false);
		portfolio.handleExternalTasks(subproject, true, false);
		subprojectTask.setLoadStatus(SubProj.LoadStatus.OPEN);
		if (subproject.isReadOnly())
			Alert.warn(MessageFormat.format(Messages.getString("Message.readOnlySubproject"), new Object[]{subproject.getName()}));
	}

	private void attachSubproject(Project parent, Node subprojectNode, SubProj subprojectTask,
			Project subproject, boolean creating, boolean currentlyOpen, LinkedFileRequest request) {
		parent.runModelMutation(markApplied -> {
			markApplied.run();
			parent.getSubprojectHandler().addSubproject(subproject, subprojectNode, creating, currentlyOpen);
			if (request != null && !request.selectedPath().equals(subprojectTask.getSubprojectFile())) {
				// The reference can use an alias without rebinding the loaded model.
				((Task)subprojectTask).setSubprojectFile(request.selectedPath());
				subprojectTask.setLoadStatus(SubProj.LoadStatus.OPEN);
			}
			parent.fireUpdateEvent(this, subprojectTask);
			return parent.isInitialized();
		});
	}

	/** Maps loader failures onto stable, repairable master-reference states. */
	static SubProj.LoadStatus subprojectLoadFailureStatus(Throwable failure) {
		for (Throwable current = failure; current != null && current.getCause() != current; current = current.getCause()) {
			if (current instanceof AccessDeniedException || current instanceof SecurityException)
				return SubProj.LoadStatus.ACCESS_DENIED;
			if (current instanceof FileNotFoundException)
				return SubProj.LoadStatus.MISSING;
		}
		// A file that exists but cannot be parsed/imported is not an unavailable
		// project.  Preserve the master reference as INVALID so the user can
		// locate a repaired file or remove only the reference.
		return SubProj.LoadStatus.INVALID;
	}

	private static String subprojectLoadFailureMessage(SubProj.LoadStatus status, Throwable cause) {
		String key = switch (status) {
		case ACCESS_DENIED -> "Message.linkedOpenAccessDenied";
		case MISSING -> "Message.linkedOpenMissing";
		default -> "Message.linkedOpenInvalid";
		};
		return FailureDetail.paragraphs(Messages.getString(key), failureDetail(cause),
			Messages.getString("Message.linkedReferenceKept"));
	}

	static String failureDetail(Throwable cause) {
		return FailureDetail.of(cause);
	}

	private static String circularSubprojectReferenceMessage(Project parent, Project candidate) {
		String chain = parent == null ? "" : parent.getSubprojectHandler().describeCircularReference(candidate);
		return chain == null || chain.isBlank()
				? Messages.getString("Message.circularSubproject")
				: Messages.format("Message.circularSubprojectChain", chain);
	}

	/**
	 * Installs a freshly loaded child in place of a dirty linked child after the
	 * user explicitly chose Discard.  This is intentionally separate from the
	 * best-effort refresh merge: discard must also remove local-only task rows
	 * and hierarchy edits.
	 */
	public boolean replaceOpenSubproject(Project parent, SubProj reference, Project replacement) {
		return com.microproject.transaction.ProjectMutationState.coordinated(
			() -> replaceOpenSubprojectCoordinated(parent, reference, replacement));
	}

	private boolean replaceOpenSubprojectCoordinated(Project parent, SubProj reference, Project replacement) {
		if (parent == null || reference == null || replacement == null || requiresStandalone(replacement))
			return false;
		Project previous = reference.getSubproject();
		Node referenceNode = parent.getTaskOutline().search(reference);
		if (previous == null || referenceNode == null)
			return false;
		List<com.microproject.transaction.ProjectMutationState.Scope> mutations = new ArrayList<>(3);
		boolean replaced = false;
		try {
			mutations.add(parent.getMutationState().begin());
			mutations.add(previous.getMutationState().begin());
			mutations.add(replacement.getMutationState().begin());
			replacement.setUniqueId(previous.getUniqueId());
			replacement.setLocal(previous.isLocal());
			replacement.setFileName(previous.getFileName());
			replacement.setReadOnly(previous.isReadOnly());
			parent.getSubprojectHandler().replaceSubproject(previous, replacement, referenceNode);
			try {
				afterSubprojectProjection.run();
			} catch (RuntimeException | Error failure) {
				try {
					parent.getSubprojectHandler().replaceSubproject(replacement, previous, referenceNode);
				} catch (RuntimeException | Error rollbackFailure) {
					failure.addSuppressed(rollbackFailure);
				}
				throw failure;
			}
			boolean portfolioReplaced;
			try {
				portfolioReplaced = portfolio.replaceProject(previous, replacement, false);
			} catch (RuntimeException | Error failure) {
				try {
					parent.getSubprojectHandler().replaceSubproject(replacement, previous, referenceNode);
				} catch (RuntimeException | Error rollbackFailure) {
					failure.addSuppressed(rollbackFailure);
				}
				throw failure;
			}
			if (!portfolioReplaced) {
				parent.getSubprojectHandler().replaceSubproject(replacement, previous, referenceNode);
				return false;
			}
			reference.setLoadStatus(SubProj.LoadStatus.OPEN);
			for (com.microproject.transaction.ProjectMutationState.Scope mutation : mutations)
				mutation.commit(true);
			replaced = true;
		} finally {
			com.microproject.transaction.ProjectMutationState.closeAll(mutations);
		}
		if (replaced) {
			parent.fireUpdateEvent(this, reference);
			portfolio.publishProjectReplacement(replacement);
		}
		return replaced;
	}

	static LoadOptions subprojectLoadOptions(Project parent, long id) {
		LoadOptions options = new LoadOptions();
		options.setSubproject(true);
		options.setLocal(parent != null && parent.isLocal());
		options.setId(id);
		return options;
	}





	//SAVE PROJECTS



	/** A queued or confirmed close owns this project until cancellation or teardown finishes. */
	public boolean hasPendingClose(Project project) {
		return project != null && (isProjectClosing(project.getUniqueId()) || LocalProjectClose.hasPendingClose(project));
	}

	/** Keeps an ordinary Save/Save As from outliving its document's pending Close. */
	public boolean warnIfSaveBlockedByClose(Project project) {
		if (project == null || !project.isLocal()) return false;
		if (!hasPendingClose(project)) {
			// An ordinary Save with no active close need not scan the task
			// outline for loaded linked projects at every command boundary.
			final boolean[] hasClose = new boolean[1];
			synchronized (this) {
				hasClose[0] = !closingProjects.isEmpty();
			}
			if (!hasClose[0])
				portfolio.forProjects(p -> hasClose[0] |= LocalProjectClose.hasPendingClose(p));
			if (!hasClose[0]) return false;
			SaveOptions allMembers = new SaveOptions();
			allMembers.setSaveAs(true);
			if (collectProjectsForSave(project, allMembers).stream().noneMatch(this::hasPendingClose)) return false;
		}
		Runnable warning = () -> Alert.warn(Messages.getString("Message.saveBlockedByClose"));
		if (UiDispatch.isDispatchThread()) warning.run();
		else UiDispatch.invokeLater(warning);
		return true;
	}

	/**
	 * Returns another open document, linked subprojects included, that needs the file at
	 * {@code target}. Writing to its current file would replace that file while its window keeps its
	 * own edits and binding. The file with the last good state of a document that could not be restored
	 * stays needed after that document was saved under another name, until the document is closed (#4176).
	 */
	public Project findOtherOpenDocumentAt(Project saving, String target) {
		if (target == null || target.isBlank()) return null;
		while (true) {
			List<OpenProjectPath> snapshot = openProjectPathSnapshot();
			Project owner = ownerOf(keyed(snapshot), saving, target);
			if (ProjectMutationState.coordinated(() -> matchesOpenProjectPathSnapshot(snapshot)))
				return owner;
		}
	}

	/** Resolves links, so it runs before any project lock is taken. */
	private static Project ownerOf(List<OpenProjectPathKey> openPaths, Project saving, String target) {
		String targetKey = LocalProjectFileAdmission.canonicalPathKey(target);
		for (OpenProjectPathKey open : openPaths)
			if (open.project() != saving && targetKey.equals(open.key())) return open.project();
		// A healthy document that was opened from the last good file goes on working in its own file.
		if (!saving.isContentUncertain() && targetKey.equals(pathKey(saving.getFileName()))) return null;
		for (OpenProjectPathKey open : openPaths)
			if (open.project() != saving && Project.sameFile(target, open.lastGoodFile())) return open.project();
		return null;
	}

	private static String pathKey(String fileName) {
		return fileName == null || fileName.isBlank() ? null : LocalProjectFileAdmission.canonicalPathKey(fileName);
	}

	private static List<OpenProjectPathKey> keyed(List<OpenProjectPath> snapshot) {
		return snapshot.stream().map(open ->
			new OpenProjectPathKey(open.project(), pathKey(open.fileName()), open.lastGoodFile())).toList();
	}

	private record OpenProjectPath(Project project, String fileName, String lastGoodFile) {
		static OpenProjectPath of(Project project) {
			return new OpenProjectPath(project, project.getFileName(), project.getLastGoodFile());
		}
	}
	private record OpenProjectPathKey(Project project, String key, String lastGoodFile) { }

	private List<OpenProjectPath> openProjectPathSnapshot() {
		return ProjectMutationState.coordinated(() -> {
			List<OpenProjectPath> snapshot = new ArrayList<>();
			// Several portfolio nodes can project the same live document. Admission and
			// revalidation must count document owners by identity, not count tree nodes.
			Set<Project> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
			portfolio.forProjects(open -> {
				if (seen.add(open)) snapshot.add(OpenProjectPath.of(open));
			});
			return snapshot;
		});
	}

	private boolean matchesOpenProjectPathSnapshot(List<OpenProjectPath> snapshot) {
		IdentityHashMap<Project, OpenProjectPath> current = new IdentityHashMap<>();
		portfolio.forProjects(open -> current.put(open, OpenProjectPath.of(open)));
		if (current.size() != snapshot.size()) return false;
		for (OpenProjectPath open : snapshot) {
			OpenProjectPath now = current.get(open.project());
			if (now == null || !java.util.Objects.equals(now.fileName(), open.fileName())
					|| !java.util.Objects.equals(now.lastGoodFile(), open.lastGoodFile()))
				return false;
		}
		return true;
	}

	/** Acquires an open intent before its asynchronous importer is scheduled. */
	public LocalProjectFileAdmission.OpenRequest requestOpenPath(String fileName) {
		return localProjectFileAdmission.requestOpen(fileName);
	}

	/** Atomically verifies open owners and reserves every output path before any writer starts. */
	public SavePathReservation tryReserveSaveTargets(List<LocalProjectFileAdmission.SaveTarget> targets) {
		LocalProjectFileAdmission.PreparedWritePaths prepared = localProjectFileAdmission.prepareWriteTargets(targets);
		while (true) {
			List<OpenProjectPath> snapshot = openProjectPathSnapshot();
			SavePathReservation denied = deniedByAnOpenDocument(keyed(snapshot), targets);
			SavePathReservation result = ProjectMutationState.coordinated(() -> {
				if (!matchesOpenProjectPathSnapshot(snapshot)) return null;
				if (denied != null) return denied;
			LocalProjectFileAdmission.WriteAttempt write = localProjectFileAdmission.tryReserveWrites(prepared);
			return new SavePathReservation(write.lease(), null, write.blockedPath());
			});
			if (result != null) return result;
		}
	}

	private static SavePathReservation deniedByAnOpenDocument(List<OpenProjectPathKey> openPaths,
			List<LocalProjectFileAdmission.SaveTarget> targets) {
		for (LocalProjectFileAdmission.SaveTarget target : targets) {
			Project owner = ownerOf(openPaths, target.owner(), target.fileName());
			if (owner != null)
				return new SavePathReservation(null, owner, LocalProjectFileAdmission.canonicalPathKey(target.fileName()));
		}
		return null;
	}

	public void warnSaveTargetAdmissionConflict(SavePathReservation conflict) {
		if (conflict == null || conflict.acquired()) return;
		warnSaveTargetIsNeeded(conflict.blockingOwner(), conflict.blockedPath());
	}

	/** Without an owner, another save or open is using the file. */
	private static void warnSaveTargetIsNeeded(Project owner, String target) {
		String current = owner == null ? target : owner.getFileName();
		// After a rescue the window shows the copy; the file is kept for the state it holds.
		boolean keptForItsState = owner != null && owner.isContentUncertain()
			&& !LocalProjectFileAdmission.canonicalPathKey(target).equals(pathKey(current));
		String message = keptForItsState ? Messages.format("Message.contentUncertain", owner.getName())
			: Messages.format("Message.saveTargetOpenInAnotherWindow", FilePathUtils.fileName(current));
		Runnable warning = () -> Alert.warn(message);
		if (UiDispatch.isDispatchThread()) warning.run();
		else UiDispatch.invokeLater(warning);
	}

	public record SavePathReservation(LocalProjectFileAdmission.WriteLease lease, Project blockingOwner, String blockedPath) {
		public boolean acquired() { return lease != null; }
	}

	/** Stops a user save before any write when another open document needs the file at its target. */
	public boolean warnIfSaveTargetsAnotherOpenDocument(Project saving, String target) {
		Project owner = findOtherOpenDocumentAt(saving, target);
		if (owner == null) return false;
		warnSaveTargetIsNeeded(owner, target);
		return true;
	}

	public void saveProject(final Project project, final SaveOptions opt) {
		if (!opt.isRecoverySnapshot() && warnIfSaveBlockedByClose(project)) return;
		Job job=getSaveProjectJob(project,opt);
		Session session=SessionFactory.getInstance().getLocalSession();
		if (job!=null){
			if (opt.isSync()) job.addSync();
			session.schedule(job);
			try {
				if (opt.isSync()) job.waitResult();
			} catch (Exception e) {
				if (e instanceof InterruptedException) {
					Thread.currentThread().interrupt();
				}
				logger.log(Level.WARNING, "Error while waiting for job result", e);
			}
		}
	}

	public Job getSaveProjectJob(final Project project, final SaveOptions opt){
		opt.setProjectFileAdmissionFactory(this);
		return getSaveProjectJob(project, opt, false);
	}

	/** The file keeps the state from before an edit that could not be taken back. */
	private static boolean warnIfSaveReplacesTheLastGoodFile(Project root, List<Project> leftOut, String target) {
		if (target == null ? root.isContentUncertain() && root.getFileName() != null : root.keepsLastGoodState(target)) {
			Alert.warn(Messages.format("Message.contentUncertain", root.getName()));
			return true;
		}
		for (Project member : leftOut) {
			if (member.keepsLastGoodState(target)) {
				Alert.warn(Messages.format("Message.contentUncertain", member.getName()));
				return true;
			}
		}
		return false;
	}

	/** Linked projects that could not be restored are not written; their files stay as they were last saved. */
	private static List<Project> uncertainLinks(List<Project> projects, Project root) {
		return projects.stream().filter(member -> member != root && member.isContentUncertain()).toList();
	}

	/** By identity: projects compare by name, and only these documents are left out. */
	private static List<Project> without(List<Project> projects, List<Project> leftOut) {
		if (leftOut.isEmpty()) return projects;
		return projects.stream().filter(member -> leftOut.stream().noneMatch(left -> left == member)).toList();
	}

	/**
	 * A reference's insertion mode is independent of the child's own document mode.
	 * A master may write a child only when at least one loaded path from the master
	 * is writable. Compare owners by identity and do not mistake consolidated
	 * descendant rows for direct links from the current project.
	 */
	private record LinkedSavePath(Project child, boolean writable) {}

	private static Set<Project> readOnlyLinkedMembers(Project root) {
		Map<Project, List<LinkedSavePath>> edges = new IdentityHashMap<>();
		collectLinkedSaveEdges(root, edges, java.util.Collections.newSetFromMap(new IdentityHashMap<>()),
			java.util.Collections.newSetFromMap(new IdentityHashMap<>()));
		Set<Project> writable = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		Set<Project> readOnly = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		visitLinkedSavePaths(root, true, edges, writable, readOnly);
		readOnly.removeIf(writable::contains);
		return readOnly;
	}

	private static void collectLinkedSaveEdges(Project observed, Map<Project, List<LinkedSavePath>> edges,
			Set<Project> scanned, Set<SubProj> seenReferences) {
		if (observed == null || !scanned.add(observed)) return;
		for (Iterator<Task> tasks = observed.getTaskOutlineIterator(); tasks.hasNext();) {
			Task task = tasks.next();
			if (!(task instanceof SubProj reference)) continue;
			Project child = reference.getSubproject();
			if (child == null) continue;
			if (seenReferences.add(reference)) {
				// Consolidated rows can expose an intermediate project's links
				// even if that project has no ordinary tasks and its own outline
				// iterator is empty. Record the actual originating document.
				Project owner = task.getOwningProject() == null ? task.getProject() : task.getOwningProject();
				// An ambiguous owner may not authorize a write.
				edges.computeIfAbsent(owner == null ? observed : owner, ignored -> new ArrayList<>())
					.add(new LinkedSavePath(child, owner != null && !task.isSubprojectReadOnly() && !child.isReadOnly()));
			}
			collectLinkedSaveEdges(child, edges, scanned, seenReferences);
		}
	}

	private static void visitLinkedSavePaths(Project owner, boolean writablePath,
			Map<Project, List<LinkedSavePath>> edges, Set<Project> writable, Set<Project> readOnly) {
		if (owner == null || !(writablePath ? writable : readOnly).add(owner)) return;
		for (LinkedSavePath path : edges.getOrDefault(owner, List.of()))
			visitLinkedSavePaths(path.child(), writablePath && path.writable(), edges, writable, readOnly);
	}

	private Job getSaveProjectJob(final Project project, final SaveOptions opt, boolean closeAfterSave) {
		// Close saves dirty members only. Including clean members just because
		// a writer was chosen can overwrite a read-only master or child.
		Project annotationOwner = opt.getAnnotationOnlyNativeSaveOwner();
		List<Project> projects;
		if (annotationOwner != null) {
			if (annotationOwner != project || !opt.isLocal() || closeAfterSave || opt.isRecoverySnapshot()
					|| opt.isExportOnly() || project.isReadOnly() || !FileHelper.isMpoFile(opt.getFileName())
					|| (!opt.isSaveAs() && !java.util.Objects.equals(project.getFileName(), opt.getFileName())))
				return null;
			projects = List.of(project);
		} else {
			projects = collectProjectsForSave(project, closeAfterSave ? new SaveOptions() : opt);
		}
		Set<Project> readOnlyLinks = opt.isRecoverySnapshot() || annotationOwner != null
				|| projects.stream().noneMatch(member -> member != project)
			? Set.of() : readOnlyLinkedMembers(project);
		if (closeAfterSave) {
			if (opt.isSaveAs()) {
				// The ordinary list includes even clean linked documents when a root
				// Save As was selected: no root write may replace any of those files.
				List<Project> branch = collectProjectsForSave(project, opt);
				for (Project linked : branch) {
					if (linked != project && FilePathUtils.sameFileIdentity(opt.getFileName(), linked.getFileName())) {
						Alert.warn(Messages.format("Message.closeSaveTargetsLinkedProject", getDisplayNameForSavePrompt(linked)));
						return null;
					}
				}
				UnloadedLinkedCloseSaveConflict unloaded = findUnloadedLinkedCloseSaveConflict(branch, opt.getFileName());
				if (unloaded != null) {
					Alert.warn(unloaded.exactPath()
						? Messages.format("Message.closeSaveTargetsLinkedProject", FilePathUtils.fileName(unloaded.path()))
						: Messages.getString("Message.closeSaveUnloadedLinkNeedsNewTarget"));
					return null;
				}
			}
			// Don't start a partial branch write if any dirty member cannot be
			// persisted. Retargeting a child during close would leave the
			// already-written master referencing the old source.
			for (Project member : projects) {
				String target = member == project && opt.getFileName() != null
					? opt.getFileName() : member.getFileName();
				if (readOnlyLinks.contains(member) && !member.isReadOnly()) {
					Alert.warn(Messages.format("Message.linkedNotSavedReadOnlyReference", member.getName()));
					return null;
				}
				if (member.isReadOnly() || target == null || FileHelper.requiresSaveAs(target)
					|| LinkedSubprojectPathPolicy.isExtractionPath(target)) {
					Alert.warn(Messages.format("Message.closeSaveNeedsNativeTarget", getDisplayNameForSavePrompt(member)));
					return null;
				}
			}
		}
		// A recovered document no longer knows that its content is uncertain, so saving it
		// would replace the last good file. An earlier snapshot, if any, stays.
		if (opt.isRecoverySnapshot() && project.isContentUncertain()) return null;
		List<Project> leftOut = uncertainLinks(projects, project);
		if (!leftOut.isEmpty()) {
			projects = new ArrayList<>(projects);
			// Projects compare by name; a healthy project may share the name of one that is left out.
			projects.removeIf(member -> leftOut.stream().anyMatch(left -> left == member));
		}
		// A linked project that is open as read-only is never written with its master. A close save has
		// refused above already, and a recovery snapshot refuses the whole branch below.
		List<Project> readOnly = closeAfterSave || opt.isRecoverySnapshot() ? List.of()
			: projects.stream().filter(member -> member != project
				&& (member.isReadOnly() || readOnlyLinks.contains(member))).toList();
		projects = without(projects, readOnly);
		if (!opt.isRecoverySnapshot() && warnIfSaveReplacesTheLastGoodFile(project, leftOut, opt.getFileName()))
			return null;
		// Issue #2300: a chosen target that is another open document's file would
		// replace that file while its window keeps its own edits and binding.
		if (!opt.isRecoverySnapshot() && warnIfSaveTargetsAnotherOpenDocument(project, opt.getFileName()))
			return null;
		if (!opt.isRecoverySnapshot() && !leftOut.isEmpty())
			Alert.warn(Messages.format("Message.linkedNotSavedContentUncertain",
				leftOut.stream().map(Project::getName).collect(java.util.stream.Collectors.joining(", "))));
		List<Project> unsavedReadOnly = readOnly.stream().filter(member ->
			member.needsSaving() || member.getGanttAnnotationState().pending()).toList();
		List<Project> readOnlyDocuments = unsavedReadOnly.stream().filter(Project::isReadOnly).toList();
		List<Project> readOnlyReferences = unsavedReadOnly.stream().filter(member -> !member.isReadOnly()).toList();
		if (!readOnlyDocuments.isEmpty())
			Alert.warn(Messages.format("Message.linkedNotSavedReadOnly",
				readOnlyDocuments.stream().map(Project::getName).collect(java.util.stream.Collectors.joining(", "))));
		if (!readOnlyReferences.isEmpty())
			Alert.warn(Messages.format("Message.linkedNotSavedReadOnlyReference",
				readOnlyReferences.stream().map(Project::getName).collect(java.util.stream.Collectors.joining(", "))));
		// Recovery currently stores and restores one project file. Saving a linked
		// branch would send children after the root to their original file names,
		// overwriting user data instead of creating recovery snapshots.
		if (opt.isRecoverySnapshot() && (projects.size() > 1 || hasLocalFileDependencies(project))) {
			throw new IllegalStateException("Recovery snapshot skipped: linked project branches are not supported yet");
		}
		// Normalize dates only after the recovery branch has passed its safety check.
		for (Project savedProject : projects)
			savedProject.setEarliestAndLatestDatesFromSchedule();  // external constraints determine subproject dates
		if (projects.size()>0){
			Session session=SessionFactory.getInstance().getLocalSession();
			final SaveOptions o=(SaveOptions)opt.clone();
			o.setProjectFileAdmissionFactory(this);
			if (closeAfterSave) o.requireCurrentRevisionForClose();
			// A master-save job can contain only a dirty child, or both the
			// master and several children.  In either case each member must retain
			// its own file location; applying the master's requested path would
			// overwrite the wrong project file.
			// Keep the explicit Save As target for the root document. Linked
			// children retain their own persisted file names; LocalSession assigns
			// the requested name only to the first project in this branch.
			o.setPostSaving(obj -> {
				Project p = (Project)obj;
				if (!opt.isRecoverySnapshot() && !opt.isExportOnly()) {
					p.setAllTasksAsUnchangedFromPersisted(true);
					p.validateNewDistributionMap();
					portfolio.handleExternalTasks(p,false, true); 		// external link handling
				}
				if (opt.getPostSaving()!=null) opt.getPostSaving().accept(obj); //id, combobox update
			});
			Job job=session.getSaveProjectJob(projects,o);
			// Recovery writes are independent jobs. Distinct admission keys do not bypass
			// the queue-wide file writer exclusion, and ordinary Save retains its existing key.
			if (job != null && o.isRecoverySnapshot())
				job.setQueueAdmissionKey("auto-recovery:" + java.util.UUID.randomUUID());
			return job;
		}
		return null;
	}

	record UnloadedLinkedCloseSaveConflict(String path, boolean exactPath) { }

	/** Compares persisted link names without opening, registering, or resolving the link itself. */
	static UnloadedLinkedCloseSaveConflict findUnloadedLinkedCloseSaveConflict(List<Project> branch, String selected) {
		String firstUnresolved = null;
		for (Project owner : branch) {
			if (!owner.isLocal()) continue;
			for (Iterator<Task> tasks = owner.getTaskOutlineIterator(); tasks.hasNext();) {
				Task task = tasks.next();
				if (!(task instanceof SubProj reference) || reference.getLoadStatus() != SubProj.LoadStatus.NOT_LOADED
					|| (task.getOwningProject() != null && task.getOwningProject() != owner)) continue;
				// Use the effective path used by restore; remembered canonical paths
				// can be stale after a move, rebasing, or embedded extraction.
				String link = reference.getSubprojectFile();
				if (!FileHelper.isMpoFile(link)
					|| LinkedSubprojectPathPolicy.classify(owner.getFileName(), link) != LinkedSubprojectPathPolicy.Decision.OPEN) continue;
				if (LinkedSubprojectPathPolicy.sameLocalPathLexically(link, selected))
					return new UnloadedLinkedCloseSaveConflict(link, true);
				if (firstUnresolved == null) firstUnresolved = link;
			}
		}
		// A persisted link could itself be a symlink to an existing chosen file.
		// No serialized identity proves the two paths are distinct. Inspect only
		// the user-selected path, without following its final link, and require
		// a fresh name if the destination already exists or cannot be verified.
		return firstUnresolved != null && !isDefinitelyNewCloseSaveTarget(selected)
			? new UnloadedLinkedCloseSaveConflict(firstUnresolved, false) : null;
	}

	private static boolean isDefinitelyNewCloseSaveTarget(String selected) {
		if (selected == null || selected.isBlank()) return false;
		try {
			Path target = Path.of(selected);
			return target.isAbsolute() && Files.notExists(target, LinkOption.NOFOLLOW_LINKS);
		} catch (InvalidPathException | SecurityException failure) {
			return false;
		}
	}

	List<Project> collectProjectsForSave(Project project, SaveOptions opt) {
		// Save the project and all of its subprojects
		final List<Project> projects=new ArrayList<>();
		DeepChildWalker.recursivelyTreatBranch(portfolio.getNodeModel(), project, arg0 -> {
			Node n=(Node)arg0;
			Object impl = n.getImpl();
			if (impl instanceof Project p){
				// A child may be modified while the master's own document stays
				// clean.  Save each dirty member of the branch independently;
				// inheriting only the root's dirty flag silently lost that child.
				if (writesInSaveOf(project, p, opt)) {
					projects.add(p);
				}
			}
		});
		// A locally reopened linked child can be materialized beneath its SubProj
		// reference before it is represented as a portfolio branch.  Include that
		// real master hierarchy as well, otherwise Save on a clean master loses a
		// dirty child that is visible in the consolidated Gantt.
		// Projects compare by name, but two linked files can hold projects of one name: compare identities.
		collectLinkedProjectsForSave(project, project, opt, projects,
			java.util.Collections.newSetFromMap(new IdentityHashMap<>()));
		return projects;
	}

	/** A single-document file operation must not silently act on linked owners. */
	static boolean hasLocalFileDependencies(Project project) {
		if (project == null) return false;
		String pool = project.getSharedResourcePoolFile();
		if (pool != null && !pool.isBlank()) return true;
		for (Iterator<Task> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = iterator.next();
			if (task instanceof SubProj) return true;
			String external = task.getExternalProjectFile();
			if (external != null && !external.isBlank()) return true;
		}
		return false;
	}

	/** Determines whether one project in a master-save branch must be persisted. */
	static boolean shouldIncludeInBranchSave(Project project, SaveOptions options) {
		if (project == null) return false;
		if (project.needsSaving() || options.isSaveAs()) return true;
		// Listed so that the save can name it as not saved (#3423).
		if (options.getImporter() != null && project.isContentUncertain()) return true;
		// A view choice does not mark a project as changed, but a save from the user writes it.
		return options.getImporter() != null && project.getGanttAnnotationState().pending()
			&& FileHelper.isMpoFile(project.getFileName());
	}

	/** The saved document itself is written by every save from the user; a linked one only when it has something new. */
	private static boolean writesInSaveOf(Project saved, Project member, SaveOptions options) {
		return shouldIncludeInBranchSave(member, options) || member == saved && options.getImporter() != null;
	}

	private static void collectLinkedProjectsForSave(Project saved, Project project, SaveOptions options,
			List<Project> projects, Set<Project> visited) {
		if (project == null || !visited.add(project))
			return;
		if (writesInSaveOf(saved, project, options) && projects.stream().noneMatch(listed -> listed == project)) {
			projects.add(project);
		}
		for (Iterator<Task> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = iterator.next();
			if (task instanceof SubProj reference)
				collectLinkedProjectsForSave(saved, reference.getSubproject(), options, projects, visited);
		}
	}




	//CLOSE PROJECTS



	public Job getCloseProjectsOnServerJob(Project project){
		// Save the project and all of its subprojects
		final List<Project> projects=new ArrayList<>();
		DeepChildWalker.recursivelyTreatBranch(portfolio.getNodeModel(), project, arg0 -> {
			Object impl = ((Node)arg0).getImpl();
			if (impl instanceof Project childProject){
				projects.add(childProject);
			}
		});
		if (projects.size()>0){
			Session session=SessionFactory.getInstance().getLocalSession();
			Job job=session.getCloseProjectsJob(projects);
			return job;
		}
		return null;
	}


	public Job getCloseProjectsOnServerJob(Collection<Project> projects) {
		int projectCount = projects == null ? 0 : projects.size();
		List<Project> localProjects = new ArrayList<>(projectCount);
		List<Project> serverProjects = new ArrayList<>(projectCount);
		for (Project project : projects) {
			if (project.isReadOnly()) continue;
			if (project.isLocal()) localProjects.add(project);
			else serverProjects.add(project);
		}
		Job job=null;
		if (localProjects.size()>0) job=SessionFactory.getInstance().getLocalSession().getCloseProjectsJob(projects);
		if (serverProjects.size()>0){
			Job j=SessionFactory.getInstance().getLocalSession().getCloseProjectsJob(projects);
			if (job==null) job=j;
			else job.addJob(j);
		}
		return job;
	}

	public int promptForSave(Project project, boolean allowCancel) {
		String text = Messages.format("Format.threeParts",
				Messages.getString("Message.saveProjectBeforeClosing1"), getDisplayNameForSavePrompt(project),
				Messages.getString("Message.saveProjectBeforeClosing2"));
		if (allowCancel)
			return Alert.confirm(text);
		else
			return Alert.confirmYesNo(text);
	}

	static SaveOptions prepareLocalCloseSaveOptions(Project project, Function<String, String> chooseTarget) {
		if (project == null || !project.isLocal()) return null;
		String sourceFileName = project.getFileName();
		boolean needsSaveAs = sourceFileName == null || FileHelper.requiresSaveAs(sourceFileName);
		String fileName = sourceFileName;
		if (needsSaveAs) {
			String suggested = sourceFileName == null ? project.getGuessedFileName()
				: FileHelper.defaultNativeSaveAsFileName(sourceFileName, false);
			fileName = chooseTarget == null ? null : chooseTarget.apply(suggested);
		}
		if (fileName == null) return null;

		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setSaveAs(needsSaveAs || !fileName.equals(sourceFileName));
		LocalSession.configureUserSaveTarget(options, fileName);
		if (options.isExportOnly()) {
			Alert.warn(Messages.getString("Message.closeSaveExportOnly"));
			return null; // Do not enqueue any part of the close job.
		}
		return options;
	}

	/** The name that a question about closing a document shows for it. */
	public static String getDisplayNameForSavePrompt(Project project) {
		if (project == null)
			return Messages.getString("Text.Untitled");
		String fileName = project.getFileName();
		if (fileName != null && fileName.trim().length() > 0)
			return FilePathUtils.fileName(fileName);
		String projectName = project.getName();
		if (projectName != null && projectName.trim().length() > 0)
			return projectName;
		return Messages.getString("Text.Untitled");
	}

	/**
	 * @param project
	 * @param allowCancel
	 * @param prompt
	 * @return null if cancelled
	 */
	public Job getRemoveProjectJob(final Project project, boolean allowCancel, boolean prompt,boolean calledFromSwing) {
		return getRemoveProjectJob(project, allowCancel, prompt, calledFromSwing, null);
	}

	/** Desktop state needed at the accepted-close boundary, without a file write. */
	public interface CloseView {
		boolean hasUncommittedEdit(Project project);
		WorkspaceSetting captureWorkspace(Project project);
		/** Runs the questions of one close and the warnings after them; {@link #questionAnswered} reports each question. */
		default <T> T whileAsking(Project project, Supplier<T> questions) { return questions.get(); }
		/** A question about closing the project has closed, whatever the answer. */
		default void questionAnswered(Project project) { }
	}

	Job getRemoveProjectJob(final Project project, boolean allowCancel, boolean prompt, boolean calledFromSwing,
			CloseView view) {
		RemovalPlan plan = planRemoval(project, allowCancel, prompt, calledFromSwing, view);
		return plan == null ? null : plan.job();
	}

	private record RemovalPlan(Job job, LocalProjectClose close) {}

	private RemovalPlan planRemoval(Project project, boolean allowCancel, boolean prompt, boolean calledFromSwing,
			CloseView view) {
		return view == null ? askAndPlanRemoval(project, allowCancel, prompt, calledFromSwing, null)
			: view.whileAsking(project, () -> askAndPlanRemoval(project, allowCancel, prompt, calledFromSwing, view));
	}

	private RemovalPlan askAndPlanRemoval(final Project project, boolean allowCancel, boolean prompt,
			boolean calledFromSwing, CloseView view) {
		Node root = portfolio.getNodeModel().search(project);
		if (root != null && root.getImpl() != project) return null;
		LocalProjectClose localClose = project.isLocal() && root != null
			? LocalProjectClose.captureConsent(portfolio.getNodeModel(), project) : null;
		if (project.isLocal() && root != null && localClose == null) return null;
		Job job=null;
		if (prompt && (project.needsSaving()
				|| (project.isLocal() && !collectProjectsForSave(project, new SaveOptions()).isEmpty()))) {

			int promptResult = promptForSave(project,allowCancel);
			if (view != null) view.questionAnswered(project);
			if (promptResult == Alert.YES_OPTION){
				boolean verifyDeferredSave = localClose != null && localClose.coversDeferredStandaloneSave();
				if (verifyDeferredSave && !localClose.isStandaloneSaveConsentCurrent()) {
					Alert.warn(Messages.getString("Message.closeDocumentChangedWhileWaiting"));
					return null;
				}
				SaveOptions opt=new SaveOptions();
				opt.setLocal(project.isLocal());
				if (project.isLocal() && project.needsSaving()) {
					opt=prepareLocalCloseSaveOptions(project, suggested ->
						SessionFactory.getInstance().getLocalSession().chooseFileName(true, suggested));
					if (view != null) view.questionAnswered(project);
					if (opt == null) return null;
					if (view != null && localClose != null && opt.isSaveAs() && FileHelper.isMpoFile(opt.getFileName())) {
						String destination = opt.getFileName();
						opt.setConfirmedNativeSave((savedProject, receipt) ->
							localClose.confirmFirstNativeSave(savedProject, destination, receipt));
					}
				}
				if (verifyDeferredSave) {
					opt.checkStandaloneCloseBeforeWrite(runningJob -> {
						if (!runningJob.isCanceled() && !localClose.beginDeferredStandaloneSave(runningJob))
							rejectLocalClose(runningJob, "Message.closeDocumentChangedWhileWaiting");
					});
				}
				job=getSaveProjectJob(project, opt, project.isLocal());
				if (project.isLocal() && job == null) return null;
			}
			else if (promptResult == Alert.CANCEL_OPTION)
				return null;
		}

		boolean saved = job != null;
		final List<Node> toRemove = new ArrayList<>();
		final List<Project> projects = new ArrayList<>();
		DeepChildWalker.recursivelyTreatBranch(portfolio.getNodeModel(), project, arg0 -> {
			Node node = (Node)arg0;
			if (node == null)
				return;
			Object impl = node.getImpl();
			if (!(impl instanceof Project p))
				return;
			toRemove.add(node);
			projects.add(p);
		});


		Job closeProjectJob=getCloseProjectsOnServerJob(projects);
		if (closeProjectJob==null){
			closeProjectJob=new Job(SessionFactory.getInstance().getJobQueue(),"closeProjects","Closing...",false);

		}
		if (job==null) job=closeProjectJob;
		else {
			if (project.isLocal()) {
				job.addSwingRunnable(new JobRunnable("Local: check saved branch before close") {
					@Override public Object run() {
						// An earlier or previously clean member may have changed
						// while a later linked member was writing its own file.
						if (!collectProjectsForSave(project, new SaveOptions()).isEmpty())
							LocalSession.cancelUnconfirmedClose(getJob());
						return null;
					}
				});
			}
			job.addJob(closeProjectJob);
		}


		if (localClose != null) {
			// Distinct local documents can request Close while another document
			// has a reversible collaboration wait. The visible job name remains
			// unchanged, but those independent requests cannot be coalesced.
			job.setQueueAdmissionKey("close-local-project:" + project.getUniqueId());
			appendLocalClose(job, localClose, project, saved, view);
			return new RemovalPlan(job, localClose);
		}

		// Unregistered and non-local projects retain the existing close route.
		job.addRunnable(new JobRunnable("Local: endCollaboration"){
			public Object run() throws Exception{
				endCollaboration(project);
				for (Project p : projects)
					endCollaboration(p);
				return null;
			}
		},false,false,false,false);
		job.addRunnable(new JobRunnable("Local: closeProjects"){
			public Object run() throws Exception{
				com.microproject.transaction.ProjectMutationState.coordinated(() -> detachCloseNodes(toRemove));
				// No forced garbage collection here: a full collection stops every thread, the window's
				// included, once per closed project.  The collector frees the project anyway.
   	    	return null; //return not used anyway
			}
		},/*!calledFromSwing*/false,false,calledFromSwing,false);
		return new RemovalPlan(job, null);
	}

	private void appendLocalClose(Job job, LocalProjectClose close, Project project, boolean saved, CloseView view) {
		job.addSwingRunnable(new JobRunnable("Local: prepare close without stopping collaboration") {
			@Override public Object run() {
				// Child jobs are composed into desktop Quit. Attach rollback to the
				// executing job, not to the original child which will not run.
				Job runningJob = getJob();
				runningJob.addCompletionRunnable(close::releaseRejectedPreparation);
				if (!close.prepare(saved, () -> collectProjectsForSave(project, new SaveOptions()).isEmpty()))
					rejectLocalClose(runningJob, "Message.closeDocumentChangedWhileWaiting");
				return null;
			}
		});
		job.addRunnable(new JobRunnable("Local: wait for collaboration operations") {
			@Override public Object run() {
				Job runningJob = getJob();
				if (!close.awaitQuiescence(runningJob::isCanceled) && !runningJob.isCanceled())
					rejectLocalClose(runningJob, "Message.closeCollaborationBusy");
				return null;
			}
		});
		job.addSwingRunnable(new JobRunnable("Local: accept and detach exact close branch") {
			@Override public Object run() {
				Job runningJob = getJob();
				if (!close.accept(nodes -> detachCloseNodes(nodes, false), view, runningJob::isCanceled)
						&& !runningJob.isCanceled())
					rejectLocalClose(runningJob, "Message.closeDocumentChangedWhileWaiting");
				return null;
			}
		});
		job.addRunnable(new JobRunnable("Local: await accepted close cleanup") {
			@Override public Object run() {
				close.awaitAcceptedCleanup();
				return null;
			}
		});
	}

	private static void rejectLocalClose(Job job, String warning) {
		job.cancel();
		UiDispatch.invokeLater(() -> Alert.warn(Messages.getString(warning)));
	}

	private void detachCloseNodes(List<Node> toRemove) {
		detachCloseNodes(toRemove, true);
	}

	private void detachCloseNodes(List<Node> toRemove, boolean resolveExternalPathsHere) {
		List<Project> closing = new ArrayList<>(toRemove.size());
		List<Runnable> retiredPoolBoundaries = new ArrayList<>();
		for (Node node : toRemove) {
			Project p = (Project) node.getImpl();
			var pool = p.getResourcePool();
			var poolHistory = pool.getUndoController();
			boolean directShareOwner = com.microproject.model.resource.SharedResourcePoolService.isDirectShareOwner(p);
			if (resolveExternalPathsHere) portfolio.handleExternalTasks(p, false, false);
			p.getResourcePool().removeProject(p);
			p.disconnect();
			DirectSharedPoolClose.retireAssignments(p);
			if (p.getUndoController() != null) p.getUndoController().retireOwner(p);
			if (poolHistory != null) poolHistory.retireOwner(p);
			if (poolHistory != null && poolHistory.getDataFactory() == p && poolHistory.isOwnerRetired())
				retiredPoolBoundaries.add(() -> pool.detachClosedHistoryOwner(p, poolHistory, directShareOwner));
			closing.add(p);
		}
		removePortfolioNodesAndPublish(portfolio.getNodeModel(), toRemove);
		// Only publish an inert replacement after the exact branch was removed.
		for (Runnable boundary : retiredPoolBoundaries)
			com.microproject.transaction.ProjectMutationState.publishAfterAllScopes(boundary);
		for (Project p : closing)
			com.microproject.model.resource.ResourcePoolFactory.getInstance().retireClosedPool(p.getResourcePool());
		for (Project p : closing)
			com.microproject.transaction.ProjectMutationState.publishAfterAllScopes(
				() -> portfolio.getObjectEventManager().fireDeleteEvent(this, p));
	}

	/** Holds an accepted branch's embedded artifacts until its exact sessions stop. */
	public void afterAcceptedCloseTransportCleanup(Project project, Runnable release) {
		LocalProjectClose.afterTransportCleanup(project, release);
	}

	private static void endCollaboration(Project project) {
		CollaborationSession session = project.getCollaborationSession();
		if (session == null)
			return;
		project.setCollaborationSession(null);
		if (!session.stopAndAwaitClose(CollaborationSession.CLOSE_OPERATION_WAIT_TIMEOUT_MS)) {
			logger.warning("Collaboration cleanup timed out or failed during project close; collaboration files may remain for recovery");
		}
	}

	static void removePortfolioNodesAndPublish(NodeModel nodeModel, List<Node> nodes) {
		java.util.IdentityHashMap<Node, Boolean> seen = new java.util.IdentityHashMap<>();
		List<Node> removedNodes = new ArrayList<>();
		for (Node node : nodes) {
			for (java.util.Enumeration<?> enumeration = ((NodeBridge)node).postorderEnumeration(); enumeration.hasMoreElements();) {
				Node removed = (Node)enumeration.nextElement();
				if (seen.put(removed, Boolean.TRUE) == null)
					removedNodes.add(removed);
			}
		}
		for (Node node : nodes)
			nodeModel.remove(node, NodeModel.SILENT);
		com.microproject.transaction.ProjectMutationState.publishAfterAllScopes(
			() -> nodeModel.getHierarchy().fireRemoval(removedNodes.toArray(Node[]::new)));
	}

	public void removeProject(final Project project, boolean allowCancel, boolean prompt,boolean calledFromSwing) {
		removeProject(project, allowCancel, prompt, calledFromSwing, null);
	}

	public void removeProject(final Project project, boolean allowCancel, boolean prompt, boolean calledFromSwing,
			CloseView view) {
		if (project == null)
			return;
		final Set<Long> closingIds = collectProjectBranchIds(project);
		if (closingIds.isEmpty() || containsClosingProject(closingIds))
			return;
		RemovalPlan plan = planRemoval(project, allowCancel, prompt, calledFromSwing, view);
		if (plan != null) { // if not cancelled
			Job job = plan.job();
			if (!beginClosingProjects(closingIds))
				return;
			job.addCompletionRunnable(() -> {
				// The runtime rollback callback for composed Quit is appended later.
				// Normal close must release its reversible gate before exposing the
				// old close-ID waiters to reentry after a cancellation or timeout.
				if (plan.close() != null) plan.close().releaseRejectedPreparation();
				LocalProjectClose.afterCloseCompleted(project, () -> {
					Runnable complete = () -> completeProjectClosings(closingIds);
					if (calledFromSwing && !UiDispatch.isDispatchThread())
						UiDispatch.invokeLater(complete);
					else
						complete.run();
				});
			});
			try {
				if (!job.getJobQueue().trySchedule(job))
					completeProjectClosings(closingIds);
			} catch (RuntimeException e) {
				completeProjectClosings(closingIds);
				throw e;
			}
		}
	}

	private synchronized boolean containsClosingProject(Collection<Long> ids) {
		for (Long id : ids) {
			if (closingProjects.contains(id))
				return true;
		}
		return false;
	}

	private Set<Long> collectProjectBranchIds(final Project project) {
		final Set<Long> ids = new HashSet<>();
		ids.add(Long.valueOf(project.getUniqueId()));
		DeepChildWalker.recursivelyTreatBranch(portfolio.getNodeModel(), project, value -> {
			Node node = (Node) value;
			if (node == null)
				return;
			if (node.getImpl() instanceof Project descendant)
				ids.add(Long.valueOf(descendant.getUniqueId()));
		});
		return ids;
	}

	public void doRemoveProject(Project project,boolean calledFromSwing) {
		Job job=projectFactory.getPortfolio().getRemoveProjectJob(project,calledFromSwing);
		if (job!=null) {
			SessionFactory.getInstance().getLocalSession().schedule(job);
			com.microproject.transaction.ProjectMutationState.coordinated(
				() -> portfolio.handleExternalTasks(project,false, false)); // external link handling
		}

	}
	/**
	 * @return Returns the portfolio.
	 */
	public Portfolio getPortfolio() {
		return portfolio;
	}

	public Collection<Project> getDirtyProjectList() {
		return portfolio.getDirtyProjectList();
	}
	public Collection<Project> getWritableProjectsList() {
		return portfolio.getWritableProjectList();
	}
	public boolean isResourcePoolOpenAndWritable() {
		return portfolio.isResourcePoolOpenAndWritable();
	}

}
