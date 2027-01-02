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
package com.microproject.exchange.serialize;

import com.microproject.persistence.data.CommonDataObject;
import com.microproject.persistence.data.DataObject;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import com.microproject.exchange.MspdiProjectBoundary;
import com.microproject.util.SafeFileReplace;

import com.microproject.association.Association;
import com.microproject.association.AssociationList;
import com.microproject.exchange.mpx.converter.MpxImportState;
import com.microproject.exchange.serialize.linker.Linker;
import com.microproject.exchange.serialize.linker.ResourceLinker;
import com.microproject.exchange.serialize.linker.TaskLinker;
import org.mpxj.mspdi.MSPDIWriter;
import com.microproject.configuration.Settings;
import com.microproject.node.Node;
import com.microproject.node.VoidNodeImpl;
import com.microproject.node.model.NodeModelUtil;
import com.microproject.job.JobRunnable;
import com.microproject.datatype.DurationDefaults;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.key.uniqueid.UniqueIdException;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.ImportedBaselinePeriod;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.util.temporary.TemporaryCleanupQueue;

import org.mpxj.CostRateTable;
import org.mpxj.CostRateTableEntry;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectFile;
import org.mpxj.ProjectProperties;
import org.mpxj.Relation;
import org.mpxj.RelationType;
import org.mpxj.ResourceAssignment;
import org.mpxj.common.LocalDateTimeHelper;
import static com.microproject.exchange.MspdiProjectBoundary.isNamedElement;

/**
 * Writes a project as an MSPDI (Microsoft Project XML) document.
 *
 * <p>This is the only project serializer in the exchange module, so it carries the
 * {@code saveProject(Project, String)} entry point that callers used to reach through the
 * removed {@code ProjectSerializer} interface. The method keeps the same signature and the
 * same return contract: {@code true} when the document was written, {@code false} when the
 * save was rejected.</p>
 */
public class MSPDISerializer {
	private static final java.math.RoundingMode MSPDI_HUNDREDTH_ROUNDING = java.math.RoundingMode.HALF_UP;

    private static final Logger logger = Logger.getLogger(MSPDISerializer.class.getName());
    protected JobRunnable job=null;
    private final Map<ResourceAssignment, Assignment> exportedAssignments = new IdentityHashMap<>();
	// A native link-only projection has no local Task XML row to normalize.
	private final Set<Task> exportedLinkOnlyTasks = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private record ExactWorkRow(long start, long finish, long work) { }
    private record ExactCostRow(long start, long finish, BigDecimal cost) { }
    
    
    
	private boolean mppExport;
	/** Whether an XML file of its own is written, which says a material's type as an MPP does (#3382). */
	private boolean standaloneXml;

	public static MSPDISerializer forMppExport() {
		var serializer = new MSPDISerializer();
		serializer.mppExport = true;
		return serializer;
	}

	/** Source identities, published only after the current project conversion succeeds. */
	private Map<ResourceImpl, org.mpxj.Resource> exportedResources = Map.of();

    protected Linker taskLinker=new TaskLinker(){
    	public Object addTransformedObjects(Object child) throws Exception{
    		Project project=(Project)parent;
    		ProjectFile projectFile=(ProjectFile)transformedParent;
    		NormalTask task=(NormalTask)child;
			// A linked child project owns these tasks, but the master MPO stores
			// only its SubProject placeholder and reloads the child from its file.
			if (task.isInSubproject() && !project.isOpenedAsSubproject())
				return null;
    		
    		org.mpxj.Task taskData=projectFile.addTask();
    		MPXConverter.toMPXTask(task,taskData);
			if (mppExport || standaloneXml) MPXConverter.toMPXManualScheduleText(task, taskData);
			if (args.length > 2 && args[2] instanceof com.microproject.exchange.MpoExternalPredecessors external
					&& external.projectReference(task, taskData)) {
				exportedLinkOnlyTasks.add(task);
				transformationMap.put(task, taskData);
				return taskData;
			}

    		@SuppressWarnings("unchecked")
			Map<ResourceImpl, org.mpxj.Resource> resourceMap=(Map<ResourceImpl, org.mpxj.Resource>)args[0];
            for (int s=0;s<Settings.numBaselines();s++){
                TaskSnapshot snapshot=(TaskSnapshot)task.getSnapshot(Integer.valueOf(s));
                if (snapshot==null) continue;
                AssociationList snapshotAssignments=snapshot.getHasAssignments().getAssignments();
                if (snapshotAssignments.size()>0){
                    for (Association snapshotAssignment : snapshotAssignments) {
                        Assignment assignment = (Assignment) snapshotAssignment;
                        ResourceImpl r=(ResourceImpl)assignment.getResource();
                        if (s!=Snapshottable.CURRENT.intValue()) continue;
                        org.mpxj.Resource resourceData=resourceMap.get(r);
                        
                        ResourceAssignment assignmentData=taskData.addResourceAssignment(resourceData);
                        if (s==Snapshottable.CURRENT.intValue()){
							boolean material = (mppExport || standaloneXml) && r.getResourceTypeKind()
								== com.microproject.model.resource.ResourceType.Kind.MATERIAL;
							MPXConverter.toMPXAssignment(assignment, assignmentData, (Boolean) args[1] || material);
							exportedAssignments.put(assignmentData, assignment);
                        }
                        
                    }
                }
			}
			MPXConverter.toMPXTaskTracking(task, taskData);
			transformationMap.put(task,taskData);
            return taskData;
    	}
    	public boolean addOutlineElement(Object outlineChild,Object outlineParent,long position){
    		if (outlineChild instanceof VoidNodeImpl) // skip void nodes
    			return false;
			Project project = (Project) parent;
			if (project.isOpenedAsSubproject() && project.getTaskOutlineRoot() != null
					&& outlineChild == project.getTaskOutlineRoot().getImpl())
				return false;
			if (outlineChild instanceof Task && ((Task) outlineChild).isInSubproject()
					&& !project.isOpenedAsSubproject())
				return false;
    		org.mpxj.Task taskData=(org.mpxj.Task)getTransformationMap().get(outlineChild);
    		org.mpxj.Task parentData=(outlineParent==null)?null:((org.mpxj.Task)getTransformationMap().get(outlineParent));
			if (taskData == null || (outlineParent != null && parentData == null))
				return false;
   			taskData.setOutlineLevel(Integer.valueOf(((parentData==null)?1:(parentData.getOutlineLevel().intValue()+1)))); // outline levels start at 1
   			//fix from vitaliff
   			//setSummary is normally done in mpxj post processing
   			if (parentData != null) 
   				parentData.setSummary(true);
			taskData.setOutlineNumber(((parentData==null)?"":(parentData.getOutlineNumber()+"."))+(position+1));
			return true;
    	}
        
        
    };
    
    protected Map<ResourceImpl, org.mpxj.Resource> saveResources(Project project, ProjectFile projectFile) throws Exception {
		return saveResources(project, projectFile, false);
	}

	private Map<ResourceImpl, org.mpxj.Resource> saveResources(Project project, ProjectFile projectFile,
			boolean nativeMpoSnapshot) throws Exception {
		NodeModelUtil.enumerateNonAssignments(project.getResourcePool().getResourceOutline());
		Map<ResourceImpl, org.mpxj.Resource> resources = new IdentityHashMap<>();
		ProjectFile fieldTarget = nativeMpoSnapshot || mppExport || standaloneXml ? projectFile : null;
		ResourceImpl unassigned = (ResourceImpl) ResourceImpl.getUnassignedInstance();
		exportResource(project, projectFile, fieldTarget, unassigned, resources);
		// The canonical traversal includes outline rows first, then detached pool members.
		for (ResourceImpl resource : ResourceLinker.resourcesInExportOrder(project)) {
			exportResource(project, projectFile, fieldTarget, resource, resources);
		}
		return resources;
	}

	private static void exportResource(Project project, ProjectFile projectFile, ProjectFile fieldTarget,
			ResourceImpl source, Map<ResourceImpl, org.mpxj.Resource> resources) {
		org.mpxj.Resource target = projectFile.addResource();
		MPXConverter.toMPXResource(project, source, target, fieldTarget);
		resources.put(source, target);
	}

    protected Map<org.mpxj.Task, Task> saveTasks(Project project, ProjectFile projectFile,
			Map<ResourceImpl, org.mpxj.Resource> resourceMap) throws Exception {
		return saveTasks(project, projectFile, resourceMap, false);
	}

    @SuppressWarnings("unchecked")
    private Map<org.mpxj.Task, Task> saveTasks(Project project,ProjectFile projectFile,
			Map<ResourceImpl, org.mpxj.Resource> resourceMap, boolean nativeMpoSnapshot) throws Exception{
		NodeModelUtil.enumerateNonAssignments(project.getTaskOutline()); // to fix bug, I moved this before tasks are saved. 16.2.06 hk
    	taskLinker.setParent(project);
    	taskLinker.setTransformedParent(projectFile);
		taskLinker.setArgs(new Object[] {resourceMap, nativeMpoSnapshot,
			nativeMpoSnapshot ? com.microproject.exchange.MpoExternalPredecessors.forSave(project) : null});
    	taskLinker.init();
    	taskLinker.addTransformedObjects();
		taskLinker.addOutline(project.getTaskOutlineRoot());

    	//dependencies
		// Preserve the active document's options throughout dependency export.
		return exportDependencies(project, defaults -> {

		int taskCount = 0;
		Map<Task, org.mpxj.Task> externalTasks=new HashMap<Task, org.mpxj.Task>();
		LinkedList<Object> voidTasksQueue=new LinkedList<>(); // we do not want to export nulls lines at end, so once all tasks done, stop
		// An opened subproject shares the master's outline so it can appear in the
		// consolidated Gantt.  Exporting the whole outline loses its own tasks
		// (they are marked inSubproject) and can accidentally serialize siblings.
		// Start at this project's enclosing SubProj node instead; omit that
		// structural reference itself and retain its concrete child tasks.
		Node exportRoot = project.getTaskOutlineRoot();
		boolean savingOpenedSubproject = exportRoot != null;
		for (Iterator<?> i=project.getTaskOutline().iterator(exportRoot);i.hasNext();){
			Object obj = ((Node)i.next()).getImpl();
    		if (voidTasksQueue.size()>0 && !(obj instanceof VoidNodeImpl)){
    			//insert voids
    			for (Object voidTask:voidTasksQueue){
            		org.mpxj.Task taskData=projectFile.addTask();
            		MPXConverter.toMPXVoid((VoidNodeImpl)voidTask,taskData);
    			}
    			voidTasksQueue.clear();
    		}
    		if (obj instanceof Assignment)
    			continue;
    		if (obj instanceof VoidNodeImpl) {
    			if (taskCount == 0)
    				continue;
    			voidTasksQueue.add(obj);
		} else {
	            Task task=(Task)obj; //ResourceImpl to have the EnterpriseResource link
			if (savingOpenedSubproject && task == exportRoot.getImpl())
				continue;
			if (task.isInSubproject() && !savingOpenedSubproject)
				continue;
	            org.mpxj.Task taskData=(org.mpxj.Task)taskLinker.getTransformationMap().get(task);
		        
	            for (Association predecessorAssociation : task.getPredecessorList()) {
	                Dependency dependency = (Dependency) predecessorAssociation;
	            	Task pred=(Task)dependency.getPredecessor();
	            	org.mpxj.Task predData=(org.mpxj.Task)taskLinker.getTransformationMap().get(pred);
				if (predData==null)
					predData=externalTask(projectFile,externalTasks,pred);
				Relation rel=taskData.addPredecessor(new Relation.Builder().predecessorTask(predData).type(RelationType.getInstance(dependency.getDependencyType())).lag(MPXConverter.toMPXDependencyLag(dependency.getLag(), defaults))); //claur
	            }
	            taskCount++;
    		}
        }
    	
			return (Map<org.mpxj.Task, Task>) taskLinker.getTransformationMap();
		});
    }

