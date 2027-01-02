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
package com.microproject.session;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Level;
import java.util.logging.Logger;


import com.microproject.port.SessionImporter;
import com.microproject.port.SessionImporterProvider;
import com.microproject.port.SessionImporterRegistry;
import com.microproject.port.PortRegistry;
import com.microproject.port.SaveFailureFeedback;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.job.Job;
import com.microproject.job.JobRunnable;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.LocalProjectFileAdmission;
import com.microproject.persistence.data.ProjectData;
import com.microproject.i18n.Messages;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.FilePathUtils;
import com.microproject.util.OpenProjectFileIdentity;

public class LocalSession extends AbstractSession{
	private static final Logger logger = Logger.getLogger(LocalSession.class.getName());
	/** Stable format keys; legacy class-name aliases are registered by exchange. */
	public static final String LOCAL_PROJECT_IMPORTER = "pod";
	public static final String MPO_PROJECT_IMPORTER = "mpo";
	public static final String MICROSOFT_PROJECT_IMPORTER = "mspdi";
	private static final SessionImporterRegistry IMPORTER_REGISTRY = createImporterRegistry();
	private static final PortRegistry PORT_REGISTRY = createPortRegistry();
	private static final int DESCRIPTOR_SCAN_DEPTH = 2;

	private static SessionImporterRegistry createImporterRegistry() {
		SessionImporterRegistry registry = new SessionImporterRegistry();
		try {
			ServiceLoader.load(SessionImporterProvider.class).forEach(provider -> {
				try {
					provider.register(registry);
				} catch (RuntimeException ex) {
					logger.log(Level.WARNING, "Failed to register file importer provider", ex);
				}
			});
		} catch (ServiceConfigurationError ex) {
			logger.log(Level.WARNING, "Failed to discover session importer providers", ex);
		}
		return registry;
	}

	private static PortRegistry createPortRegistry() {
		PortRegistry registry = new PortRegistry();
		try {
			ServiceLoader.load(SessionImporterProvider.class).forEach(provider -> {
				try {
					provider.registerPorts(registry);
				} catch (RuntimeException ex) {
					logger.log(Level.WARNING, "Failed to register typed exchange ports", ex);
				}
			});
		} catch (ServiceConfigurationError ex) {
			logger.log(Level.WARNING, "Failed to discover typed exchange ports", ex);
		}
		return registry;
	}

	/** Typed port registry used by application orchestration. */
	public static PortRegistry getPortRegistry() {
		return PORT_REGISTRY;
	}
	private final Map<Long, String> descriptorFiles = Collections.synchronizedMap(new HashMap<>());
	
	
	private static final long DOCUMENT_LOAD_SEED = -1_000_000_000L;
	// Zero means "no ID" to a document and its resources.
	protected long localSeed = 1L;
	/** IDs of opened files that the counter has not passed yet; new objects must not get them too. */
	private final Set<Long> loadedIds = new HashSet<>();
	private final ThreadLocal<DocumentLoadIds> documentLoadIds = new ThreadLocal<>();

	public long getId(){
		DocumentLoadIds load = documentLoadIds.get();
		return load == null ? newPersistentId() : load.next++;
	}

	/** An ID that a native file keeps unchanged: never negative, and not one that an opened file already uses. */
	public synchronized long newPersistentId() {
		long id;
		do {
			id = localSeed++;
		} while (loadedIds.remove(id));
		return id;
	}

	private synchronized void reserveId(long id) {
		if (id >= localSeed) loadedIds.add(id);
	}

	/**
	 * Issue #227/#268: internal objects (standard calendars, the scheduling algorithm's task, the
	 * unassigned resource, default assignments) mint their identity while a serialized document loads.
	 * They count from a fixed base so that every load produces the same IDs. Only the loading thread
	 * sees these negative IDs, and only until the returned scope is closed: a native file cannot keep
	 * them, so nothing the user creates afterwards may get one (#4126).
	 */
	public DocumentLoadIds openDocumentLoadIds() {
		return new DocumentLoadIds();
	}

	public final class DocumentLoadIds implements AutoCloseable {
		private final DocumentLoadIds outer = documentLoadIds.get();
		private long next = DOCUMENT_LOAD_SEED;

		private DocumentLoadIds() {
			documentLoadIds.set(this);
		}

		@Override public void close() {
			if (outer == null) documentLoadIds.remove();
			else documentLoadIds.set(outer);
		}
	}

