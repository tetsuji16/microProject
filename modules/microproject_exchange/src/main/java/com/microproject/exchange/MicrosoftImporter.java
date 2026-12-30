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
package com.microproject.exchange;

import com.microproject.persistence.ResourceMappingForm;
import com.microproject.persistence.FileImporter;
import com.microproject.i18n.Messages;
import com.microproject.port.SaveFailureFeedback;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import com.microproject.session.FileHelper;
import com.microproject.util.SafeFileReplace;
import com.microproject.util.temporary.TemporaryCleanupQueue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.task.Task;
import com.microproject.job.Job;
import com.microproject.job.JobRunnable;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.session.Session;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;
import com.microproject.util.Environment;

import org.mpxj.writer.ProjectWriter;
import com.microproject.exchange.mpp.Mpp14Export;
import com.microproject.exchange.xlsx.MicroProjectXlsxWriter;
import java.util.logging.Logger;
/**
 * This class is based on the project mpxj http://www.tapsterrock.com/mpxj/
 * The enumerated types in the project model currently correspond exactly to the types in mpx, so there is no need to convert them.
 * However, if the project model enumerations change, it will be necessary to map them to mpx types.
 *
 */
public class MicrosoftImporter extends FileImporter {
	private static final Logger logger = Logger.getLogger(MicrosoftImporter.class.getName());
	protected com.microproject.model.task.Project plProject= null;
	protected Map<Object, Object> taskMap = new HashMap<>(); // keeps track of mapping mpx tasks to project model tasks
	private Map<Number, Object> resourceMap = new HashMap<>(); // keeps track of mapping mpx resources to project model resources
	public static boolean ADD_SUMMARY_TASK = false; //Environment.isAddSummaryTask(); // whether to automatically add an extra project summary task or not //claur
	private static final String ABORT = "Job aborted"; //$NON-NLS-1$
	private String errorDescription = null;
	private Exception lastException = null;
	private JobRunnable jobRunnable = null;
	private boolean importTaskWorkSplits = true;
	private boolean embeddedMpoSnapshot;
	private MspImporter embeddedSnapshotImporter;
	private LegacyCcpmAggregatePreview.Snapshot legacyAggregate;
	private java.util.Map<Long, Long> aggregateOriginalIds = java.util.Map.of();

	void setLegacyAggregate(LegacyCcpmAggregatePreview.Snapshot snapshot) {
		legacyAggregate = snapshot;
	}

	void setAggregateSidecar(MpoAggregateAssignments.Data data) {
		if (data != null) { legacyAggregate = data.snapshot(); aggregateOriginalIds = data.originalIds(); }
	}

	public void setImportTaskWorkSplits(boolean importTaskWorkSplits) {
		this.importTaskWorkSplits = importTaskWorkSplits;
	}

	private Long nativeForwardInput;
	void setNativeForwardInput(Long value) { nativeForwardInput = value; }

	private java.util.Map<Long, com.microproject.model.resource.ResourceType.Kind> nativeResourceKinds = java.util.Map.of();
	void setNativeResourceKinds(java.util.Map<Long, com.microproject.model.resource.ResourceType.Kind> kinds) { nativeResourceKinds = kinds; }

	private boolean standaloneMpo;

	void setEmbeddedMpoSnapshot(boolean standaloneMpo) {
		this.standaloneMpo = standaloneMpo;
		embeddedMpoSnapshot = true;
	}

	/** Runs the import steps that depend on the saved task dates. */
	void installNativeTimephasedWork() {
		if (embeddedSnapshotImporter != null) embeddedSnapshotImporter.installNativeTimephasedWork();
	}

	/** Completes native-only hydration after the archive has restored the effective schedules. */
	void restoreNativeAssignmentSchedules(java.util.Set<Long> historicalTaskIds, boolean keepSavedTaskDates) {
		MspImporter importer = embeddedSnapshotImporter;
		embeddedSnapshotImporter = null;
		if (importer != null) {
			importer.restoreNativeImplicitActuals();
			importer.restoreNativeFixedMaterialBounds();
			importer.restoreNativeStandardAssignmentActuals();
			importer.restoreLegacyAggregates();
			if (!historicalTaskIds.isEmpty()) importer.restoreHistoricalFlatRows(historicalTaskIds);
			if (keepSavedTaskDates) importer.restoreSavedTaskDates();
		}
	}