	@FunctionalInterface
	interface DependencyExport<T> {
		T write(DurationDefaults defaults) throws Exception;
	}

	static <T> T exportDependencies(Project project, DependencyExport<T> operation) throws Exception {
		return operation.write(project.getDurationDefaults());
	}

	private org.mpxj.Task externalTask(ProjectFile projectFile,Map<Task, org.mpxj.Task> externalTasks,Task task) {
		org.mpxj.Task taskData=externalTasks.get(task);
		if (taskData!=null)
			return taskData;
		int freeId=nextMpxTaskIdentifier(projectFile,false), freeUniqueId=nextMpxTaskIdentifier(projectFile,true);
		// Follow the UID in the other project if it is higher, so that a new task here seldom moves this one.
		long ownUniqueId=task.getUniqueId();
		if (freeUniqueId>0 && ownUniqueId>=freeUniqueId && ownUniqueId<Integer.MAX_VALUE) freeUniqueId=(int)ownUniqueId+1;
		taskData=projectFile.addTask();
		MPXConverter.toMPXExternalTask((NormalTask)task,taskData,freeId,freeUniqueId);
		taskData.setOutlineLevel(Integer.valueOf(1));
		taskData.setExternalTask(true);
		String externalProjectReference = task.getExternalProjectFile();
		taskData.setProject(Long.toString(task.getProjectId()));
		taskData.setSubprojectFile(externalProjectReference == null || externalProjectReference.isBlank()
			? Long.toString(task.getProjectId()) : externalProjectReference);
		taskData.setSubprojectTaskID(Integer.valueOf((int)task.getId()));
		externalTasks.put(task,taskData);
		return taskData;
	}

	private Integer nextMpxTaskIdentifier(ProjectFile projectFile,boolean unique) {
		int max=0;
		for (org.mpxj.Task task : projectFile.getTasks()) {
			Integer value=unique ? task.getUniqueID() : task.getID();
			if (value!=null)
				max=Math.max(max,value.intValue());
		}
		return Integer.valueOf(max+1);
	}

    public ProjectFile serializeProject(Project project) throws Exception{
    	return serializeProject(project,false);
    }
	public ProjectFile serializeProject(Project project,boolean globalIdsOnly) throws Exception{
		return serializeProject(project, globalIdsOnly, false);
	}
	private ProjectFile serializeProject(Project project, boolean globalIdsOnly, boolean nativeMpoSnapshot) throws Exception {
		exportedResources = Map.of();
		exportedAssignments.clear();
		exportedLinkOnlyTasks.clear();
        if (globalIdsOnly) 
        	makeGLobal(project);
        MPXConverter.beginExport(project);
        try {
	        ProjectFile projectFile = new ProjectFile();
	        projectFile.getProjectConfig().setAutoTaskUniqueID(true);
	        projectFile.getProjectConfig().setAutoResourceUniqueID(true);
	        //project
	        ProjectProperties projectHeader=projectFile.getProjectProperties();
	        
			MPXConverter.toMPXOptions(project, projectHeader);

			MPXConverter.toMPXProject(project, projectHeader, nativeMpoSnapshot);
			if (!mppExport && !project.isForward() && project.getFinishDate() != 0L) MPXConverter.writeEnteredFinish(project, projectHeader);
	        if (job!=null) job.setProgress(0.2f);
	        
			projectFile.getProjectConfig().setAutoCalendarUniqueID(true);
			LinkedHashSet<WorkingCalendar> calendars = collectProjectCalendars(project);
			java.util.Map<Long, ProjectCalendar> aggregateCalendarIds = new java.util.HashMap<>();
			java.util.Map<Long, WorkingCalendar> aggregateCalendarSources = new java.util.HashMap<>();
			boolean aggregateProject = project.findTransientDocumentState(com.microproject.exchange.LegacyAggregateCalendars.class) != null;
			for (WorkingCalendar workCalendar : calendars) {
				// MPO can recreate several objects for the same MPP calendar UID.
				long calendarKey = aggregateProject ? workCalendar.getId() : mppExport ? workCalendar.getUniqueId() : 0L;
				boolean reuse = aggregateProject ? calendarKey > 0L : mppExport;
				ProjectCalendar cal = reuse
					? aggregateCalendarIds.get(calendarKey) : null;
				if (cal == null) {
					cal = projectFile.addCalendar();
					MPXConverter.toMpxCalendar(workCalendar, cal);
					if (reuse) {
						aggregateCalendarIds.put(calendarKey, cal);
						aggregateCalendarSources.put(calendarKey, workCalendar);
					}
				} else if (!aggregateCalendarSources.get(calendarKey).hasSameDefinition(workCalendar)) {
					throw new IllegalStateException("Conflicting aggregate calendar identities");
				}
				MPXConverter.registerExportedCalendar(cal, workCalendar);
			}
			setDefaultCalendar(project, projectHeader);
	        if (job!=null) job.setProgress(0.3f);
	        
	        //resources
        Map<ResourceImpl, org.mpxj.Resource> resourceMap = nativeMpoSnapshot
			? saveResources(project, projectFile, true) : saveResources(project, projectFile);
	        if (job!=null) job.setProgress(0.5f);
	        
	        //tasks
	        if (nativeMpoSnapshot) saveTasks(project, projectFile, resourceMap, true);
			else saveTasks(project, projectFile, resourceMap);
	        if (job!=null) job.setProgress(0.7f);

			for (Assignment source : exportedAssignments.values()) {
				if (source.usesManualActualCost() != project.isManualActualCostMode())
					throw new IOException("Mixed manual and automatic actual costs cannot be represented in one project XML.");
			}
			if (project.isManualActualCostMode()) {
				for (var row : exportedAssignments.entrySet()) {
					Assignment source = row.getValue();
					ResourceAssignment target = row.getKey();
					target.setActualCost(source.getManualActualCost());
					target.setRemainingCost(source.getRemainingCost(null));
					target.setCost(source.getCost(null));
				}
			}
			exportedResources = resourceMap;
			return projectFile;
        } finally {
        	MPXConverter.endExport();
        }
        
    }

	private void setDefaultCalendar(Project project, ProjectProperties projectHeader) {
		WorkCalendar baseCalendar = project.getBaseCalendar();
		if (baseCalendar == null) {
			return;
		}
		ProjectCalendar exportedCalendar = MPXConverter.findExportedCalendar(baseCalendar);
		if (exportedCalendar != null) {
			projectHeader.setDefaultCalendar(exportedCalendar);
		}
	}

	private LinkedHashSet<WorkingCalendar> collectProjectCalendars(Project project) {
		LinkedHashSet<WorkingCalendar> calendars = new LinkedHashSet<>();
		Set<WorkCalendar> visited = new HashSet<>();
		if (project == null) {
			return calendars;
		}
		collectCalendar(project.getWorkCalendar(), calendars, visited);
		var aggregateCalendars = project.findTransientDocumentState(com.microproject.exchange.LegacyAggregateCalendars.class);
		if (aggregateCalendars != null) for (WorkingCalendar calendar : aggregateCalendars.calendars())
			collectCalendar(calendar, calendars, visited);
		if (project.getResourcePool() != null) {
			for (com.microproject.model.resource.Resource resource : project.getResourcePool().getResourceList()) {
				collectCalendar(resource.getWorkCalendar(), calendars, visited);
			}
		}
		for (com.microproject.model.task.Task task : project.getTaskList()) {
			collectCalendar(task.getWorkCalendar(), calendars, visited);
		}
		return calendars;
	}

	private void collectCalendar(WorkCalendar calendar, LinkedHashSet<WorkingCalendar> calendars, Set<WorkCalendar> visited) {
		if (!(calendar instanceof WorkingCalendar)) {
			return;
		}
		if (!visited.add(calendar)) {
			return;
		}
		WorkingCalendar workingCalendar = (WorkingCalendar) calendar;
		WorkCalendar baseCalendar = workingCalendar.getBaseCalendar();
		if (baseCalendar != null) {
			collectCalendar(baseCalendar, calendars, visited);
		}
		calendars.add(workingCalendar);
	}
    

    
    
    
    public void makeGLobal(DataObject data) throws UniqueIdException{
    	CommonDataObject.makeGlobal(data);
     }
    
	public boolean saveProject(Project project,String fileName) {
		if (project == null || fileName == null || fileName.isBlank()) {
			logger.warning("Failed to save MSPDI file: project and file name are required");
			return false;
		}
		File file = new File(fileName).getAbsoluteFile();
		try {
			validateMspdiDependencyLags(project);
		} catch (IOException unsupported) {
			logger.log(Level.WARNING, "MSPDI export cannot preserve a dependency lag", unsupported);
			Alert.error(Messages.getString("Message.unsupportedFractionalDependencyLag"));
			return false;
		}
		Path target = file.toPath();
		Path parent = target.getParent();
		if (parent == null) {
			logger.warning("Failed to save MSPDI file: target has no parent directory " + file);
			return false;
		}

		Path temporaryPath;
		try {
			// Keep the temporary file beside the target so replacement remains a
			// same-volume move and never falls back to the old racy _tmpN probing.
			temporaryPath = Files.createTempFile(parent, target.getFileName().toString() + ".tmp-", ".tmp");
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed to create temporary MSPDI file beside " + file, e);
			Alert.error(Messages.getString("Message.saveError"));
			return false;
		}
		File temporaryFile = temporaryPath.toFile();
		boolean replaced = false;
		try {
			boolean saved;
			try (OutputStream output = Files.newOutputStream(temporaryPath)) {
				saved = saveProject(project, output);
			}
			if (!saved || Files.size(temporaryPath) == 0L) {
				Alert.error(Messages.getString("Message.saveError"));
				return false;
			}
			if (!SafeFileReplace.replace(temporaryFile, file)) {
				Alert.error(Messages.format("Format.join", Messages.getString("Message.saveErrorTmpFile"), temporaryFile));
				return false;
			}
			replaced = true;
			return true;
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed to save MSPDI file " + fileName, e);
			Alert.error(Messages.getString("Message.saveError"));
			return false;
		} finally {
			if (!replaced) {
				TemporaryCleanupQueue.deleteOrEnqueue(temporaryPath);
			}
		}
	}

	public boolean saveProject(Project project,OutputStream out) {
		try {
			saveProjectOrThrow(project, out);
		} catch (Exception e) {
			logger.log(Level.WARNING, "Failed to save project as MSPDI", e);
			return false;
		}
		return true;
	}

	/**
	 * Writes MSPDI while preserving the serializer's failure cause for callers
	 * that need transactional error reporting.  The legacy boolean method above
	 * intentionally keeps its historical failure contract.
	 */
	public void saveProjectOrThrow(Project project, OutputStream out) throws Exception {
		saveProjectOrThrow(project, out, true);
	}

	/** Writes the legacy embedded XML. The native task extension stores unassigned Work. */
	public void saveEmbeddedMpoProjectOrThrow(Project project, OutputStream out) throws Exception {
		saveProjectOrThrow(project, out, false);
	}