	/** Keeps the IDs that resources read from a file have, or get when they are saved, away from later objects. */
	public void reserveIds(ResourcePool pool) {
		for (Resource resource : pool.getResourceList()) {
			reserveId(resource.getUniqueId());
			// A save writes the external ID as the UID when there is one.
			if (resource instanceof ResourceImpl implementation) reserveId(implementation.getExternalId());
		}
	}

    public Job getCloseProjectsJob(final Collection<Project> projects){
    	Job job=new Job(jobQueue,"closeProjects","Closing...",false);
    	job.addRunnable(new JobRunnable("LocalAccess: closeProjects",0.1f){
    		public Object run() throws Exception{
				setProgress(1.0f);
    			return null;
    		}
    	});
    	job.addExceptionRunnable(new JobRunnable("Local: exception"){
    		public Object run() throws Exception{
			logJobFailure("Failed to close local projects", job.getFailureException());
				Alert.error(Messages.getString("Message.LocalOperationError"));
    			return null;
    		}
    	});
    	return job;
    }

    public Job getLoadProjectDescriptorsJob(final List<ProjectData> descriptors) {
    	final Job job = new Job(jobQueue, "loadProjectDescriptors", "Loading...", false);
    	job.addRunnable(new JobRunnable("LocalAccess: loadProjectDescriptors", 1.0f) {
    		public Object run() throws Exception {
    			List<ProjectData> loadedDescriptors = loadLocalProjectDescriptors();
    			descriptors.clear();
    			descriptors.addAll(loadedDescriptors);
    			setProgress(1.0f);
    			return loadedDescriptors;
    		}
    	});
    	return job;
    }

    public String getProjectFile(long id) {
    	synchronized (descriptorFiles) {
    		return descriptorFiles.get(Long.valueOf(id));
    	}
    }

	private void setCancelMonitorClosure(Job job) {
		job.setCancelMonitorClosure(ignored -> {
			logger.fine("Monitor Canceled");
			jobQueue.endCriticalSection(job);
		});
	}

	private List<ProjectData> loadLocalProjectDescriptors() {
    	LinkedHashSet<String> seenPaths = new LinkedHashSet<String>();
    	List<ProjectData> descriptors = new ArrayList<ProjectData>();
    	for (File root : getDescriptorRoots()) {
    		collectProjectFiles(root, seenPaths, descriptors, 0);
    	}
		descriptors.sort((left, right) -> {
			Date leftDate = left.getLastModificationDate();
			Date rightDate = right.getLastModificationDate();
			if (leftDate != null && rightDate != null) {
				int byDate = rightDate.compareTo(leftDate);
				if (byDate != 0) {
					return byDate;
				}
			}
			String leftName = left.getName();
			String rightName = right.getName();
			if (leftName == null) {
				return rightName == null ? 0 : 1;
			}
			if (rightName == null) {
				return -1;
			}
			return leftName.compareToIgnoreCase(rightName);
		});
    	return descriptors;
    }

    private List<File> getDescriptorRoots() {
    	LinkedHashSet<File> roots = new LinkedHashSet<File>();
    	addDescriptorRoot(roots, Preferences.userNodeForPackage(FileHelper.class).get("lastDirectory", null));
    	addDescriptorRoot(roots, System.getProperty("user.dir"));
    	File userHome = new File(System.getProperty("user.home"));
	for (File root : getHomeProjectDescriptorRoots(userHome)) {
		addDescriptorRoot(roots, root.getAbsolutePath());
	}
    	addDescriptorRoot(roots, new File(userHome, "Documents").getAbsolutePath());
    	addDescriptorRoot(roots, new File(System.getProperty("user.dir"), "samples").getAbsolutePath());
    	return new ArrayList<File>(roots);
    }

	static List<File> getHomeProjectDescriptorRoots(File userHome) {
		List<File> roots = new ArrayList<File>();
		addExistingDescriptorRoot(roots, new File(userHome, "microProject"));
		addExistingDescriptorRoot(roots, new File(userHome, "ProjectLibre"));
		return roots;
	}

	private static void addExistingDescriptorRoot(List<File> roots, File root) {
		if (root.exists() && root.isDirectory()) {
			roots.add(root);
		}
	}

    private void addDescriptorRoot(Collection<File> roots, String path) {
    	if (path == null || path.length() == 0) {
    		return;
    	}
    	File root = new File(path);
    	if (root.exists() && root.isDirectory()) {
    		roots.add(root);
    	}
    }

