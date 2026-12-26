/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.io.File;
import java.util.HashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.preference.GlobalPreferences;
import com.microproject.session.CreateOptions;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.util.Environment;

/**
 * Creates documents: the New Project dialog, a master, a starter template, a resource pool and the
 * dialog-free route of the host start.
 */
final class NewDocumentCommands {
	private static final Logger logger = Logger.getLogger(NewDocumentCommands.class.getName());
	private static int projectSuffixCount = 1;

	private final GraphicManager manager;

	NewDocumentCommands(GraphicManager manager) {
		this.manager = manager;
	}

	boolean createWithDialog() {
		ProjectDialog.Form form=askForForm();
		if (form==null) return false;
		else return create(form);
	}

	/** Creates a local master shell for linked subprojects. */
	boolean createMasterWithDialog() {
		ProjectDialog.Form form = askForForm();
		if (form == null) return false;
		configureMasterProjectForm(form);
		return create(form);
	}

	static void configureMasterProjectForm(ProjectDialog.Form form) {
		if (form != null) form.setLocal(true);
	}

	boolean createWithoutDialog(HashMap<String, Object> opts) {
		ProjectDialog.Form form=defaultForm();
		if (form==null) return false;
		if (opts!=null){
			Consumer<Object> updateViewClosure=(Consumer<Object>)opts.get("updateViewClosure");
			if (updateViewClosure!=null) updateViewClosure.accept(form);
		}
		return create(form);
	}

	private ProjectDialog.Form askForForm() {
		manager.addHistory("doNewProjectDialog");
		manager.finishAnyOperations();
		String managerName = defaultManagerName();
		ProjectDialog projectDialog = ProjectDialog.getInstance(manager.getFrame(),null);
		if (!managerName.isEmpty())
			projectDialog.getForm().setManager(managerName);
		if (!projectDialog.doModal())
			return null; // if cancelled
		return projectDialog.getForm();
	}

	/** Resolves the initial name without saving any defaults to Options. */
	String defaultManagerName() {
		var user = Environment.getUser();
		// Embedded or plugin hosts without a user must keep the form blank.
		if (user == null) return "";
		GlobalPreferences current = manager.getPreferences(); // first File > New need not have opened Options
		String configuredName = current == null ? null : current.getConfiguredUserName();
		if (configuredName != null && !configuredName.isBlank()) return configuredName;
		String environmentName = user.getName();
		return environmentName == null ? "" : environmentName;
	}

	private ProjectDialog.Form defaultForm() {
		logger.fine("doNewProjectNoDialog1 begin");
		manager.addHistory("doNewProjectNoDialog");
		manager.finishAnyOperations();
		ProjectDialog.Form form=new ProjectDialog.Form();
		form.setName("Project"+(projectSuffixCount++));
		logger.fine("doNewProjectNoDialog1 end");
		return form;
	}

	private boolean create(ProjectDialog.Form form) {
		if (!manager.prepareDocumentSwitch(null)) return false;
		manager.showWaitCursor(true);
		ResourcePool resourcePool=form.getResourcePool();
		boolean local=form.isLocal();
		if (resourcePool!=null) resourcePool.setLocal(local);
		CreateOptions opt=new CreateOptions();
		opt.setResourcePool(form.getResourcePool());
		opt.setLocal(local);
		opt.setName(form.getName());
		opt.setCalendarDefaults(form.getCalendarDefaults());
		Project project = manager.projectFactory.createProject(opt);
		if (project == null) {
			manager.showWaitCursor(false);
			return false;
		}
		try {
			//createProject above might make a new resource pool, so make sur it is used when copying properties

			project.setManager(form.getManager());
			project.setName(form.getName());
			project.setNotes(form.getNotes());
			project.setForward(form.isForward());
			project.setGroup(form.getGroup());
			project.setDivision(form.getDivision());
			project.setProjectTypeKind(form.getProjectTypeKind());
			project.setProjectStatusKind(form.getProjectStatusKind());
			project.setExpenseKind(form.getExpenseKind());

			if (!form.isLocal()){
				project.setAccessControlPolicy(form.getAccessControlType());
				project.resetRoles(form.getAccessControlType()==0);
			}


			if (form.isLocal())
				project.setLocal(true);
			else project.setTemporaryLocal(true);
			if (form.isResourcePoolProject()) {
				project.setResourcePoolProject(true);
				project.getResourcePool().setMaster(true);
			}
			if (resourcePool != null) {
				for (Project poolProject : resourcePool.getProjects()) {
					if (poolProject != project && poolProject.getFileName() != null) {
						project.setSharedResourcePoolFile(poolProject.getFileName());
						project.setResourcePoolTakesPrecedence(true);
						break;
					}
				}
			}
			if (form.isForward())
				project.setStartDate(form.getStartDate());
			else
				project.setFinishDate(form.getStartDate());
			// copy any extra fields to the project
			project.getExtraFields().putAll(form.getExtra().getExtraFields());
		} catch (Exception propertyException) {
			logger.log(Level.WARNING, "Failed to populate project from form", propertyException);
		}
		manager.showWaitCursor(false);
		// ProjectFactory registers the project asynchronously.  Do not make the
		// visible document depend on that portfolio event: the event can arrive
		// after this command returns (or be ignored while a secondary shell is
		// being initialized).  addProjectFrame is idempotent and the later event
		// will reuse the same frame.
		manager.registerNewProjectFrame(project);

		return true;
	}

	void createFromTemplate(String templateId) {
		if (!manager.prepareDocumentSwitch(null)) return;
		Project project = manager.projectFactory.createProject();
		if (project == null) return;
		StarterProjectTemplate template = StarterProjectTemplate.forId(templateId);
		project.setName(template.name());
		long day = Math.round(project.getDurationDefaults().millisPerDay());
		NormalTask previous = null;
		for (String[] definition : template.tasks()) {
			if (definition == null || definition.length == 0) {
				// Malformed template row: skip instead of indexing past the array.
				continue;
			}
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(definition[0]);
			long durationDays = StarterProjectTemplate.templateTaskDurationDays(definition);
			task.getCurrentSchedule().setStart(project.getStart());
			task.setDuration(day * durationDays);
			if (durationDays == 0) task.setMarkTaskAsMilestone(true);
			if (previous != null) try { DependencyService.getInstance().newDependency(previous, task, DependencyType.Kind.FS, 0L, manager); } catch (Exception ignored) { }
			previous = task;
		}
		project.setDirty(true); project.recalculate();
		// Keep template creation on the same frame-registration path as the
		// interactive New Project command.  ProjectFactory registers the project
		// with Portfolio asynchronously, so relying on that notification here can
		// leave the newly created project without a visible document frame.
		manager.registerNewProjectFrame(project);
	}

	/** Creates the independent document that will become a saved shared resource pool. */
	void createResourcePool() {
		ProjectDialog.Form form = defaultForm();
		form.setName("Resource Pool " + projectSuffixCount++);
		form.setResourcePoolProject(true);
		create(form);
	}
}