	private void saveProjectOrThrow(Project project, OutputStream out, boolean standaloneMspdi) throws Exception {
		if (standaloneMspdi) validateMspdiDependencyLags(project);
		standaloneXml = standaloneMspdi;
		ProjectFile data;
		try {
			data = serializeProject(project, false, !standaloneMspdi);
		} finally {
			standaloneXml = false;
		}
		if (standaloneMspdi) writeConsumedMaterial();
		Set<ResourceAssignment> splitWork = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		if (standaloneMspdi)
			MspdiSplitWorkProjection.applyAll(exportedAssignments, splitWork);
		if (job != null) job.setProgress(0.9f);
		ByteArrayOutputStream serialized = new ByteArrayOutputStream();
		MSPDIWriter writer = new MSPDIWriter();
		writer.setWriteTimephasedData(true);
		// People may read a standalone XML file; the snapshot inside an MPO has a size limit, so it is not indented.
		try (OutputStream target = standaloneMspdi ? serialized : new XmlIndentationFilter(serialized)) {
			writer.write(data, target);
		}
		byte[] xml = normalizeMspdiData(serialized.toByteArray(),
			zeroUnassignedTaskWorkIds(standaloneMspdi), splitWork, standaloneMspdi ? null : data,
			exactCurrentWork(!standaloneMspdi), standaloneMspdi ? Map.of() : nativeStartedAssignmentsWithStop(), data);
		out.write(xml);
		if (job != null) job.setProgress(1.0f);
	}

	/** A native file keeps material progress in its dates alone; other programs read the consumed quantity. */
	private void writeConsumedMaterial() {
		for (Map.Entry<ResourceAssignment, Assignment> exported : exportedAssignments.entrySet()) {
			if (!exported.getValue().getResource().isMaterial()) continue;
			ResourceAssignment target = exported.getKey();
			double total = target.getWork().getDuration();
			double actual = total * exported.getValue().getPercentComplete();
			target.setActualWork(org.mpxj.Duration.getInstance(actual, org.mpxj.TimeUnit.HOURS));
			target.setRemainingWork(org.mpxj.Duration.getInstance(total - actual, org.mpxj.TimeUnit.HOURS));
		}
	}

	static void validateMspdiDependencyLags(Project project) throws IOException {
		for (Task task : project.getTaskList()) {
			if (!(task instanceof NormalTask)) continue;
			for (Object value : task.getPredecessorList()) {
				if (!(value instanceof Dependency dependency)) continue;
				long lag = dependency.getLag();
				if (!com.microproject.datatype.Duration.isPercent(lag)) continue;
				org.mpxj.Duration projected = MPXConverter.toMPXDependencyLag(lag, project.getDurationDefaults());
				if (projected.getUnits() == org.mpxj.TimeUnit.PERCENT
						|| projected.getUnits() == org.mpxj.TimeUnit.ELAPSED_PERCENT) {
					double percent = projected.getDuration();
					if (percent != Math.rint(percent))
						throw new IOException("MS Project XML cannot preserve fractional percentage dependency lag: " + percent);
				}
			}
		}
	}

	/**
	 * Returns the exact native MSPDI assignment UID mapping created by this export.
	 * MPO sidecars use these IDs so their identities follow the canonical writer,
	 * including any UID normalization performed during serialization.
	 */
	public Map<Assignment, Integer> exportedAssignmentUniqueIds() throws IOException {
		Map<Assignment, Integer> result = new IdentityHashMap<>();
		Set<Integer> seen = new HashSet<>();
		for (Map.Entry<ResourceAssignment, Assignment> entry : exportedAssignments.entrySet()) {
			Integer uid = entry.getKey().getUniqueID();
			if (uid == null || uid.intValue() <= 0 || !seen.add(uid))
				throw new IOException("MSPDI export did not produce unique positive assignment UIDs");
			result.put(entry.getValue(), uid);
		}
		return java.util.Collections.unmodifiableMap(result);
	}

	public org.mpxj.Task exportedTask(com.microproject.model.task.Task task) {
		return (org.mpxj.Task) taskLinker.getTransformationMap().get(task);
	}

	/** Resource created for this exact model object in the most recent export. */
	public org.mpxj.Resource exportedResource(com.microproject.model.resource.Resource resource) {
		return resource == null ? null : exportedResources.get(resource);
	}