    private void collectProjectFiles(File root, LinkedHashSet<String> seenPaths, List<ProjectData> descriptors, int depth) {
    	if (root == null || !root.exists()) {
    		return;
    	}
    	if (root.isFile()) {
    		addDescriptor(root, seenPaths, descriptors);
    		return;
    	}
    	if (depth > DESCRIPTOR_SCAN_DEPTH) {
    		return;
    	}
    	File[] children = root.listFiles();
    	if (children == null) {
    		return;
    	}
    	for (File child : children) {
    		if (child.isDirectory()) {
    			collectProjectFiles(child, seenPaths, descriptors, depth + 1);
		} else if (FileHelper.isNativeFile(child.getName())) {
    			addDescriptor(child, seenPaths, descriptors);
    		}
    	}
    }

    private void addDescriptor(File file, LinkedHashSet<String> seenPaths, List<ProjectData> descriptors) {
    	try {
    		String canonicalPath = file.getCanonicalPath();
    		if (!seenPaths.add(canonicalPath)) {
    			return;
    		}
    		ProjectData descriptor = buildDescriptor(file);
    		if (descriptor == null) {
    			return;
    		}
    		rememberDescriptor(descriptor, canonicalPath);
    		descriptors.add(descriptor);
    	} catch (Exception e) {
    		logger.log(Level.WARNING, "Failed to add project descriptor", e);
    	}
    }

    private ProjectData buildDescriptor(File file) throws Exception {
    	ProjectData descriptor = new ProjectData();
    	if (descriptor.getName() == null || descriptor.getName().trim().length() == 0) {
    		String fileName = file.getName();
    		int lastDot = fileName.lastIndexOf('.');
    		descriptor.setName(lastDot <= 0 ? fileName : fileName.substring(0, lastDot));
    	}
    	if (descriptor.getUniqueId() <= 0) {
			descriptor.setUniqueId(localProjectId(file.getCanonicalPath()));
    	}
    	descriptor.setMaster(true);
    	descriptor.setLocal(true);
    	BasicFileAttributes attributes = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
    	if (descriptor.getCreationDate() == null) {
    		descriptor.setCreationDate(new Date(attributes.creationTime().toMillis()));
    	}
    	if (descriptor.getLastModificationDate() == null) {
    		descriptor.setLastModificationDate(new Date(attributes.lastModifiedTime().toMillis()));
    	}
    	descriptor.setLockedById(0L);
    	descriptor.setLockedByName(null);
    	return descriptor;
    }