	private MspImporter createMspImporter() {
		MspImporter importer = new MspImporter();
		importer.setImportTaskWorkSplits(importTaskWorkSplits && !MpoFileImporter.PROJECT_ENTRY.equalsIgnoreCase(fileName));
		importer.setImportMspdiUnassignedWork(!embeddedMpoSnapshot);
		importer.setNativeMpoSnapshot(embeddedMpoSnapshot);
		importer.setStandaloneMpo(standaloneMpo);
		importer.setLegacyAggregate(legacyAggregate, aggregateOriginalIds);
		if (embeddedMpoSnapshot) importer.setNativeForwardInput(nativeForwardInput);
		importer.setNativeResourceKinds(nativeResourceKinds);
		return importer;
	}

	protected Context context = new Context();
	public MicrosoftImporter() {
		logger.info("-------MicrosoftImporter ctor");
	}


	@Override
	public void importFile() throws Exception {
		logger.info("BEGIN: MicrosoftImporter.PrepareResources");
		parse();
		logger.info("END: MicrosoftImporter.PrepareResources");
		Environment.setImporting(false);
		logger.info("BEGIN: Finish import");
		adoptImportedProject();
		logger.info("END: Finish import");
	}

	@Override
	public Project loadProject(InputStream in)  throws Exception{
		logger.info("BEGIN: MicrosoftImporter.PrepareResources");
		parse(in, getFileExtension());
		logger.info("END: MicrosoftImporter.PrepareResources");
		Environment.setImporting(false);
		logger.info("BEGIN: Finish import");
		adoptImportedProject();
		logger.info("END: Finish import");
    	return project;
	}
    
	@Override
	public boolean saveProject(Project project,OutputStream out) throws Exception{
		return saveProject(project, out, fileName);
	}

	/** Exception-preserving counterpart used by transactional container formats. */
	public void saveProjectOrThrow(Project project, OutputStream out) throws Exception {
		saveProjectOrThrow(project, out, fileName);
	}

	@Override
	public void exportFile() throws Exception {
		checkXlsxCcpmState(project, fileName);
		File file = new File(fileName).getAbsoluteFile();
		if ("mpp".equalsIgnoreCase(getFileExtension(fileName))) {
			// The MPP writer validates before publishing and never replaces an existing file.
			ProjectWriterFactory.forFile(fileName).write(Mpp14Export.snapshot(project), file);
			return;
		}
		Path parent = file.toPath().getParent();
		if (parent == null) throw new IOException("Cannot determine target directory: " + file);
		// Always stage beside the target in a uniquely-created file.  The old
		// exists/_tmpN loop was racy and could leave partial target files.
		File tmpFile = Files.createTempFile(parent, file.getName() + ".", ".tmp").toFile();
		boolean replaced = false;
		try {
			try (FileOutputStream out = new FileOutputStream(tmpFile)) {
				if (!saveProject(project, out, fileName)) {
					throw new IOException("Failed to save project: " + fileName); //$NON-NLS-1$
				}
			}

			if ("xlsx".equals(getFileExtension(fileName))) {
				try {
					XlsxExportPreflight.validate(tmpFile.toPath());
				} catch (Exception unreadable) {
					throw new XlsxReopenCheckFailure(unreadable);
				}
			}

			project.requireLastGoodFileKept(file);
			if (!SafeFileReplace.replace(tmpFile, file)) {
				throw new IOException("Failed to replace " + file + " with temporary file " + tmpFile);
			}
			replaced = true;
		} finally {
			if (!replaced) {
				TemporaryCleanupQueue.deleteOrEnqueue(tmpFile.toPath());
			}
		}
	}

	private void checkXlsxCcpmState(Project source, String target) throws XlsxCcpmStateFailure {
		if ("xlsx".equals(getFileExtension(target))
				&& new com.microproject.schedule.ccpm.CriticalChainService().hasMpoOnlyState(source)) {
			throw new XlsxCcpmStateFailure();
		}
	}

	private static final class XlsxCcpmStateFailure extends IOException implements SaveFailureFeedback {
		private static final long serialVersionUID = 1L;
		XlsxCcpmStateFailure() { super(Messages.getString("Message.xlsxExportCcpmState")); }
		@Override public String userFacingMessage() { return getMessage(); }
	}

	/** The staged XLSX failed preflight; no replacement has taken place. */
	private static final class XlsxReopenCheckFailure extends IOException implements SaveFailureFeedback {
		private static final long serialVersionUID = 1L;

		XlsxReopenCheckFailure(Throwable cause) {
			super(Messages.getString("Message.xlsxExportReopenCheckFailed"), cause);
		}

		@Override public String userFacingMessage() {
			return getMessage();
		}
	}