	private byte[] normalizeMspdiData(byte[] xml, Set<String> zeroUnassignedTaskWork,
		Set<ResourceAssignment> splitWork, ProjectFile nativeMpo, ExactWorkProjection exactWork,
		Map<String, NativeStartedAssignment> nativeStartedAssignments, ProjectFile data) throws Exception {
		Map<String, org.mpxj.Resource> materialResources = new HashMap<>();
		if (nativeMpo != null) {
			for (org.mpxj.Resource resource : nativeMpo.getResources()) {
				if (resource.getType() != org.mpxj.ResourceType.MATERIAL) continue;
				Integer uid = resource.getUniqueID();
				if (uid == null || materialResources.put(uid.toString(), resource) != null)
					throw new IOException("MSPDI export did not produce unique material resource UIDs");
			}
		}
		Map<String, Assignment> materialAssignments = new HashMap<>();
		Map<String, Map<Integer, Assignment.BaselineValues>> expected = new java.util.HashMap<>();
		Set<String> timedWorkAssignments = new java.util.HashSet<>();
		Map<String, List<ExactWorkRow>> timedActualRows = new java.util.HashMap<>();
		Map<String, List<ExactWorkRow>> timedRemainingRows = new java.util.HashMap<>();
		Map<String, Map<Integer, List<ExactWorkRow>>> baselineWorkRows = new java.util.HashMap<>();
		Map<String, Map<Integer, List<ExactCostRow>>> baselineCostRows = new java.util.HashMap<>();
		Map<String, Map<Integer, Double>> taskBaselineFixedCosts = taskBaselineFixedCosts();
		Map<String, Map<Integer, Double>> taskBaselineTotalCosts = taskBaselineTotalCosts();
		// An MPO keeps the unassigned share in its baseline profiles instead.
		Map<String, Map<Integer, Long>> taskBaselineWork = nativeMpo == null ? taskBaselineWork() : Map.of();
		for (Map.Entry<ResourceAssignment, Assignment> exported : exportedAssignments.entrySet()) {
			Integer uid = exported.getKey().getUniqueID();
			if (nativeMpo != null && exported.getValue().getResource().isMaterial()) {
				if (uid == null || materialAssignments.put(uid.toString(), exported.getValue()) != null)
					throw new IOException("MSPDI export did not create a unique material assignment UID");
			}
			// Material assignments of a native file carry no timephased rows.
			if ((nativeMpo == null || !exported.getValue().getResource().isMaterial())
					&& (MPXConverter.exportsDatedWork(exported.getValue()) || splitWork.contains(exported.getKey()))) {
				if (uid == null || !timedWorkAssignments.add(uid.toString()))
					throw new IOException("MPXJ did not assign a unique identity to a personal-contour assignment");
				timedActualRows.put(uid.toString(), exactWorkRows(exported.getKey().getRawTimephasedActualRegularWork()));
				timedRemainingRows.put(uid.toString(), exactWorkRows(exported.getKey().getRawTimephasedRemainingRegularWork()));
			}
			Map<Integer, List<ExactWorkRow>> assignmentBaselineRows = new java.util.TreeMap<>();
			Map<Integer, List<ExactCostRow>> assignmentBaselineCostRows = new java.util.TreeMap<>();
			for (int slot = 0; slot <= 10; slot++) {
				Assignment baseline = exported.getValue().getBaselineAssignment(Integer.valueOf(slot), false);
				if (baseline == null) continue;
				if (baseline.getWorkContour().isPersonal()) {
					if (uid == null)
						throw new IOException("MPXJ did not assign an identity to a timephased assignment baseline");
					assignmentBaselineRows.put(Integer.valueOf(slot), exactWorkRows(
						MPXConverter.baselineTimephasedWorkRows(baseline)));
				}
				// A Baseline element has no overtime fields, so only cost rows can state the premium (#3564).
				if (baseline.getCostContour().isPersonal() || nativeMpo == null && baseline.hasOvertimeWork()) {
					if (uid == null)
						throw new IOException("MPXJ did not assign an identity to a timephased assignment baseline cost");
					assignmentBaselineCostRows.put(Integer.valueOf(slot), baselineTimephasedCostRows(baseline));
				}
			}
			if (!assignmentBaselineRows.isEmpty()) {
				if (baselineWorkRows.put(uid.toString(), Map.copyOf(assignmentBaselineRows)) != null)
					throw new IOException("MPXJ assigned duplicate identities to timephased assignment baselines");
			}
			if (!assignmentBaselineCostRows.isEmpty()) {
				if (baselineCostRows.put(uid.toString(), Map.copyOf(assignmentBaselineCostRows)) != null)
					throw new IOException("MPXJ assigned duplicate identities to timephased assignment baseline costs");
			}
			Map<Integer, Assignment.BaselineValues> zeroWorkSlots = new java.util.TreeMap<>();
			for (int slot = 0; slot <= 10; slot++) {
				Assignment.BaselineValues values = exported.getValue().getBaselineValues(slot);
				if (values != null && values.work() != null && values.work().longValue() == 0L)
					zeroWorkSlots.put(Integer.valueOf(slot), values);
			}
			if (zeroWorkSlots.isEmpty()) continue;
			if (uid == null)
				throw new IOException("MPXJ did not assign an identity to an assignment with zero baseline work");
			if (expected.put(uid.toString(), zeroWorkSlots) != null)
				throw new IOException("MPXJ assigned duplicate identities to baseline assignments");
		}
		Map<String, List<ImportedBaselinePeriod>> taskPeriods = new HashMap<>();
		for (Map.Entry<?, ?> transformation : taskLinker.getTransformationMap().entrySet()) {
			if (transformation.getKey() instanceof NormalTask task && !task.isExternal()
					&& !task.getImportedBaselinePeriods().isEmpty()
					&& transformation.getValue() instanceof org.mpxj.Task exported)
				taskPeriods.put(exported.getUniqueID().toString(), task.getImportedBaselinePeriods());
		}
		Map<String, List<ImportedBaselinePeriod>> resourcePeriods = new HashMap<>();
		exportedResources.forEach((resource, exported) -> {
			if (!resource.getImportedBaselinePeriods().isEmpty())
				resourcePeriods.put(exported.getUniqueID().toString(), resource.getImportedBaselinePeriods());
		});
		if (expected.isEmpty() && timedWorkAssignments.isEmpty() && baselineWorkRows.isEmpty()
				&& baselineCostRows.isEmpty() && taskBaselineFixedCosts.isEmpty()
				&& taskBaselineTotalCosts.isEmpty() && taskBaselineWork.isEmpty() && zeroUnassignedTaskWork.isEmpty()
				&& materialAssignments.isEmpty() && materialResources.isEmpty()
				&& taskPeriods.isEmpty() && resourcePeriods.isEmpty()
				&& exactWork.tasks().isEmpty() && nativeStartedAssignments.isEmpty()
				&& !data.getProjectProperties().getEditableActualCosts()
				&& !hasWorkRates(data)) return xml;
		javax.xml.parsers.DocumentBuilderFactory factory = MspdiProjectBoundary.secureDocumentBuilderFactory(true);
		org.w3c.dom.Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
		String namespace = document.getDocumentElement().getNamespaceURI();
		preserveNativeMaterialRates(document, namespace, materialResources);
		preserveWorkRates(document, namespace, data);
		org.w3c.dom.NodeList assignmentNodes = MspdiProjectBoundary.snapshot(
			document.getElementsByTagNameNS(namespace, "Assignment"));
		org.w3c.dom.NodeList taskNodes = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Task"));
		if (nativeMpo == null)
			MspdiZeroEffortSplit.write(document, assignmentNodes, exportedAssignments);
		preserveExactWork(taskNodes, exactWork.tasks());
		preserveExactWork(assignmentNodes, exactWork.assignments());
		preserveNativeStartedAssignments(assignmentNodes, nativeStartedAssignments);
		java.util.Set<String> applied = new java.util.HashSet<>();
		java.util.Set<String> appliedBaselineSlots = new java.util.HashSet<>();
		java.util.Set<String> appliedBaselineCostSlots = new java.util.HashSet<>();
		java.util.Set<String> normalizedTimedWork = new java.util.HashSet<>();
		java.util.Set<String> normalizedTaskFixedCosts = new java.util.HashSet<>();
		Set<String> normalizedZeroWork = new java.util.HashSet<>();
		java.util.Set<String> normalizedTaskTotalCosts = new java.util.HashSet<>();
		for (int index = 0; index < taskNodes.getLength(); index++) {
			org.w3c.dom.Element taskNode = (org.w3c.dom.Element) taskNodes.item(index);
			String uid = MspdiProjectBoundary.childText(taskNode, "UID", namespace);
			if (uid != null && zeroUnassignedTaskWork.contains(uid)) {
				if (!normalizedZeroWork.add(uid))
					throw new IOException("MSPDI output contains duplicate task identities for zero Work");
				preserveZeroTaskWork(taskNode);
			}
			Map<Integer, Double> costs = uid == null ? null : taskBaselineFixedCosts.get(uid);
			if (costs == null) continue;
			if (!normalizedTaskFixedCosts.add(uid))
				throw new IOException("MSPDI output contains duplicate task identities for baseline fixed cost");
			for (Map.Entry<Integer, Double> cost : costs.entrySet())
				putTaskBaselineScalar(document, taskNode, cost.getKey().intValue(), "FixedCost",
					cost.getValue().doubleValue());
		}
		if (!normalizedZeroWork.equals(zeroUnassignedTaskWork))
			throw new IOException("MSPDI output omitted a task with explicit zero Work");
		if (!normalizedTaskFixedCosts.equals(taskBaselineFixedCosts.keySet()))
			throw new IOException("MSPDI output omitted a task with baseline fixed cost");
		for (int index = 0; index < taskNodes.getLength(); index++) {
			org.w3c.dom.Element taskNode = (org.w3c.dom.Element) taskNodes.item(index);
			String uid = MspdiProjectBoundary.childText(taskNode, "UID", namespace);
			Map<Integer, Double> costs = uid == null ? null : taskBaselineTotalCosts.get(uid);
			if (costs == null) continue;
			if (!normalizedTaskTotalCosts.add(uid))
				throw new IOException("MSPDI output contains duplicate task identities for baseline total cost");
			for (Map.Entry<Integer, Double> cost : costs.entrySet())
				putTaskBaselineScalar(document, taskNode, cost.getKey().intValue(), "Cost",
					cost.getValue().doubleValue());
		}
		if (!normalizedTaskTotalCosts.equals(taskBaselineTotalCosts.keySet()))
			throw new IOException("MSPDI output omitted a task with baseline total cost");
		Set<String> seenMaterialAssignments = new HashSet<>();
		Map<String, Assignment> exportedByUid = exportedAssignmentsByUid();
		Set<String> manualCosts = new HashSet<>();
		for (int index = 0; index < assignmentNodes.getLength(); index++) {
			org.w3c.dom.Element assignmentNode = (org.w3c.dom.Element) assignmentNodes.item(index);
			String uid = childText(assignmentNode, "UID");
			Assignment sourceAssignment = exportedByUid.get(uid);
			if (data.getProjectProperties().getEditableActualCosts() && sourceAssignment != null) {
				Double amount = sourceAssignment.getManualActualCost();
				if (amount != null) {
					if (!manualCosts.add(uid)) throw new IOException("Duplicate manual cost assignment UID");
					writeManualActualCost(assignmentNode, amount);
				}
			}
			Assignment material = materialAssignments.get(uid);
			if (material != null) {
				if (!seenMaterialAssignments.add(uid))
					throw new IOException("MSPDI output contains duplicate material assignment UIDs");
				preserveNativeMaterialAssignment(assignmentNode, material);
			}
			if (uid != null && timedWorkAssignments.contains(uid)) {
				if (!normalizedTimedWork.add(uid))
					throw new IOException("MSPDI output contains duplicate personal-contour assignment identities");
				Assignment source = exportedByUid.get(uid);
				if (source == null)
					throw new IOException("MSPDI output contains an unknown personal-contour assignment");
				normalizeTimedAssignmentScalars(assignmentNode, source);
				if (!normalizeTimedAssignmentWorkRows(assignmentNode, timedActualRows.get(uid),
					timedRemainingRows.get(uid)))
					throw new IOException("MSPDI output omitted personal-contour timephased work");
			}
			Map<Integer, Assignment.BaselineValues> zeroWorkSlots = uid == null ? null : expected.get(uid);
			if (zeroWorkSlots == null)
				continue;
			if (!applied.add(uid))
				throw new IOException("MSPDI output contains duplicate assignment identities");
			for (Map.Entry<Integer, Assignment.BaselineValues> zeroWork : zeroWorkSlots.entrySet()) {
				int slot = zeroWork.getKey().intValue();
				preserveExplicitZeroBaselineWork(document, assignmentNode, slot);
			}
		}
		if (data.getProjectProperties().getEditableActualCosts()) {
			for (var entry : exportedByUid.entrySet()) {
				if (entry.getValue().getManualActualCost() != null && !manualCosts.contains(entry.getKey()))
					throw new IOException("MSPDI output omitted a manual cost assignment");
			}
		}
		if (!seenMaterialAssignments.equals(materialAssignments.keySet()))
			throw new IOException("MSPDI output omitted material assignments");
		if (!normalizedTimedWork.equals(timedWorkAssignments))
			throw new IOException("MSPDI output omitted a personal-contour assignment");
		if (!applied.equals(expected.keySet()))
			throw new IOException("MSPDI output omitted an assignment with zero baseline work");
		Map<String, List<org.w3c.dom.Element>> assignmentsByUid = assignmentsByUid(assignmentNodes, namespace);
		for (Map.Entry<String, Map<Integer, List<ExactWorkRow>>> entry : baselineWorkRows.entrySet()) {
			String uid = entry.getKey();
			for (Map.Entry<Integer, List<ExactWorkRow>> slotRows : entry.getValue().entrySet()) {
				org.w3c.dom.Element assignmentNode = findAssignment(assignmentsByUid, uid);
				if (assignmentNode == null)
					throw new IOException("MSPDI output omitted an assignment with timephased baseline work");
				normalizeAssignmentBaselineWorkRows(document, assignmentNode, slotRows.getKey().intValue(),
					slotRows.getValue());
				appliedBaselineSlots.add(uid + ":" + slotRows.getKey());
			}
		}
		java.util.Set<String> expectedBaselineSlots = new java.util.HashSet<>();
		baselineWorkRows.forEach((uid, slots) -> slots.keySet().forEach(slot -> expectedBaselineSlots.add(uid + ":" + slot)));
		if (!appliedBaselineSlots.equals(expectedBaselineSlots))
			throw new IOException("MSPDI output omitted assignment baseline timephased work");
		for (Map.Entry<String, Map<Integer, List<ExactCostRow>>> entry : baselineCostRows.entrySet()) {
			String uid = entry.getKey();
			for (Map.Entry<Integer, List<ExactCostRow>> slotRows : entry.getValue().entrySet()) {
				org.w3c.dom.Element assignmentNode = findAssignment(assignmentsByUid, uid);
				if (assignmentNode == null)
					throw new IOException("MSPDI output omitted an assignment with timephased baseline cost");
				normalizeAssignmentBaselineCostRows(document, assignmentNode, slotRows.getKey().intValue(),
					slotRows.getValue());
				appliedBaselineCostSlots.add(uid + ":" + slotRows.getKey());
			}
		}
		java.util.Set<String> expectedBaselineCostSlots = new java.util.HashSet<>();
		baselineCostRows.forEach((uid, slots) -> slots.keySet().forEach(slot -> expectedBaselineCostSlots.add(uid + ":" + slot)));
		if (!appliedBaselineCostSlots.equals(expectedBaselineCostSlots))
			throw new IOException("MSPDI output omitted assignment baseline timephased cost");
		// Add the unassigned share to the work actually represented by the
		// emitted assignment rows, not an independently rounded model total.
		// The importer can then recover the exact residual without manufacturing
		// or losing work through the external writer's assignment quantization.
		Map<String, Map<Integer, Long>> writtenAssignmentWork =
				writtenAssignmentBaselineWork(assignmentNodes, taskBaselineWork, exportedByUid);
		Set<String> normalizedTaskWork = new HashSet<>();
		for (int index = 0; index < taskNodes.getLength(); index++) {
			org.w3c.dom.Element taskNode = (org.w3c.dom.Element) taskNodes.item(index);
			String uid = MspdiProjectBoundary.childText(taskNode, "UID", namespace);
			Map<Integer, Long> work = uid == null ? null : taskBaselineWork.get(uid);
			if (work == null) continue;
			if (!normalizedTaskWork.add(uid))
				throw new IOException("MSPDI output contains duplicate task identities for baseline work");
			for (Map.Entry<Integer, Long> value : work.entrySet())
				putTaskBaselineWork(document, taskNode, value.getKey().intValue(), Math.addExact(value.getValue().longValue(),
					writtenAssignmentWork.getOrDefault(uid, Map.of()).getOrDefault(value.getKey(), 0L)));
		}
		if (!normalizedTaskWork.equals(taskBaselineWork.keySet()))
			throw new IOException("MSPDI output omitted a task with baseline work");
		appendOwnerBaselinePeriods(document, namespace, "Tasks", "Task", MpxImportState::taskBaselineWorkType, taskPeriods);
		appendOwnerBaselinePeriods(document, namespace, "Resources", "Resource",
			MpxImportState::resourceBaselineWorkType, resourcePeriods);
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		javax.xml.transform.TransformerFactory transformerFactory = javax.xml.transform.TransformerFactory.newInstance();
		transformerFactory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
		transformerFactory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
		javax.xml.transform.Transformer transformer = transformerFactory.newTransformer();
		transformer.setOutputProperty(javax.xml.transform.OutputKeys.ENCODING, "UTF-8");
		transformer.transform(new javax.xml.transform.dom.DOMSource(document),
			new javax.xml.transform.stream.StreamResult(result));
		return result.toByteArray();
	}

	/** MPXJ omits numeric zero; an authored zero must be distinguished from no value. */
	private static void writeManualActualCost(org.w3c.dom.Element node, double amount) throws IOException {
		List<org.w3c.dom.Element> fields = directChildren(node, "ActualCost");
		if (fields.size() > 1) throw new IOException("Duplicated actual cost");
		org.w3c.dom.Element field;
		if (fields.isEmpty()) {
			field = node.getOwnerDocument().createElementNS(node.getNamespaceURI(), "ActualCost");
			// ActualCost follows the assignment identifiers and PercentWorkComplete.
			org.w3c.dom.Element before = childElement(node, "PercentWorkComplete");
			if (before == null) before = childElement(node, "ResourceUID");
			if (before == null) throw new IOException("Missing manual cost assignment identity");
			node.insertBefore(field, before.getNextSibling());
		} else field = fields.getFirst();
		field.setTextContent(BigDecimal.valueOf(amount).movePointRight(2).toPlainString());
	}