    private void rememberDescriptor(ProjectData descriptor, String fileName) {
    	synchronized (descriptorFiles) {
    		descriptorFiles.put(Long.valueOf(descriptor.getUniqueId()), fileName);
    	}
    }

    
    
    
    public Job getLoadProjectJob(final LoadOptions opt){
    	String resolvedFileName = opt.getFileName();
    	if (resolvedFileName == null && opt.getId() > 0) {
    		resolvedFileName = getProjectFile(opt.getId());
    	}
    	if (resolvedFileName == null) {
    		Job missingJob = new Job(jobQueue, "loadProject", "Loading...", false);
			missingJob.setQueueAdmissionKey(projectLoadAdmissionKey(null, opt.getId()));
    		missingJob.addRunnable(new JobRunnable("LocalAccess: missingProject", 1.0f) {
    			public Object run() throws Exception {
    				Alert.error(Messages.getString("Error.projectDoesNotExist"));
    				setProgress(1.0f);
    				return null;
    			}
    		});
    		return missingJob;
    	}
    	opt.setFileName(resolvedFileName);
    	if (opt.getImporter() == null) {
			opt.setImporter(resolveLoadImporter(resolvedFileName));
    	}
		final String selectedFile = resolvedFileName;
		final boolean fileBacked = opt.getFileInputStream() == null;
		AtomicReference<OpenProjectFileIdentity> loadedIdentity = new AtomicReference<>();
	    final Job job=new Job(jobQueue,"loadProject","Loading...",true);
		job.setQueueAdmissionKey(projectLoadAdmissionKey(resolvedFileName, opt.getId()));
		setCancelMonitorClosure(job);
		try {
			final SessionImporter importer = IMPORTER_REGISTRY.create(opt.getImporter());
	    	importer.setFileName(opt.getFileName());
	    	importer.setFileInputStream(opt.getFileInputStream());
	    	importer.setResourceMapping(opt.getResourceMapping());
	    	importer.setProjectFactory(ProjectFactory.getInstance());//used?
	    	importer.setJobQueue(jobQueue);

			if (fileBacked) job.addRunnable(new JobRunnable("LocalAccess: verify local read target") {
				@Override
				public Object run() throws IOException {
					OpenProjectFileIdentity actual = OpenProjectFileIdentity.capture(selectedFile);
					OpenProjectFileIdentity requested = opt.getRequestedFileIdentity();
					if (requested != null && !requested.equals(actual))
						throw changedReadTarget();
					loadedIdentity.set(actual);
					if (actual != null)
						importer.setVerifiedFileReadPath(actual.path());
					return null;
				}
			});

	        job.addSwingRunnable(new JobRunnable("LocalAccess: loadProject.begin",1.0f){
	    		public Object run() throws Exception{
	    			ResourcePool resourcePool=null;
					if (MICROSOFT_PROJECT_IMPORTER.equals(opt.getImporter())){
	    				DataFactoryUndoController undoController=new DataFactoryUndoController();
	    				resourcePool = ResourcePoolFactory.getInstance().createResourcePool("",undoController);
	    				resourcePool.setLocal(importer.getResourceMapping()==null);
	    				Project project = Project.createProject(resourcePool,undoController);
	    				
	    				((DefaultNodeModel)project.getTaskOutline()).setDataFactory(project);		
	    				importer.setProject(project);
	    			}
	     			setProgress(1.0f);
	                return null;
	    		}
	        });
	    	job.addJob(importer.getImportFileJob());
	        job.addRunnable(new JobRunnable("LocalAccess: loadProject.end",1.0f){
	    		public Object run() throws Exception{
	    	    	Project project=importer.getProject();
	    	    	if (project == null) {
	    	    		setProgress(1.0f);
	    	    		return null;
	    	    	}
				OpenProjectFileIdentity identity = loadedIdentity.get();
				if (fileBacked && identity != null && !identity.equals(OpenProjectFileIdentity.capture(selectedFile))) {
					// Do not publish a model whose chosen filename changed while it was read.
					// Dispose any extracted embedded MPO projects since no frame will own them.
					IOException changed = changedReadTarget();
					var artifacts = PORT_REGISTRY.artifactLifecycle(opt.getImporter());
					if (artifacts != null) {
						try {
							artifacts.close(project);
						} catch (RuntimeException cleanupFailure) {
							changed.addSuppressed(cleanupFailure);
						}
					}
					throw changed;
				}
				project.setOpenedFileIdentity(opt.shouldBindOpenedFileIdentity() ? identity : null,
					opt.getSelectedSidecarIdentity());
				project.setFileName(opt.getFileName()); //overrides project name
				// The importer keeps the file's embedded project ID.  Local files need
				// their canonical-path ID instead, otherwise two separately opened MPO
				// files replace one another in the shared portfolio and cannot be linked.
				// Open sharers may still name the document by the ID it was saved with.
				project.setSavedUniqueId(project.getUniqueId());
				if (opt.getId() > 0L)
					project.setUniqueId(opt.getId());
				for (Task task : project.getTaskList()) reserveId(task.getUniqueId());
				reserveIds(project.getResourcePool());
					if (MICROSOFT_PROJECT_IMPORTER.equals(opt.getImporter()))
	    				project.getResourcePool().setName(project.getName());
					project.setMaster(true); //local project is always master
					project.setLocal(true);
					// Importers may mark the model dirty while normalizing serialized
					// metadata. Those changes are part of opening the document, not edits
					// made by the user; establish the clean baseline after all load-time
					// identity and locality adjustments are complete.
					project.markSaved();
	     			setProgress(1.0f);
	                return project;
	 			
	    		}
	    	});
		} catch (RuntimeException e) {
			logger.log(Level.WARNING, "Failed to create registered importer: " + opt.getImporter(), e);
			final IllegalStateException importerFailure = new IllegalStateException(
					"Failed to create importer for format: " + opt.getImporter(), e);
			// Keep the returned Job executable and observable.  Returning an empty
			// job made Open Project appear to succeed while silently skipping MPO
			// loading and prevented the caller's normal failure handler from
			// clearing loading state and reporting the problem.
			job.addRunnable(new JobRunnable("LocalAccess: importer initialization failure", 1.0f) {
				public Object run() throws Exception {
					throw importerFailure;
				}
			});
		}
     	return job;
    }