	private void setProgress(float p) {
		if (jobRunnable == null)
			logger.info("Progress " + 100 * p + "%");
		else
			jobRunnable.setProgress(p);
	}
	public void importProject(Project p) throws Exception {
		logger.info("MicrosoftImporter.importProject()");

		this.project = p;
		parse();
		adoptImportedProject();
	}
	public void parse(InputStream in, String extension) throws Exception {
		try {
			parseInput(in, extension);
		} finally {
			Environment.setImporting(false);
		}
	}

	private void parseInput(InputStream in, String extension) throws Exception {
		beginParse();
		MspImporter importer = createMspImporter();
		Project parsed = importFromStream(importer, in, extension);
		finishParse(importer, parsed, embeddedMpoSnapshot);
	}

	private void beginParse() {
		logger.info("MicrosoftImporter.parse()");
		Environment.setImporting(true); // will avoid certain popups
		plProject = null;
		embeddedSnapshotImporter = null;
		setProgress(0.1f);
	}

	private Project importFromStream(MspImporter importer, InputStream in, String extension) throws Exception {
		MspImporter.ProgressClosure progress = (value, label) -> setProgress(value * 0.1f);
		return "xlsx".equalsIgnoreCase(extension)
			? importer.importWorkbook(in, progress)
			: importer.importProject(in, extension, progress);
	}

	private void finishParse(MspImporter importer, Project parsed, boolean rememberEmbeddedSnapshot) throws Exception {
		if (importer.hasNativeXlsxProject()) {
			project = parsed;
			setProgress(1f);
			return;
		}
		plProject = parsed;
		requireImportedProject();
		if (rememberEmbeddedSnapshot)
			embeddedSnapshotImporter = importer;
		logger.info(plProject.toString());
		setProgress(0.2f);
		setProgress(1f);
	}

	private void requireImportedProject() throws Exception {
		if (plProject == null) {
			String errorText = (errorDescription == null) ? Messages.getString("Message.ImportError") : errorDescription; //$NON-NLS-1$
			if (jobRunnable != null) {
				jobRunnable.getJob().error(errorText,false);
				jobRunnable.getJob().cancel();
			}

			throw lastException == null ? new Exception("Failed to import file") : lastException; //$NON-NLS-1$
		}
	}
	public void parse() throws Exception {
		try {
			parseFile();
		} finally {
			Environment.setImporting(false);
		}
	}

	private void parseFile() throws Exception {
		beginParse();
		MspImporter importer = createMspImporter();
		String extension = getFileExtension();
		Project parsed;
		if (fileInputStream != null) {
			parsed = importFromStream(importer, fileInputStream, extension);
		} else if ("xlsx".equalsIgnoreCase(extension)) {
			// Open the given path without trimming it. The shared importer owns
			// the supplied stream for the duration of the read.
			parsed = importFromStream(importer, Files.newInputStream(Path.of(fileName)), extension);
		} else {
			parsed = importer.importProject(fileName, (value, label) -> setProgress(value * 0.1f));
		}
		finishParse(importer, parsed, false);
	}

	/**
	 * This method imports an entire mpx, mpp or xml file
	 *
	 * @param filename
	 *            name of the inputfile
	 * @throws Exception
	 *             on file read error
	 */
    public Job getImportFileJob(){
		logger.info("MicrosoftImporter.getImportFileJob()");

		errorDescription = null;
    	lastException = null;
		Session session=SessionFactory.getInstance().getLocalSession();
		Job job=new Job(session.getJobQueue(),"importFile",Messages.getString("MicrosoftImporter.Importing"),true); //$NON-NLS-1$ //$NON-NLS-2$

		
    	job.addRunnable(new JobRunnable(Messages.getString("MicrosoftImporter.PrepareResources"),1.0f){ //$NON-NLS-1$

			public Object run() throws Exception{
				logger.info("BEGIN: MicrosoftImporter.PrepareResources");
				MicrosoftImporter.this.jobRunnable = this;
				parse();
				logger.info("END: MicrosoftImporter.PrepareResources");
				return null;
			}
    	});
    	
    	job.addSwingRunnable(new JobRunnable("Import resources",1.0f){ //$NON-NLS-1$
			public Object run() throws Exception{
				logger.info("BEGIN: Import resources");
				ResourceMappingForm form=getResourceMapping();
				if (form!=null&&form.isLocal()) //if form==null we are in a case were have no server access. popup not needed
					if (!job.okCancel(Messages.getString("Message.OpenImportedProjectReadOnlyWithoutMerging"),true)){ //$NON-NLS-1$
						setProgress(1.0f);
						errorDescription = ABORT;
						Environment.setImporting(false); // will avoid certain popups
						throw new Exception(ABORT);
					}

// claur - Moved to adoptImportedProject after import Calendar because base calendar must be imported before resources

				setProgress(1f);
				logger.info("END: Import resources");
				return null;
	    	}
    	});
    	job.addRunnable(new JobRunnable("Finish import",1.0f){ //$NON-NLS-1$
			public Object run() throws Exception{
				logger.info("BEGIN: Finish import");
				Object r=adoptImportedProject();
				logger.info("END: Finish import");
				return r;
    		}
    	});
    	return job;
    }