	/** Restore full precision in existing native XML fields the external writer shortens. */
	private static void preserveNativeMaterialAssignment(org.w3c.dom.Element node, Assignment source) throws IOException {
		replaceNativeMaterialValue(node, "Units", BigDecimal.valueOf(MPXConverter.materialUnits(source)).toPlainString());
		replaceNativeMaterialValue(node, "Start", formatMspdiWallTime(source.getStart()));
		replaceNativeMaterialValue(node, "Finish", formatMspdiWallTime(source.getEnd()));
		if (source.getActualStart() != 0L) {
			replaceNativeMaterialValue(node, "ActualStart", formatMspdiWallTime(source.getActualStart()));
			if (source.getStop() != 0L)
				replaceNativeMaterialValue(node, "Stop", formatMspdiWallTime(source.getStop()));
		}
		if (source.getActualFinish() != 0L)
			replaceNativeMaterialValue(node, "ActualFinish", formatMspdiWallTime(source.getActualFinish()));
	}

	private record MaterialRateKey(int table, LocalDateTime start, LocalDateTime end) { }

	private static void preserveNativeMaterialRates(org.w3c.dom.Document document, String namespace,
			Map<String, org.mpxj.Resource> resources) throws IOException {
		if (resources.isEmpty()) return;
		Set<String> seen = new HashSet<>();
		org.w3c.dom.NodeList resourceNodes = MspdiProjectBoundary.snapshot(
			document.getElementsByTagNameNS(namespace, "Resource"));
		for (int index = 0; index < resourceNodes.getLength(); index++) {
			org.w3c.dom.Element node = (org.w3c.dom.Element) resourceNodes.item(index);
			String uid = childText(node, "UID");
			org.mpxj.Resource resource = resources.get(uid);
			if (resource == null) continue;
			if (!seen.add(uid) || !"0".equals(childText(node, "Type")))
				throw new IOException("MSPDI output lost a material resource identity");
			double scalarRate = resource.getStandardRate() == null ? 0D : resource.getStandardRate().getAmount();
			double scalarPerUse = perUse(resource.getCostPerUse());
			preserveMaterialAmounts(node, scalarRate, scalarPerUse);
			Map<MaterialRateKey, CostRateTableEntry> rows = new HashMap<>();
			Set<MaterialRateKey> implicitRows = new HashSet<>();
			for (int table = 0; table < CostRateTable.MAX_TABLES; table++) {
				CostRateTable rateTable = resource.getCostRateTable(table);
				if (rateTable == null) continue;
				for (int row = 0; row < rateTable.size(); row++) {
					CostRateTableEntry entry = rateTable.get(row);
					MaterialRateKey key = new MaterialRateKey(table, entry.getStartDate(), entry.getEndDate());
					if (rows.put(key, entry) != null)
						throw new IOException("Duplicate native material cost-rate row");
					boolean startOpen = LocalDateTimeHelper.START_DATE_NA.equals(key.start());
					boolean endOpen = LocalDateTimeHelper.END_DATE_NA.equals(key.end());
					// A's undated sole row can be represented by the scalar. MPXJ also omits
					// an all-zero initial row if its bounds are implied by the next rate.
					if (startOpen && (table == 0 && rateTable.size() == 1 && endOpen
							&& entry.getStandardRate().getAmount() == scalarRate && perUse(entry.getCostPerUse()) == scalarPerUse
							|| entry.getStandardRate().getAmount() == 0D && perUse(entry.getCostPerUse()) == 0D
								&& (endOpen || row + 1 < rateTable.size()
									&& key.end().equals(rateTable.get(row + 1).getStartDate()))))
						implicitRows.add(key);
				}
			}
			for (org.w3c.dom.Element group : directChildren(node, "Rates")) {
				for (org.w3c.dom.Element row : directChildren(group, "Rate")) {
					MaterialRateKey key = new MaterialRateKey(Integer.parseInt(childText(row, "RateTable")),
						LocalDateTime.parse(childText(row, "RatesFrom")), LocalDateTime.parse(childText(row, "RatesTo")));
					CostRateTableEntry entry = rows.remove(key);
					if (entry == null) throw new IOException("Unexpected or duplicate material cost-rate row in MSPDI output");
					preserveMaterialAmounts(row, entry.getStandardRate().getAmount(), perUse(entry.getCostPerUse()));
				}
			}
			if (!implicitRows.containsAll(rows.keySet()))
				throw new IOException("MSPDI output omitted a material cost-rate row");
		}
		if (!seen.equals(resources.keySet())) throw new IOException("MSPDI output omitted a material resource");
	}

	/**
	 * The external writer stores a rate per hour with four decimals, which visibly changes a monthly or
	 * yearly amount. Write the hourly amount in full where those decimals lost something (#3027).
	 */
	private static void preserveWorkRates(org.w3c.dom.Document document, String namespace, ProjectFile data) {
		Map<String, org.mpxj.Resource> resources = new HashMap<>();
		for (org.mpxj.Resource resource : data.getResources())
			if (resource.getUniqueID() != null && resource.getType() != org.mpxj.ResourceType.MATERIAL)
				resources.put(resource.getUniqueID().toString(), resource);
		var units = data.getProjectProperties();
		org.w3c.dom.NodeList nodes = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Resource"));
		for (int index = 0; index < nodes.getLength(); index++) {
			org.w3c.dom.Element node = (org.w3c.dom.Element) nodes.item(index);
			org.mpxj.Resource resource = resources.get(childText(node, "UID"));
			if (resource == null) continue;
			preserveHourlyAmount(node, "StandardRate", resource.getStandardRate(), units);
			preserveHourlyAmount(node, "OvertimeRate", resource.getOvertimeRate(), units);
			for (org.w3c.dom.Element group : directChildren(node, "Rates")) {
				for (org.w3c.dom.Element row : directChildren(group, "Rate")) {
					LocalDateTime start = LocalDateTime.parse(childText(row, "RatesFrom"));
					CostRateTable table = resource.getCostRateTable(Integer.parseInt(childText(row, "RateTable")));
					if (table == null) continue;
					for (CostRateTableEntry entry : table) {
						if (!start.equals(entry.getStartDate())) continue;
						preserveHourlyAmount(row, "StandardRate", entry.getStandardRate(), units);
						preserveHourlyAmount(row, "OvertimeRate", entry.getOvertimeRate(), units);
					}
				}
			}
		}
	}

	private static boolean hasWorkRates(ProjectFile data) {
		for (org.mpxj.Resource resource : data.getResources()) {
			if (resource.getType() == org.mpxj.ResourceType.MATERIAL) continue;
			for (int index = 0; index < CostRateTable.MAX_TABLES; index++) {
				CostRateTable table = resource.getCostRateTable(index);
				if (table == null) continue;
				for (CostRateTableEntry entry : table)
					if (isCharged(entry.getStandardRate()) || isCharged(entry.getOvertimeRate())) return true;
			}
		}
		return false;
	}

	private static boolean isCharged(org.mpxj.Rate rate) {
		return rate != null && rate.getAmount() != 0D;
	}

	private static void preserveHourlyAmount(org.w3c.dom.Element parent, String field, org.mpxj.Rate rate,
			org.mpxj.TimeUnitDefaultsContainer units) {
		org.w3c.dom.Element element = childElement(parent, field);
		if (element == null || rate == null) return;
		double hourly = org.mpxj.common.RateHelper.convertToHours(units, rate);
		double written = Double.parseDouble(element.getTextContent().trim());
		// Differences of a few units in the last place come from the unit conversion, not from rounding.
		if (Double.isFinite(hourly) && Math.abs(written - hourly) > Math.abs(hourly) * 1e-12)
			element.setTextContent(BigDecimal.valueOf(hourly).toPlainString());
	}

	private static double perUse(Number cost) {
		return cost == null ? 0D : cost.doubleValue();
	}

	private static void preserveMaterialAmounts(org.w3c.dom.Element node, double standardRate, double costPerUse)
			throws IOException {
		if (standardRate != 0D && !"8".equals(childText(node, "StandardRateFormat")))
			throw new IOException("MSPDI output changed a material rate's per-unit format");
		if (standardRate != 0D || childElement(node, "StandardRate") != null)
			replaceNativeMaterialValue(node, "StandardRate", BigDecimal.valueOf(standardRate).toPlainString());
		if (costPerUse != 0D || childElement(node, "CostPerUse") != null)
			replaceNativeMaterialValue(node, "CostPerUse", BigDecimal.valueOf(costPerUse).movePointRight(2).toPlainString());
	}

	private static void replaceNativeMaterialValue(org.w3c.dom.Element parent, String field, String text) throws IOException {
		List<org.w3c.dom.Element> nodes = directChildren(parent, field);
		if (nodes.size() != 1)
			throw new IOException("MSPDI export omitted or duplicated material " + field);
		nodes.getFirst().setTextContent(text);
	}

	private Set<String> zeroUnassignedTaskWorkIds(boolean standaloneMspdi) {
		Set<String> ids = new java.util.HashSet<>();
		for (Map.Entry<?, ?> transformation : taskLinker.getTransformationMap().entrySet()) {
			if (!(transformation.getKey() instanceof NormalTask task)
					|| !(transformation.getValue() instanceof org.mpxj.Task exported)
					|| task.isWbsParent() || task.hasRealAssignments()
					|| task.getDurationMillis() <= 0L || task.getWork(null) != 0L) continue;
			// A positive-duration marked milestone has no native Work sidecar.
			if (!isMarkedUnassignedLeaf(task) && (!standaloneMspdi || !task.isNormal())) continue;
			ids.add(exported.getUniqueID().toString());
		}
		return ids;
	}

	private static boolean isMarkedUnassignedLeaf(NormalTask task) {
		return task.isMarkTaskAsMilestone() && task.getDurationMillis() > 0L && !task.isSummary()
			&& !task.isWbsParent() && !task.hasRealAssignments() && !task.isSubproject() && !task.isExternal();
	}

	private record ExactCurrentWork(long work, long actual, long remaining) {
		boolean fractionalSeconds() { return work % 1_000L != 0L || actual % 1_000L != 0L || remaining % 1_000L != 0L; }
	}
	private record NativeStartedAssignment(long start, long finish, long stop) { }
	private record ExactWorkProjection(Map<String, ExactCurrentWork> tasks, Map<String, ExactCurrentWork> assignments) { }

	/** The pinned writer rounds work onto whole seconds; the standard duration fields allow fractions. */
	private ExactWorkProjection exactCurrentWork(boolean nativeMpo) throws IOException {
		Map<String, ExactCurrentWork> tasks = new HashMap<>();
		Map<String, ExactCurrentWork> assignments = new HashMap<>();
		for (var entry : exportedAssignments.entrySet()) {
			Assignment row = entry.getValue();
			if (!(row.getTask() instanceof NormalTask task)) continue;
			boolean markedMilestone = isMarkedUnassignedLeaf(task) && task.getAssignments().size() == 1
				&& row.isDefault() && row.getWorkContourTypeKind() == com.microproject.model.assignment.contour.ContourTypes.Kind.FLAT
				&& !row.hasImportedTimephasedWork() && task.getTaskSplitIntervals().isEmpty();
			boolean manualNative = nativeMpo && task.hasNativeFlatManualWorkWindow(row)
				&& task.getWork(null) == row.getWork(null) && task.getRemainingWork() == row.getRemainingWork(null);
			if (!markedMilestone && !manualNative) continue;
			var taskWork = new ExactCurrentWork(task.getWork(null), task.getActualWork(null), task.getRemainingWork());
			var rowWork = new ExactCurrentWork(row.getWork(null), row.getActualWork(null), row.getRemainingWork());
			if (!taskWork.fractionalSeconds() && !rowWork.fractionalSeconds()) continue;
			Integer rowUid = entry.getKey().getUniqueID();
			Integer taskUid = entry.getKey().getTaskUniqueID();
			if (taskUid == null || rowUid == null || tasks.put(taskUid.toString(), taskWork) != null
					|| assignments.put(rowUid.toString(), rowWork) != null)
				throw new IOException("MSPDI export did not identify exact Work");
		}
		return new ExactWorkProjection(tasks, assignments);
	}