	static String projectLoadAdmissionKey(String fileName, long projectId) {
		if (fileName != null && !fileName.isBlank()) {
			boolean windowsDrivePath = fileName.length() >= 3 && fileName.charAt(1) == ':'
					&& (fileName.charAt(2) == '\\' || fileName.charAt(2) == '/');
			// Normalize lexically only: resolving a canonical/real path can block on
			// network shares when file-open commands are initiated from the EDT.
			String pathIdentity = windowsDrivePath && File.separatorChar != '\\'
					? FilePathUtils.canonicalPath(fileName)
					: Path.of(fileName).toAbsolutePath().normalize().toString();
			boolean windowsPath = File.separatorChar == '\\' || windowsDrivePath;
			if (windowsPath)
				pathIdentity = pathIdentity.toLowerCase(Locale.ROOT);
			return "local-project-load:path:" + pathIdentity;
		}
		return projectId > 0L ? "local-project-load:id:" + projectId : null;
	}

	private static IOException changedReadTarget() {
		return new IOException(Messages.getString("Message.openLocalProjectPathChanged"));
	}

	/** Resolves symlinks and junctions for queue admission; callers run this off the EDT. */
	public static String resolveProjectLoadAdmissionKey(String fileName, long projectId) {
		if (fileName == null || fileName.isBlank())
			return projectId > 0L ? "local-project-load:id:" + projectId : null;
		boolean windowsDrivePath = fileName.length() >= 3 && fileName.charAt(1) == ':'
				&& (fileName.charAt(2) == '\\' || fileName.charAt(2) == '/');
		String pathIdentity;
		if (windowsDrivePath && File.separatorChar != '\\') {
			pathIdentity = FilePathUtils.canonicalPath(fileName);
		} else {
			Path path = Path.of(fileName);
			try {
				pathIdentity = path.toRealPath().toString();
			} catch (java.io.IOException | SecurityException e) {
				pathIdentity = path.toAbsolutePath().normalize().toString();
			}
		}
		return canonicalProjectLoadAdmissionKey(pathIdentity, File.separatorChar == '\\' || windowsDrivePath);
	}

	/** A verified standalone request retains its path identity until the job runs. */
	public static String capturedProjectLoadAdmissionKey(OpenProjectFileIdentity identity) {
		return canonicalProjectLoadAdmissionKey(identity.path().toString(), File.separatorChar == '\\');
	}