    private Project adoptImportedProject() throws Exception {
		if (plProject == null && project != null) {
			Environment.setImporting(false);
			return project;
		}
		// The microproject model is now the single source of truth: MspImporter
		// already produces a complete microproject Project, so the legacy
		// two-model conversion pipeline is obsolete. Just adopt the imported
		// project directly (see issue #154).
		this.project = plProject;
		Environment.setImporting(false);
		setProgress(1.0f);
		return this.project;
    }

	private boolean saveProject(Project project, OutputStream out, String targetFileName) throws Exception {
		saveProjectOrThrow(project, out, targetFileName);
		return true;
	}

	private void saveProjectOrThrow(Project project, OutputStream out, String targetFileName) throws Exception {
		checkXlsxCcpmState(project, targetFileName);
		String extension = getFileExtension(targetFileName);
		if (project.hasManualActualCostModeInTaskOwnership() && !extension.isEmpty() && !"xml".equals(extension))
			throw new IOException("Manual actual costs cannot be kept in this external format; save as MPO or XML.");
		if ("xlsx".equals(extension)) {
			new MicroProjectXlsxWriter().writeMicroProjectProject(project, out);
			return;
		}
		MSPDISerializer serializer = new MSPDISerializer();
		if ("xml".equals(extension) || extension.length() == 0) {
			serializer.saveProjectOrThrow(project, out);
			return;
		}

		ProjectWriter writer = ProjectWriterFactory.forFile(targetFileName);
		writer.write("mpp".equals(extension) ? Mpp14Export.snapshot(project) : serializer.serializeProject(project), out);
	}

	private String getFileExtension() {
		return getFileExtension(fileName);
	}

	private String getFileExtension(String name) {
		return FileHelper.getFileExtension(name, "xml"); //$NON-NLS-1$
	}


	protected void importCalendars() throws Exception{
		// microproject Project directly (see issue #154).
	}


	/**
	 * This method imports all resources defined in the file into the project model
	 *
	 * @param file
	 *            MPX file
	 */
	protected void importLocalResources(){
		// microproject Project directly (see issue #154).
	}


	protected boolean importResources() throws Exception{
		return true;
	}

	@SuppressWarnings("unchecked")
	protected boolean importResources(Map<Number, Object> resourceMap,Consumer<Object> importLocalResources) throws Exception{
		return true;
	}

	protected void retrieveResourcesForMerge(List<?> existingResources) throws Exception{

	}




	protected void importOptions() throws Exception{
	}

	private void importProjectFields() {
	}

	/**
	 * This method imports all tasks defined in the file into the project model
	 *
	 */
	private void importTasks() {
	}
	


	/**
	 * Import dependencies. Must be done after importing tasks
	 *
	 * @throws Exception
	 */
	public void importDependencies() throws Exception {
	}


	/**
	 * Import mpx assignments into the project model
	 *
	 */
	protected void importAssignments() {
	}

	private void applyImportedTrackingFields() {
	}

	void applyImportedTrackingFields(Task task, NormalTask opTask) {
	}


	protected double assignmentPercentFactor() {
		return 100.0;
	}




	/** Creates the standard queued export job for the active importer. */
	public Job getExportFileJob(){
	Session session=SessionFactory.getInstance().getLocalSession();
		Job job=new Job(session.getJobQueue(),"exportFile","Exporting...",true); //$NON-NLS-1$ //$NON-NLS-2$
    	job.addRunnable(new JobRunnable("Local: export",1.0f){ //$NON-NLS-1$
    		public Object run() throws Exception{
				exportFile();
				setProgress(1.0f);
    			return null;
    		}
    	});
    	return job;

	}
	protected void makeValidResourceId(Resource res) {

	}
	protected void mapResource(Number id, Object value) {
		resourceMap.put(id, value);
	}
	public Map<Number, Object> getResourceMap() {
		return resourceMap;
	}
}