	/** Native fixed-work rows need an explicit Stop so shaped ActualWork remains a stable prefix on reload. */
	private Map<String, NativeStartedAssignment> nativeStartedAssignmentsWithStop() throws IOException {
		Map<String, NativeStartedAssignment> assignments = new HashMap<>();
		for (Map.Entry<ResourceAssignment, Assignment> entry : exportedAssignments.entrySet()) {
			Assignment row = entry.getValue();
			if (!(row.getTask() instanceof NormalTask task)
					|| task.getSchedulingType() != com.microproject.schedule.SchedulingType.Kind.FIXED_WORK.code()
					|| row.isDefault() || row.getWorkContour().isPersonal() || row.hasImportedTimephasedWork()
					|| !task.getTaskSplitIntervals().isEmpty()
					|| row.getWorkContourTypeKind() == com.microproject.model.assignment.contour.ContourTypes.Kind.FLAT
					|| row.getWorkContourTypeKind() == com.microproject.model.assignment.contour.ContourTypes.Kind.CONTOURED)
				continue;
			long work = row.getWork(null);
			long actual = row.getActualWork(null);
			if (actual <= 0L || actual >= work) continue;
			long start = row.getStart();
			long finish = row.getEnd();
			long stop = row.getStop();
			if (start <= 0L || stop <= start || stop >= finish)
				throw new IOException("Native MPO standard-contour assignment has no representable actual Stop");
			if (!withinOneSecond(actual, row.work(start, stop)))
				throw new IOException("Native MPO standard-contour Stop does not preserve actual work");
			Integer uid = entry.getKey().getUniqueID();
			if (uid == null || assignments.put(uid.toString(), new NativeStartedAssignment(start, finish, stop)) != null)
				throw new IOException("MSPDI export did not produce a unique started assignment UID");
		}
		return Map.copyOf(assignments);
	}

	private static boolean withinOneSecond(long first, long second) {
		return first >= second ? first - second <= 1_000L : second - first <= 1_000L;
	}

	private static void preserveExactWork(org.w3c.dom.NodeList rows, Map<String, ExactCurrentWork> expected)
			throws IOException {
		if (expected.isEmpty()) return;
		Set<String> seen = new HashSet<>();
		for (int index = 0; index < rows.getLength(); index++) {
			org.w3c.dom.Element node = (org.w3c.dom.Element) rows.item(index);
			String uid = childText(node, "UID");
			ExactCurrentWork work = expected.get(uid);
			if (work == null) continue;
			if (!seen.add(uid)) throw new IOException("MSPDI output duplicated an exact Work identity");
			setDurationField(node, "Work", work.work());
			setDurationField(node, "ActualWork", work.actual());
			setDurationField(node, "RemainingWork", work.remaining());
		}
		if (!seen.equals(expected.keySet())) throw new IOException("MSPDI output omitted exact Work");
	}

	private static void preserveNativeStartedAssignments(org.w3c.dom.NodeList rows,
		Map<String, NativeStartedAssignment> expected) throws IOException {
		if (expected.isEmpty()) return;
		Set<String> seen = new HashSet<>();
		for (int index = 0; index < rows.getLength(); index++) {
			org.w3c.dom.Element node = (org.w3c.dom.Element) rows.item(index);
			String uid = childText(node, "UID");
			NativeStartedAssignment source = expected.get(uid);
			if (source == null) continue;
			if (!seen.add(uid)) throw new IOException("MSPDI output duplicated a started assignment identity");
			replaceNativeMaterialValue(node, "Start", formatMspdiWallTime(source.start()));
			replaceNativeMaterialValue(node, "Finish", formatMspdiWallTime(source.finish()));
			setNativeStopValue(node, formatMspdiWallTime(source.stop()));
		}
		if (!seen.equals(expected.keySet()))
			throw new IOException("MSPDI output omitted a started standard-contour assignment");
	}

	private static void setNativeStopValue(org.w3c.dom.Element parent, String value) throws IOException {
		List<org.w3c.dom.Element> stops = directChildren(parent, "Stop");
		if (stops.size() > 1) throw new IOException("MSPDI output duplicated an assignment Stop");
		if (!stops.isEmpty()) {
			stops.getFirst().setTextContent(value);
			return;
		}
		org.w3c.dom.Element start = childElement(parent, "Start");
		if (start == null) throw new IOException("MSPDI output omitted a started assignment's Start");
		org.w3c.dom.Element stop = parent.getOwnerDocument().createElementNS(parent.getNamespaceURI(), "Stop");
		stop.setTextContent(value);
		parent.insertBefore(stop, start.getNextSibling());
	}

	private static void preserveZeroTaskWork(org.w3c.dom.Element task) throws IOException {
		if (childElement(task, "Work") != null) return;
		// MPXJ omits zero, but on import an omitted Work falls back to the default
		// assignment's constructor amount. MSPDI places Work after DurationFormat.
		org.w3c.dom.Element duration = childElement(task, "DurationFormat");
		if (duration == null) duration = childElement(task, "Duration");
		if (duration == null) throw new IOException("MSPDI output omitted a task duration for zero Work");
		org.w3c.dom.Element work = task.getOwnerDocument().createElementNS(task.getNamespaceURI(), "Work");
		work.setTextContent("PT0H0M0S");
		task.insertBefore(work, duration.getNextSibling());
	}

	private Map<String, Map<Integer, Double>> taskBaselineFixedCosts() throws IOException {
		Map<String, Map<Integer, Double>> result = new java.util.HashMap<>();
		for (Map.Entry<?, ?> transformation : taskLinker.getTransformationMap().entrySet()) {
			if (!(transformation.getKey() instanceof NormalTask task)
					|| !(transformation.getValue() instanceof org.mpxj.Task exported)
					|| exportedLinkOnlyTasks.contains(task)) continue;
			if (exported == null || exported.getUniqueID() == null) continue;
			Map<Integer, Double> costs = new java.util.TreeMap<>();
			for (int slot = 0; slot <= 10; slot++) {
				if (!(task.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot snapshot)) continue;
				costs.put(Integer.valueOf(slot), Double.valueOf(snapshot.getFixedCost()));
			}
			if (!costs.isEmpty() && result.put(exported.getUniqueID().toString(), Map.copyOf(costs)) != null)
				throw new IOException("MPXJ assigned duplicate task identities to baseline fixed costs");
		}
		return result;
	}

	private Map<String, Map<Integer, Double>> taskBaselineTotalCosts() throws IOException {
		Map<String, Map<Integer, Double>> result = new java.util.HashMap<>();
		for (Map.Entry<?, ?> transformation : taskLinker.getTransformationMap().entrySet()) {
			if (!(transformation.getKey() instanceof NormalTask task)
					|| !(transformation.getValue() instanceof org.mpxj.Task exported)
					|| exportedLinkOnlyTasks.contains(task)) continue;
			if (exported.getUniqueID() == null) continue;
			Map<Integer, Double> costs = new java.util.TreeMap<>();
			for (int slot = 0; slot <= 10; slot++) {
				if (!(task.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot snapshot)) continue;
				Double cost = snapshot.getImportedBaselineCost();
				if (cost != null) costs.put(Integer.valueOf(slot), cost);
			}
			if (!costs.isEmpty() && result.put(exported.getUniqueID().toString(), Map.copyOf(costs)) != null)
				throw new IOException("MPXJ assigned duplicate task identities to baseline total costs");
		}
		return result;
	}

	/**
	 * Unassigned share of the assigned tasks, which no assignment row carries (#3391). A summary's work is a roll-up and is not written.
	 */
	private Map<String, Map<Integer, Long>> taskBaselineWork() throws IOException {
		Map<String, Map<Integer, Long>> result = new java.util.HashMap<>();
		for (Map.Entry<?, ?> transformation : taskLinker.getTransformationMap().entrySet()) {
			if (!(transformation.getKey() instanceof NormalTask task)
					|| !(transformation.getValue() instanceof org.mpxj.Task exported)) continue;
			if (exported.getUniqueID() == null || task.isWbsParent() || task.isSummary()
					|| !task.hasRealAssignments()) continue;
			Map<Integer, Long> work = new java.util.TreeMap<>();
			for (int slot = 0; slot <= 10; slot++) {
				if (!(task.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot snapshot)) continue;
				Assignment unassigned = snapshot.findAssignment(ResourceImpl.getUnassignedInstance());
				if (unassigned == null || unassigned.work(0L, Long.MAX_VALUE) <= 0L) continue;
				work.put(Integer.valueOf(slot), Long.valueOf(unassigned.work(0L, Long.MAX_VALUE)));
			}
			if (!work.isEmpty() && result.put(exported.getUniqueID().toString(), Map.copyOf(work)) != null)
				throw new IOException("MPXJ assigned duplicate task identities to baseline work");
		}
		return result;
	}

	/** Exact labor scalar Work has priority over timephased Work, as on import. */
	private static Map<String, Map<Integer, Long>> writtenAssignmentBaselineWork(
			org.w3c.dom.NodeList assignmentNodes, Map<String, Map<Integer, Long>> wanted,
			Map<String, Assignment> exportedByUid) throws IOException {
		Map<String, Map<Integer, Long>> result = new java.util.HashMap<>();
		for (int index = 0; index < assignmentNodes.getLength(); index++) {
			org.w3c.dom.Element assignment = (org.w3c.dom.Element) assignmentNodes.item(index);
			String uid = childText(assignment, "TaskUID");
			if (uid == null || !wanted.containsKey(uid)) continue;
			Assignment source = exportedByUid.get(childText(assignment, "UID"));
			if (source == null) throw new IOException("MSPDI output contains an unknown assignment for baseline work");
			// TaskSnapshot.work is labor-only; material quantities and cost
			// resource assignments must not become unassigned labor on import.
			if (!source.isLabor()) continue;
			for (Integer slot : wanted.get(uid).keySet()) {
				org.w3c.dom.Element baseline = findBaseline(assignment, slot.intValue());
				if (baseline == null) continue;
				try {
					Long scalar = com.microproject.exchange.normalize.ExternalDuration.parseMspdiMillis(
							childText(baseline, "Work"));
					long work = scalar == null ? 0L : scalar.longValue();
					if (scalar == null) {
						String workType = Integer.toString(MpxImportState.assignmentBaselineWorkType(slot.intValue()));
						for (org.w3c.dom.Element row : directChildren(baseline, "TimephasedData")) {
							if (workType.equals(childText(row, "Type"))) {
								Long rowWork = com.microproject.exchange.normalize.ExternalDuration.parseMspdiMillis(childText(row, "Value"));
								if (rowWork != null) work = Math.addExact(work, rowWork.longValue());
							}
						}
					}
					result.computeIfAbsent(uid, key -> new java.util.HashMap<>())
							.merge(slot, Long.valueOf(work), Math::addExact);
				} catch (IllegalArgumentException | ArithmeticException invalid) {
					throw new IOException("Invalid emitted MSPDI assignment baseline work", invalid);
				}
			}
		}
		return result;
	}

	private static void putTaskBaselineWork(org.w3c.dom.Document document, org.w3c.dom.Element taskNode,
		int slot, long millis) throws IOException {
		org.w3c.dom.Element baseline = findBaseline(taskNode, slot);
		if (baseline == null) {
			baseline = document.createElementNS(taskNode.getNamespaceURI(), "Baseline");
			org.w3c.dom.Element number = document.createElementNS(taskNode.getNamespaceURI(), "Number");
			number.setTextContent(Integer.toString(slot));
			baseline.appendChild(number);
			insertTaskBaselineAtSchemaPosition(taskNode, baseline, slot);
		}
		org.w3c.dom.Element work = childElement(baseline, "Work");
		if (work == null) {
			work = document.createElementNS(taskNode.getNamespaceURI(), "Work");
			org.w3c.dom.Node following = null;
			for (String name : new String[] { "Cost", "BCWS", "BCWP", "FixedCost" }) {
				following = childElement(baseline, name);
				if (following != null) break;
			}
			baseline.insertBefore(work, following);
		}
		work.setTextContent(durationMillisToMspdi(millis));
	}