	private static String canonicalProjectLoadAdmissionKey(String path, boolean windowsPath) {
		return "local-project-load:path:" + (windowsPath ? path.toLowerCase(Locale.ROOT) : path);
	}

    
    public static SessionImporter getImporter(String name){
		try {
			return IMPORTER_REGISTRY.create(name);
		} catch (IllegalArgumentException e) {
			logger.log(Level.WARNING, "Failed to create registered importer: " + name, e);
			return null;
		}
    }
    
    
	public Job getSaveProjectJob(final List<Project> projs,final SaveOptions opt){
		final String title="Saving";
		final Job job=new Job(jobQueue,"saveProject",title+"...",true);
		// A window teardown that cancels the queue must not drop a save waiting its turn.
		job.setKeptOnQueueCancel(true);
		// The options object is shared by all child jobs below and is updated with
		// the importer selected for the project currently being written.  Keep the
		// caller's requested target separately: otherwise writing the master first
		// makes its file name the implicit target for every linked child.
		final String requestedFileName = opt.getFileName();
		setCancelMonitorClosure(job);
		List<SavePlan> plans = new ArrayList<>();
		int acceptedIndex = 0;
		for (Project project : projs) {
			String fileName=(requestedFileName!=null && acceptedIndex == 0) ? requestedFileName : project.getGuessedFileName();
			if (!opt.isRecoverySnapshot() && FileHelper.isPodFile(fileName)) {
				throw new IllegalArgumentException("POD is import-only for user saves; save as MPO instead");
			}
			if (!opt.isRecoverySnapshot() && !FileHelper.isFileNameAllowed(fileName, true)){
				fileName=SessionFactory.getInstance().getLocalSession().chooseFileName(true,FileHelper.changeFileExtension(fileName, FileHelper.MPO_FILE_TYPE));
				// A target picked here bypassed the pre-save check; another open
				// document's file is refused like a cancelled choice (#2300).
				ProjectFactory admissionFactory = admissionFactory(opt);
				if (admissionFactory.warnIfSaveTargetsAnotherOpenDocument(project, fileName))
					fileName = null;
			}
			// POD remains byte-compatible with the legacy format and therefore
			// intentionally has no CCPM payload. Keep CCPM projects lossless by
			// choosing the open mpo container instead.
			if (FileHelper.isPodFile(fileName) && new CriticalChainService().requiresMpo(project)) {
				fileName = FileHelper.changeFileExtension(fileName, FileHelper.MPO_FILE_TYPE);
			}
			if (fileName==null) continue;
			plans.add(new SavePlan(project, fileName, opt.isSaveAs() && acceptedIndex == 0, acceptedIndex));
			acceptedIndex++;
		}

		if (!opt.isRecoverySnapshot() && !plans.isEmpty()) {
			List<LocalProjectFileAdmission.SaveTarget> targets = plans.stream()
				.map(plan -> new LocalProjectFileAdmission.SaveTarget(plan.project(), plan.fileName())).toList();
			AtomicReference<LocalProjectFileAdmission.WriteLease> writeLease = new AtomicReference<>();
			job.addCompletionRunnable(() -> {
				LocalProjectFileAdmission.WriteLease lease = writeLease.getAndSet(null);
				if (lease != null) lease.close();
			});
			ProjectFactory admissionFactory = admissionFactory(opt);
			job.addRunnable(new JobRunnable("Local: reserve project output paths before writing") {
				@Override public Object run() {
					ProjectFactory.SavePathReservation reservation = admissionFactory.tryReserveSaveTargets(targets);
					if (!reservation.acquired()) {
						admissionFactory.warnSaveTargetAdmissionConflict(reservation);
						getJob().cancel();
						return null;
					}
					writeLease.set(reservation.lease());
					return null;
				}
			});
		}

		if (plans.size() > 1 && plans.stream().anyMatch(plan -> FileHelper.isMpoFile(plan.fileName()))) {
			job.addRunnable(new JobRunnable("Local: preflight linked MPO save candidates") {
				@Override public Object run() throws Exception {
					for (SavePlan plan : plans) {
						if (!FileHelper.isMpoFile(plan.fileName())) continue;
						SessionImporter preflight = getImporter(MPO_PROJECT_IMPORTER);
						preflight.setFileName(plan.fileName());
						preflight.setProject(plan.project());
						preflight.setReplaceDifferentDocument(!opt.isExportOnly() && opt.isSaveAs()
							&& requestedFileName != null && plan.projectIndex() == 0);
						preflight.preflightSaveCandidate();
					}
					return null;
				}
			});
		}

		for (SavePlan plan : plans) {
			final Project project = plan.project();
			final String fileName = plan.fileName();
			final boolean explicitSaveAs = plan.explicitSaveAs();
			
			//claur saving mpp as pod was selecting xml exporter
			if (FileHelper.isPodFile(fileName)){ //$NON-NLS-1$
				opt.setFileName(fileName);
				opt.setImporter(LocalSession.LOCAL_PROJECT_IMPORTER);
			}
			else if (FileHelper.isMpoFile(fileName)) {
				opt.setFileName(fileName);
				opt.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			}
			else{
				opt.setFileName(fileName);
				opt.setImporter(LocalSession.MICROSOFT_PROJECT_IMPORTER);

			}
	        SessionImporter importer=getImporter(opt.getImporter());
			importer.setJobQueue(jobQueue);
			importer.setProjectFactory(ProjectFactory.getInstance());//used?

			
			
			importer.setFileName(fileName);
			importer.setProject(project);
			importer.setReplaceDifferentDocument(!opt.isExportOnly() && opt.isSaveAs() && requestedFileName != null
				&& plan.projectIndex() == 0);
			// Preserve the established contract: callers use this callback to capture
			// view state before getSaveProjectJob returns and before export setup.
			if (opt.getPreSaving() != null) opt.getPreSaving().accept(project);

			var closeWriteCheck = opt.standaloneCloseWriteCheck();
			if (closeWriteCheck != null) {
				job.addRunnable(new JobRunnable("Local: revalidate deferred standalone close consent") {
					@Override public Object run() {
						closeWriteCheck.accept(getJob());
						return null;
					}
				});
			}
			job.addJob(importer.getExportFileJob());
			job.addSwingRunnable(new JobRunnable("Local: saveProject end"){
				public Object run() throws Exception{
					if (opt.isRecoverySnapshot() && project.isContentUncertain()) {
						// The edit failed while the snapshot was on its way: a recovery must not offer it.
						Files.deleteIfExists(Path.of(fileName));
						getJob().cancel();
						return null;
					}
					if (!opt.isRecoverySnapshot() && !opt.isExportOnly()) {
						// An edit made after the export committed stays unsaved.
						boolean nativeSave = FileHelper.isMpoFile(fileName);
						boolean bindsFile = explicitSaveAs || !fileName.equals(project.getFileName());
						boolean saved = importer.confirmSavedState();
						// Resolve the committed destination before the atomic dirty-state acknowledgment.
						// A change made during path I/O must still be seen by that final model check.
						OpenProjectFileIdentity acceptedIdentity = saved && bindsFile
							? OpenProjectFileIdentity.capture(fileName) : null;
						if (saved && nativeSave && bindsFile && acceptedIdentity == null)
							saved = false; // The new native binding cannot safely be acknowledged.
						if (!nativeSave) project.setFileName(fileName);
						if (saved) saved = importer.markSavedAfterConfirmation(project);
						if (!saved && (nativeSave || opt.requiresCurrentRevisionForClose())) {
							project.setDirty(true);
							if (opt.requiresCurrentRevisionForClose()) {
								cancelUnconfirmedClose(getJob());
							} else {
								getJob().cancel();
								if (opt.getUnconfirmedSave() != null) opt.getUnconfirmedSave().accept(project);
								Alert.warn(Messages.getString("Message.saveRevisionNotConfirmed"));
							}
							return null;
						}
						if (nativeSave) project.setFileName(fileName);
						if (saved && bindsFile)
							project.setOpenedFileIdentity(acceptedIdentity);
						if (nativeSave && opt.getConfirmedNativeSave() != null)
							opt.getConfirmedNativeSave().accept(project, importer.getCommittedNativeArchive());
					}
					if (opt.getPostSaving()!=null) opt.getPostSaving().accept(project);
	    	    	return null;
				}
			});

		}
		job.addExceptionRunnable(new JobRunnable("Local: exception"){
			public Object run() throws Exception{
				Exception failure = job.getFailureException();
				logSaveFailure(opt.getFileName(), opt.isRecoverySnapshot(), failure);
				// Recovery snapshots run in the background. Their failure must not
				// interrupt the user with a dialog.
				if (!opt.isRecoverySnapshot()) {
					Alert.error(saveFailureMessage(failure));
				}
				return null;
			}
		});
    	return job;
     }