	private static void putTaskBaselineScalar(org.w3c.dom.Document document, org.w3c.dom.Element taskNode,
		int slot, String fieldName, double value) throws IOException {
		if (!Double.isFinite(value)) throw new IOException("Baseline " + fieldName + " must be finite");
		org.w3c.dom.Element baseline = findBaseline(taskNode, slot);
		if (baseline == null) {
			baseline = document.createElementNS(taskNode.getNamespaceURI(), "Baseline");
			insertTaskBaselineAtSchemaPosition(taskNode, baseline, slot);
		}
		org.w3c.dom.Element field = childElement(baseline, fieldName);
		if (field == null) {
			field = document.createElementNS(taskNode.getNamespaceURI(), fieldName);
			baseline.appendChild(field);
		}
		// MSPDI currency values are stored in hundredths; the model and MPXJ use
		// whole currency units.
		field.setTextContent(serializeMspdiCurrency(BigDecimal.valueOf(value)));
	}

	private static String serializeMspdiCurrency(BigDecimal modelValue) {
		BigDecimal hundredths = modelValue.movePointRight(2);
		double asDouble = hundredths.doubleValue();
		if (Double.isFinite(asDouble)) {
			BigDecimal nearestHundredth = hundredths.setScale(0, MSPDI_HUNDREDTH_ROUNDING);
			BigDecimal floatingPointNoise = BigDecimal.valueOf(Math.ulp(asDouble) * 2.0D);
			if (hundredths.subtract(nearestHundredth).abs().compareTo(floatingPointNoise) <= 0)
				hundredths = nearestHundredth;
		}
		return hundredths.stripTrailingZeros().toPlainString();
	}

	private static void insertTaskBaselineAtSchemaPosition(org.w3c.dom.Element task,
		org.w3c.dom.Element baseline, int slot) throws IOException {
		org.w3c.dom.Node firstOutlineCode = null;
		org.w3c.dom.Node greaterSlotBaseline = null;
		for (org.w3c.dom.Node child = task.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (!(child instanceof org.w3c.dom.Element element)) continue;
			if (isNamedElement(element, "Baseline", task.getNamespaceURI())) {
				String number = MspdiProjectBoundary.childText(element, "Number", task.getNamespaceURI());
				try {
					if (number != null && Integer.parseInt(number) > slot) {
						greaterSlotBaseline = child;
						break;
					}
				} catch (NumberFormatException exception) {
					throw new IOException("MSPDI output contains an invalid task baseline number", exception);
				}
				continue;
			}
			if (isNamedElement(element, "OutlineCode", task.getNamespaceURI())) {
				firstOutlineCode = child;
				break;
			}
		}
		org.w3c.dom.Node insertionPoint = greaterSlotBaseline == null ? firstOutlineCode : greaterSlotBaseline;
		if (insertionPoint == null) task.appendChild(baseline);
		else task.insertBefore(baseline, insertionPoint);
		org.w3c.dom.Element number = task.getOwnerDocument()
			.createElementNS(task.getNamespaceURI(), "Number");
		number.setTextContent(Integer.toString(slot));
		baseline.insertBefore(number, baseline.getFirstChild());
	}

	private static List<ExactCostRow> baselineTimephasedCostRows(Assignment baseline) throws IOException {
		List<ExactCostRow> result = new ArrayList<>();
		com.microproject.model.calendar.WorkCalendar calendar = baseline.getEffectiveWorkCalendar();
		long start = calendar.adjustInsideCalendar(baseline.getStart(), false);
		long finish = baseline.getFinish();
		long cursor = start;
		while (cursor < finish) {
			long nextDay = com.microproject.util.DateTime.nextDay(com.microproject.util.DateTime.dayFloor(cursor));
			long segmentEnd = Math.min(finish, nextDay);
			long workingEnd = segmentEnd == nextDay ? calendar.adjustInsideCalendar(segmentEnd, true) : segmentEnd;
			long workingDuration = calendar.compare(workingEnd, cursor, false);
			if (workingDuration > 0L) {
				double value = baseline.cost(cursor, workingEnd);
				if (!Double.isFinite(value) || value < 0.0D)
					throw new IOException("Assignment baseline cost contour produced an invalid value");
				result.add(new ExactCostRow(cursor, workingEnd, BigDecimal.valueOf(value).stripTrailingZeros()));
			}
			if (segmentEnd <= cursor)
				throw new IOException("Cannot advance an assignment baseline cost interval");
			cursor = segmentEnd < finish ? calendar.adjustInsideCalendar(segmentEnd, false) : segmentEnd;
		}
		if (result.isEmpty()) throw new IOException("Assignment baseline cost contour has no working intervals");
		return List.copyOf(result);
	}

	/** The first exported assignment of each UID. */
	private Map<String, Assignment> exportedAssignmentsByUid() {
		Map<String, Assignment> result = new HashMap<>();
		for (Map.Entry<ResourceAssignment, Assignment> exported : exportedAssignments.entrySet())
			if (exported.getKey().getUniqueID() != null)
				result.putIfAbsent(exported.getKey().getUniqueID().toString(), exported.getValue());
		return result;
	}

	private static void normalizeTimedAssignmentScalars(org.w3c.dom.Element assignmentNode,
		Assignment source) throws IOException {
		setDurationField(assignmentNode, "Work", source.getWork(null));
		setDurationField(assignmentNode, "ActualWork", source.getActualWork(null));
		setDurationField(assignmentNode, "RemainingWork", source.getRemainingWork());
	}

	private static void setDurationField(org.w3c.dom.Element parent, String name, long millis) throws IOException {
		org.w3c.dom.Element element = childElement(parent, name);
		if (element == null) {
			if (millis != 0L) throw new IOException("MSPDI output omitted nonzero " + parent.getLocalName() + " " + name);
			return;
		}
		element.setTextContent(durationMillisToMspdi(millis));
	}

	private static List<ExactWorkRow> exactWorkRows(List<org.mpxj.TimephasedWork> rows) throws IOException {
		List<ExactWorkRow> result = new ArrayList<>();
		for (org.mpxj.TimephasedWork row : rows) {
			org.mpxj.Duration amount = row.getTotalAmount();
			if (amount == null || amount.getUnits() != org.mpxj.TimeUnit.HOURS
					|| row.getStart() == null || row.getFinish() == null)
				throw new IOException("MPXJ personal-contour work row has no exact hour amount");
			result.add(new ExactWorkRow(
				com.microproject.exchange.converter.type.DateUTCConverter.toModelTime(com.microproject.exchange.mpx.converter.MpxDates.toDate(row.getStart())),
				com.microproject.exchange.converter.type.DateUTCConverter.toModelTime(com.microproject.exchange.mpx.converter.MpxDates.toDate(row.getFinish())),
				Math.round(amount.getDuration() * 60L * 60L * 1000L)));
		}
		return List.copyOf(result);
	}

	private boolean normalizeTimedAssignmentWorkRows(org.w3c.dom.Element assignmentNode,
		List<ExactWorkRow> actualRows, List<ExactWorkRow> remainingRows)
			throws IOException {
		Map<String, ExactWorkRow> expectedActual = indexWorkRows(actualRows);
		Map<String, ExactWorkRow> expectedRemaining = indexWorkRows(remainingRows);
		for (org.w3c.dom.Element row : directChildren(assignmentNode, "TimephasedData")) {
			String type = childText(row, "Type");
			if (!"1".equals(type) && !"2".equals(type)) continue;
			List<org.w3c.dom.Element> units = directChildren(row, "Unit");
			if (units.size() != 1)
				throw new IOException("MSPDI personal-contour work row is missing or duplicates its unit");
			// MPXJ uses the duration display-unit enum here; MSPDI's Unit uses
			// a separate enum. These timephased values are per-day totals.
			units.get(0).setTextContent("2");
			long start = parseMspdiWallTime(childText(row, "Start"));
			long finish = parseMspdiWallTime(childText(row, "Finish"));
			Map<String, ExactWorkRow> expectedRows = "2".equals(type) ? expectedActual : expectedRemaining;
			ExactWorkRow expected = expectedRows.remove(workIntervalKey(start, finish));
			if (expected == null)
				throw new IOException("MSPDI personal-contour work row does not match its source interval");
			String exactValue = durationMillisToMspdi(expected.work());
			if (childText(row, "Value") == null) {
				if (expected.work() != 0L || childText(row, "Start") == null || childText(row, "Finish") == null)
					throw new IOException("MSPDI personal-contour work row is missing its value");
				org.w3c.dom.Element value = row.getOwnerDocument()
					.createElementNS(row.getNamespaceURI(), "Value");
				value.setTextContent(exactValue);
				row.appendChild(value);
			} else {
				childElement(row, "Value").setTextContent(exactValue);
			}
		}
		return expectedActual.isEmpty() && expectedRemaining.isEmpty()
			&& !(actualRows.isEmpty() && remainingRows.isEmpty());
	}

	private static Map<String, ExactWorkRow> indexWorkRows(List<ExactWorkRow> rows) throws IOException {
		Map<String, ExactWorkRow> result = new java.util.HashMap<>();
		for (ExactWorkRow row : rows) {
			if (result.put(workIntervalKey(row.start(), row.finish()), row) != null)
				throw new IOException("MPXJ personal-contour work rows have duplicate intervals");
		}
		return result;
	}

	/** MSPDI dates are written to the second, so a written row is matched to its source at that precision (#3248). */
	private static String workIntervalKey(long start, long finish) {
		return Math.floorDiv(start, 1000L) + ":" + Math.floorDiv(finish, 1000L);
	}

	/** The assignment rows by UID, read once: searching the list for every UID is quadratic. */
	private static Map<String, List<org.w3c.dom.Element>> assignmentsByUid(org.w3c.dom.NodeList assignments,
			String namespace) {
		Map<String, List<org.w3c.dom.Element>> result = new HashMap<>();
		for (int index = 0; index < assignments.getLength(); index++) {
			org.w3c.dom.Element assignment = (org.w3c.dom.Element) assignments.item(index);
			result.computeIfAbsent(MspdiProjectBoundary.childText(assignment, "UID", namespace), uid -> new ArrayList<>(1))
					.add(assignment);
		}
		return result;
	}

	private static org.w3c.dom.Element findAssignment(Map<String, List<org.w3c.dom.Element>> assignments, String uid)
			throws IOException {
		List<org.w3c.dom.Element> matches = assignments.get(uid);
		if (matches == null) return null;
		if (matches.size() > 1) throw new IOException("MSPDI output contains duplicate assignment identities");
		return matches.getFirst();
	}

	private static void normalizeAssignmentBaselineWorkRows(org.w3c.dom.Document document,
		org.w3c.dom.Element assignment, int slot, List<ExactWorkRow> rows) throws IOException {
		normalizeAssignmentBaselineRows(document, assignment, slot, MpxImportState.assignmentBaselineWorkType(slot),
			rows, ExactWorkRow::start, ExactWorkRow::finish, row -> durationMillisToMspdi(row.work()));
	}

	private static void normalizeAssignmentBaselineCostRows(org.w3c.dom.Document document,
		org.w3c.dom.Element assignment, int slot, List<ExactCostRow> rows) throws IOException {
		normalizeAssignmentBaselineRows(document, assignment, slot, MpxImportState.assignmentBaselineCostType(slot),
			rows, ExactCostRow::start, ExactCostRow::finish, row -> serializeMspdiCurrency(row.cost()));
	}

	/**
	 * Replaces the timephased rows of one type inside an assignment baseline. Work and cost rows differ
	 * only in their MSPDI TimephasedData type code and in how the row value is formatted.
	 */
	/** Formats the Value element of one baseline row; may reject an unrepresentable value. */
	@FunctionalInterface
	private interface BaselineRowValue<R> {
		String format(R row) throws IOException;
	}

	private static <R> void normalizeAssignmentBaselineRows(org.w3c.dom.Document document,
		org.w3c.dom.Element assignment, int slot, int type, List<R> rows,
		java.util.function.ToLongFunction<R> start, java.util.function.ToLongFunction<R> finish,
		BaselineRowValue<R> value) throws IOException {
		org.w3c.dom.Element baseline = findBaseline(assignment, slot);
		if (baseline == null) {
			baseline = document.createElementNS(assignment.getNamespaceURI(), "Baseline");
			insertBaselineAtSchemaPosition(assignment, baseline, slot);
		}
		for (org.w3c.dom.Element existing : directChildren(baseline, "TimephasedData")) {
			if (Integer.toString(type).equals(childText(existing, "Type"))) baseline.removeChild(existing);
		}
		org.w3c.dom.Element number = childElement(baseline, "Number");
		if (number == null) {
			number = document.createElementNS(assignment.getNamespaceURI(), "Number");
			number.setTextContent(Integer.toString(slot));
			baseline.appendChild(number);
		} else if (!Integer.toString(slot).equals(number.getTextContent().trim())) {
			throw new IOException("MSPDI output assignment baseline number does not match its slot");
		}
		String assignmentUid = childText(assignment, "UID");
		if (assignmentUid == null) throw new IOException("MSPDI output assignment has no UID");
		for (R row : rows) {
			org.w3c.dom.Element timephased = document.createElementNS(assignment.getNamespaceURI(), "TimephasedData");
			appendTextElement(document, timephased, "Type", Integer.toString(type));
			appendTextElement(document, timephased, "UID", assignmentUid);
			appendTextElement(document, timephased, "Start", formatMspdiWallTime(start.applyAsLong(row)));
			appendTextElement(document, timephased, "Finish", formatMspdiWallTime(finish.applyAsLong(row)));
			appendTextElement(document, timephased, "Unit", "2");
			appendTextElement(document, timephased, "Value", value.format(row));
			baseline.insertBefore(timephased, number);
		}
	}

	/** TimephasedData is the last element of both Task and Resource in the schema. */
	private static void appendOwnerBaselinePeriods(org.w3c.dom.Document document, String namespace,
			String collection, String element, java.util.function.IntUnaryOperator workType,
			Map<String, List<ImportedBaselinePeriod>> periodsByUid) throws IOException {
		if (periodsByUid.isEmpty()) return;
		Set<String> written = new HashSet<>();
		for (org.w3c.dom.Element owners : directChildren(document.getDocumentElement(), collection)) {
			for (org.w3c.dom.Element owner : directChildren(owners, element)) {
				String uid = MspdiProjectBoundary.childText(owner, "UID", namespace);
				List<ImportedBaselinePeriod> periods = uid == null ? null : periodsByUid.get(uid);
				if (periods == null) continue;
				written.add(uid);
				for (ImportedBaselinePeriod period : periods) {
					org.w3c.dom.Element row = document.createElementNS(namespace, "TimephasedData");
					appendTextElement(document, row, "Type",
						Integer.toString(workType.applyAsInt(period.slot()) + (period.cost() ? 1 : 0)));
					appendTextElement(document, row, "UID", uid);
					appendTextElement(document, row, "Start", formatMspdiWallTime(period.start()));
					appendTextElement(document, row, "Finish", formatMspdiWallTime(period.finish()));
					if (period.unit() != null) appendTextElement(document, row, "Unit", period.unit().toString());
					appendTextElement(document, row, "Value", period.cost()
						? period.value().movePointRight(2).toPlainString()
						: durationMillisToMspdi(period.value().longValueExact()));
					owner.appendChild(row);
				}
			}
		}
		if (!written.equals(periodsByUid.keySet()))
			throw new IOException("MSPDI output omitted the owner of imported baseline rows");
	}

	static void appendTextElement(org.w3c.dom.Document document, org.w3c.dom.Element parent,
		String name, String value) {
		org.w3c.dom.Element element = document.createElementNS(parent.getNamespaceURI(), name);
		element.setTextContent(value);
		parent.appendChild(element);
	}

	static String formatMspdiWallTime(long millis) {
		return java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(
			java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), java.time.ZoneOffset.UTC));
	}

	private static long parseMspdiWallTime(String value) throws IOException {
		if (value == null) throw new IOException("MSPDI personal-contour work row is missing its interval");
		try {
			return MspdiProjectBoundary.parseWallTime(value);
		} catch (java.time.DateTimeException e) {
			throw new IOException("MSPDI personal-contour work row has an invalid interval", e);
		}
	}

	private static String durationMillisToMspdi(long millis) throws IOException {
		if (millis < 0L) throw new IOException("MSPDI work row has negative work");
		return com.microproject.exchange.normalize.ExternalDuration.formatMspdiMillis(millis);
	}

	static org.w3c.dom.Element childElement(org.w3c.dom.Element parent, String name) {
		for (org.w3c.dom.Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof org.w3c.dom.Element element
					&& isNamedElement(element, name, parent.getNamespaceURI())) return element;
		}
		return null;
	}

	private void preserveExplicitZeroBaselineWork(org.w3c.dom.Document document,
		org.w3c.dom.Element assignmentNode, int slot) throws IOException {
		org.w3c.dom.Element baseline = findBaseline(assignmentNode, slot);
		if (baseline == null) {
			baseline = document.createElementNS(assignmentNode.getNamespaceURI(), "Baseline");
			org.w3c.dom.Element number = document.createElementNS(assignmentNode.getNamespaceURI(), "Number");
			number.setTextContent(Integer.toString(slot));
			baseline.appendChild(number);
			insertBaselineAtSchemaPosition(assignmentNode, baseline, slot);
		}
		List<org.w3c.dom.Element> workNodes = directChildren(baseline, "Work");
		if (workNodes.size() > 1)
			throw new IOException("MSPDI output contains duplicate baseline Work fields");
		if (workNodes.isEmpty()) {
			org.w3c.dom.Element work = document.createElementNS(assignmentNode.getNamespaceURI(), "Work");
			work.setTextContent("PT0H0M0S");
			org.w3c.dom.Node followingField = firstBaselineFieldAfterWork(baseline);
			if (followingField == null) baseline.appendChild(work);
			else baseline.insertBefore(work, followingField);
		} else if (!isZeroDuration(workNodes.get(0).getTextContent())) {
			throw new IOException("MPXJ emitted a nonzero baseline Work value for a zero-work assignment");
		}
	}

	static String childText(org.w3c.dom.Element parent, String name) {
		return MspdiProjectBoundary.childText(parent, name, parent.getNamespaceURI());
	}

	private static org.w3c.dom.Element findBaseline(org.w3c.dom.Element assignment, int slot) throws IOException {
		org.w3c.dom.Element match = null;
		Set<Integer> seenSlots = new HashSet<>();
		int previousSlot = -1;
		for (org.w3c.dom.Node child = assignment.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (!(child instanceof org.w3c.dom.Element element) || !isNamedElement(element, "Baseline", assignment.getNamespaceURI()))
				continue;
			String number = MspdiProjectBoundary.childText(element, "Number", assignment.getNamespaceURI());
			int existingSlot;
			try {
				existingSlot = Integer.parseInt(number);
			} catch (RuntimeException e) {
				throw new IOException("MSPDI output contains an invalid assignment baseline number", e);
			}
			if (!seenSlots.add(Integer.valueOf(existingSlot)))
				throw new IOException("MSPDI output contains duplicate assignment baseline slots");
			if (existingSlot < previousSlot)
				throw new IOException("MSPDI output contains assignment baseline slots out of order");
			previousSlot = existingSlot;
			if (existingSlot == slot) match = element;
		}
		return match;
	}

	private static void insertBaselineAtSchemaPosition(org.w3c.dom.Element assignment,
			org.w3c.dom.Element baseline, int slot) throws IOException {
		// Microsoft MSPDI assignment XSD sequence: ExtendedAttribute*, Baseline*, then
		// local custom fields (f404000...). Keep new records in the Baseline group.
		org.w3c.dom.Node firstCustomField = null;
		org.w3c.dom.Node greaterSlotBaseline = null;
		for (org.w3c.dom.Node child = assignment.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (!(child instanceof org.w3c.dom.Element element)) continue;
			if (isNamedElement(element, "Baseline", assignment.getNamespaceURI())) {
				String number = MspdiProjectBoundary.childText(element, "Number", assignment.getNamespaceURI());
				try {
					if (number != null && Integer.parseInt(number) > slot) {
						greaterSlotBaseline = child;
						break;
					}
				} catch (NumberFormatException e) {
					throw new IOException("MSPDI output contains an invalid assignment baseline number", e);
				}
				continue;
			}
			if (isAssignmentCustomField(element)) {
				firstCustomField = child;
				break;
			}
		}
		org.w3c.dom.Node insertionPoint = greaterSlotBaseline == null ? firstCustomField : greaterSlotBaseline;
		if (insertionPoint == null) assignment.appendChild(baseline);
		else assignment.insertBefore(baseline, insertionPoint);
	}

	private static boolean isAssignmentCustomField(org.w3c.dom.Element element) {
		String name = element.getLocalName() == null ? element.getTagName() : element.getLocalName();
		if (name.length() != 7 || name.charAt(0) != 'f') return false;
		for (int index = 1; index < name.length(); index++) {
			char value = name.charAt(index);
			if (!((value >= '0' && value <= '9') || (value >= 'a' && value <= 'f')
					|| (value >= 'A' && value <= 'F'))) return false;
		}
		return true;
	}

	private static boolean isZeroDuration(String value) throws IOException {
		try {
			return javax.xml.datatype.DatatypeFactory.newInstance().newDuration(value).getSign() == 0;
		} catch (javax.xml.datatype.DatatypeConfigurationException | IllegalArgumentException e) {
			throw new IOException("MSPDI output contains an invalid baseline Work duration", e);
		}
	}

	private static List<org.w3c.dom.Element> directChildren(org.w3c.dom.Element parent, String name) {
		List<org.w3c.dom.Element> result = new ArrayList<>();
		for (org.w3c.dom.Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof org.w3c.dom.Element element && isNamedElement(element, name, parent.getNamespaceURI()))
				result.add(element);
		}
		return result;
	}

	private static org.w3c.dom.Node firstBaselineFieldAfterWork(org.w3c.dom.Element baseline) {
		String[] orderedFields = { "TimephasedData", "Number", "Start", "Finish", "Work", "Cost", "BCWS", "BCWP" };
		for (int index = 0; index < orderedFields.length; index++) {
			if (!"Work".equals(orderedFields[index])) continue;
			for (int later = index + 1; later < orderedFields.length; later++) {
				for (org.w3c.dom.Node child = baseline.getFirstChild(); child != null; child = child.getNextSibling()) {
					if (child instanceof org.w3c.dom.Element element
							&& isNamedElement(element, orderedFields[later], baseline.getNamespaceURI()))
						return child;
				}
			}
		}
		return null;
	}

	public JobRunnable getJob() {
		return job;
	}

	public void setJob(JobRunnable job) {
		this.job = job;
	}
	
	

}