	private record SavePlan(Project project, String fileName, boolean explicitSaveAs, int projectIndex) { }

	private static ProjectFactory admissionFactory(SaveOptions options) {
		ProjectFactory factory = options.getProjectFileAdmissionFactory();
		return factory == null ? ProjectFactory.getInstance() : factory;
	}

	/** Called on the EDT before any destructive close steps, including in a composite quit job. */
	public static void cancelUnconfirmedClose(Job job) {
		job.cancel();
		Alert.warn(Messages.getString("Message.closeSaveRevisionNotConfirmed"));
	}

	private void logSaveFailure(String fileName, boolean recoverySnapshot, Exception failure) {
		String operation = recoverySnapshot ? "Automatic recovery snapshot save failed" : "Project save failed";
		logJobFailure(operation + "; file=" + fileName, failure);
	}

	static String saveFailureMessage(Exception failure) {
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof SaveFailureFeedback feedback)
				return feedback.userFacingMessage();
		}
		return Messages.getString("Message.saveError");
	}

	private void logJobFailure(String operation, Exception failure) {
		if (failure == null) {
			logger.warning(operation + "; the job did not expose an exception");
		} else {
			logger.log(Level.WARNING, operation, failure);
		}
	}
    
    
    public String chooseFileName(final boolean save,String selectedFileName){
    	return com.microproject.util.UiServices.getFileChooserProvider().chooseFileName(save, selectedFileName, getJobQueue().getComponent());
    }

    /**
     * Registers a local project file so a master can reference it before the
     * child has been opened.  The canonical path is the stable local identity
     * used by the local project descriptor workflow.
     *
     * @return the linked project id, or {@code -1} when the file is unsupported
     *         or unavailable
     */
	public long registerProjectFile(String fileName) {
		if (fileName == null || !FileHelper.isFileNameAllowed(fileName, false))
			return -1L;
		File file = new File(fileName);
		if (!file.isFile())
			return -1L;
		try {
			return registerCanonicalProjectPath(file.getCanonicalPath());
		} catch (Exception e) {
			logger.log(Level.WARNING, "Failed to register local project file " + fileName, e);
			return -1L;
		}
	}

	/** Standalone Open already verified the target; validate the selected format, not the target suffix. */
	public long registerProjectFile(String selectedFileName, OpenProjectFileIdentity identity) {
		if (identity == null)
			return registerProjectFile(selectedFileName);
		if (selectedFileName == null || !FileHelper.isFileNameAllowed(selectedFileName, false))
			return -1L;
		return registerCanonicalProjectPath(identity.path().toString());
	}

	/**
	 * Registers a runtime-only ID for a verified local file whose canonical-path ID is
	 * still carried by a different open document, such as the copy left by Save As.
	 * The occupying document keeps its ID; this open gets the next ID that is neither
	 * in use nor registered for another file. Nothing here is written to the file.
	 */
	public long registerDistinctProjectFile(OpenProjectFileIdentity identity, java.util.function.LongPredicate inUse) {
		if (identity == null || inUse == null)
			return -1L;
		String canonicalPath = identity.path().toString();
		long candidate = localProjectId(canonicalPath);
		synchronized (descriptorFiles) {
			for (int attempt = 0; attempt < 1_000_000; attempt++) {
				candidate = candidate == Long.MAX_VALUE ? 1L : candidate + 1L;
				String registered = descriptorFiles.get(Long.valueOf(candidate));
				if ((registered == null || registered.equals(canonicalPath)) && !inUse.test(candidate)) {
					descriptorFiles.put(Long.valueOf(candidate), canonicalPath);
					return candidate;
				}
			}
		}
		return -1L;
	}

	private long registerCanonicalProjectPath(String canonicalPath) {
		long id = localProjectId(canonicalPath);
		synchronized (descriptorFiles) {
			descriptorFiles.put(Long.valueOf(id), canonicalPath);
		}
		return id;
	}

	private static long localProjectId(String canonicalPath) {
		long id = Math.abs((long) canonicalPath.hashCode());
		return id == 0L ? 1L : id;
	}

    public List<String> chooseFileNames(final boolean save, String selectedFileName) {
		return com.microproject.util.UiServices.getFileChooserProvider().chooseFileNames(save, selectedFileName, getJobQueue().getComponent());
    }
    
	/**
	 * Default importer for a selected local file. Unknown extensions retain the
	 * historical external-reader fallback; explicit importer selections bypass
	 * this resolver. Save/recovery selection has its own separate contract.
	 */
	public static String resolveLoadImporter(String fileName) {
		if (FileHelper.isPodFile(fileName)) return LOCAL_PROJECT_IMPORTER;
		if (FileHelper.isMpoFile(fileName)) return MPO_PROJECT_IMPORTER;
		return MICROSOFT_PROJECT_IMPORTER;
	}

	/** Selects the exporter for an ordinary user save; POD is read-only. */
	public static String resolveUserSaveImporter(String fileName) {
		if (FileHelper.isPodFile(fileName))
			throw new IllegalArgumentException("POD is import-only for user saves; save as MPO instead");
		return FileHelper.isMpoFile(fileName) ? MPO_PROJECT_IMPORTER : MICROSOFT_PROJECT_IMPORTER;
	}

	/** Configures both the writer and whether its output can become the document. */
	public static void configureUserSaveTarget(SaveOptions options, String fileName) {
		String importer = resolveUserSaveImporter(fileName);
		options.setFileName(fileName);
		options.setImporter(importer);
		options.setExportOnly(FileHelper.isExportOnlyFile(fileName));
	}

    public static String getImporter(int fileType){
		return switch (fileType) {
			case FileHelper.POD_FILE_TYPE -> LOCAL_PROJECT_IMPORTER;
			case FileHelper.MPO_FILE_TYPE -> MPO_PROJECT_IMPORTER;
			case FileHelper.MSP_FILE_TYPE -> MICROSOFT_PROJECT_IMPORTER;
			default -> null;
		};
    }
	public boolean projectExists(long id) {
		synchronized (descriptorFiles) {
			return descriptorFiles.containsKey(Long.valueOf(id));
		}
	}

   
}
