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
package com.microproject.ui.frame;
import java.awt.*;
import java.awt.desktop.*;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.WindowEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowStateListener;
import java.io.IOException;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.LookAndFeel;
import javax.swing.RootPaneContainer;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

import com.microproject.ui.menu.resource.MissingListenerException;
import com.microproject.ui.shell.MicroProjectShell;
import com.microproject.application.ProjectLoadWorkflow;
import com.microproject.application.ProjectArtifactLifecycleCoordinator;
import com.microproject.application.RecentProjectStore;
import com.microproject.collaboration.CollaborationUserIdentity;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.ui.dialog.AssignmentInformationDialog;
import com.microproject.ui.dialog.InformationDialog;
import com.microproject.ui.dialog.options.CalendarDialogBox;
import com.microproject.document.ObjectEvent;
import com.microproject.field.Field;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.node.Node;
import com.microproject.ui.frame.InformationSelectionResolver.InformationSelection;
import com.microproject.ui.frame.InformationSelectionResolver.InformationSelectionKind;
import com.microproject.ui.frame.InformationSelectionResolver.InformationTarget;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.NodeFilter;
import com.microproject.node.transform.filtering.ResourceInTeamFilter;
import com.microproject.job.JobQueue;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.ProjectMenuActionMap;
import com.microproject.model.assignment.Assignment;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.frame.workspace.FrameHolder;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.ui.frame.workspace.NamedFrame;
import com.microproject.ui.frame.workspace.NamedFrameEvent;
import com.microproject.ui.frame.workspace.NamedFrameListener;
import com.microproject.ui.theme.LafManager;
import com.microproject.ui.theme.LafManagerImpl;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.command.DependencyHistoryFeedback;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeListener;
import com.microproject.ui.view.views.ChartView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.PertView;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.ui.view.views.Searchable;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.preference.GlobalPreferences;
import com.microproject.session.LocalSession;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;
import com.microproject.undo.CommandInfo;
import com.microproject.undo.UndoController;
import com.microproject.util.Alert;
import com.microproject.util.Environment;
import com.microproject.util.FailureDetail;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ribbon.CommandId;


/**
 *
 */
public class GraphicManager implements  FrameHolder, NamedFrameListener, WindowStateListener,  SelectionNodeListener, ObjectEvent.Listener, ProjectMenuActionMap, MenuActionConstants, SavableToWorkspace {
	private static final Logger logger = Logger.getLogger(GraphicManager.class.getName());
	private static final String UI_DEBUG_PROPERTY = "microproject.ui.debug";
	private RibbonCommandResult lastRibbonCommandResult;
	private static final GraphicManagerRegistry MANAGER_REGISTRY = GraphicManagerRegistry.getInstance();
	final DocumentGeneration documentGeneration = new DocumentGeneration();
	private final DocumentOpenCommands documentOpen = new DocumentOpenCommands(this);
	final DocumentSaveCommands documentSave = new DocumentSaveCommands(this);
	final NewDocumentCommands newDocument = new NewDocumentCommands(this);
	final DocumentCloseCommands documentClose = new DocumentCloseCommands(this);
	final CollaborationCoordinator collaboration = new CollaborationCoordinator(this);
	final WelcomeDialogCoordinator welcomeDialog = new WelcomeDialogCoordinator(this);
	private final RibbonStateSynchronizer ribbonState = new RibbonStateSynchronizer(this);
	final ViewTransformCommands viewTransforms = new ViewTransformCommands(this);
	private final ViewCommandActions viewCommands = new ViewCommandActions(this);
	final RecentReports recentReports = new RecentReports(this);

	/** Returns a snapshot of projects currently open in this desktop window. */
	public List<Project> getOpenProjects() {
		List<DocumentFrame> openFrames = getOpenDocumentFrames();
		List<Project> projects = new ArrayList<>(openFrames.size());
		for (DocumentFrame frame : openFrames) {
			if (frame.getProject() != null)
				projects.add(frame.getProject());
		}
		return projects;
	}

	FrameManager frameManager;

	private MenuManager menuManager;
	MenuActionsMap actionsMap = null;

    private final AssignmentDialogCoordinator assignmentDialogCoordinator = new AssignmentDialogCoordinator();
	private final InformationDialogCoordinator informationDialogCoordinator = new InformationDialogCoordinator();
	/**
	 * The document whose window gets the focus back because a question closed, not because the user chose it. It
	 * counts until a window of a document gets the focus again.
	 */
	private DocumentFrame questionedDocument;
	/** True while the questions before a close or quit are open, in any window. Only the EDT uses it. */
	private static boolean askingBeforeClose;
	/** The last window that got the focus during questions about a close. */
	DocumentFrame focusedWhileAsking;
    private final ApplicationInfoDialogCoordinator applicationInfoDialogCoordinator = new ApplicationInfoDialogCoordinator();
	final ResourceMappingDialogCoordinator resourceMappingDialogCoordinator = new ResourceMappingDialogCoordinator();
	ProjectFactory projectFactory = null;
	final AutoRecoveryManager autoRecoveryManager;
	private final ProjectArtifactLifecycleCoordinator projectArtifactLifecycleCoordinator = new ProjectArtifactLifecycleCoordinator();
	final RecentProjectStore recentProjectStore = new RecentProjectStore();
	protected Container container;
	protected Frame frame;

    private static LafManager lafManager;
	public static boolean badLAF = false;
	private final ApplicationRestartCoordinator applicationRestartCoordinator = new ApplicationRestartCoordinator();
	protected JobQueue jobQueue=null;
	volatile boolean cleanedUp;

	/** The temporary workspace root, or null if using the default. */
	private final Path workspaceRoot;

	protected GlobalPreferences preferences=null;

	private ArrayList<CommandInfo> history=new ArrayList<>();

	/** determines the parent graphic manager for a component
	 *
	 * @param component
	 * @return
	 */
	public static GraphicManager getInstance(Component component){
		Component c = component;
		for (c = component; c != null; c = c.getParent()) {
			if (c instanceof FrameHolder)
				return ((FrameHolder)c).getGraphicManager();
		}
		return MANAGER_REGISTRY.getActiveManager(); // if none found, use last used one
	}
	public static GraphicManager getInstance(){
		return MANAGER_REGISTRY.getActiveManager();
	}

	public static Frame getFrameInstance(){
		GraphicManager manager = MANAGER_REGISTRY.getActiveManager();
		return manager == null ? null : manager.getFrame();
	}

	public static DocumentFrame getDocumentFrameInstance(){
		GraphicManager manager = MANAGER_REGISTRY.getActiveManager();
		return manager == null ? null : manager.getCurrentFrame();
	}

	void setMeAsLastGraphicManager() { // makes this the current graphic manager for job queue and dialogs
		MANAGER_REGISTRY.activate(this);
		if (jobQueue != null)
			SessionFactory.getInstance().setJobQueue(getJobQueue());

	}


	public static LinkedList<GraphicManager> getGraphicManagers() {
		return new LinkedList<>(MANAGER_REGISTRY.snapshot());
	}

	public GraphicManager(Container container) throws HeadlessException {
		this(container, null, null, null);
	}

	GraphicManager(Container container, java.nio.file.Path workspaceRoot,
			com.microproject.application.AutoRecoveryStore recoveryStore, java.util.prefs.Preferences recoveryPreferences) throws HeadlessException {
		this(container, workspaceRoot, recoveryStore, recoveryPreferences, null);
	}

	GraphicManager(Container container, AutoRecoveryManager retainedRecovery) throws HeadlessException {
		this(container, null, null, null, retainedRecovery);
	}

	private GraphicManager(Container container, java.nio.file.Path workspaceRoot,
			com.microproject.application.AutoRecoveryStore recoveryStore, java.util.prefs.Preferences recoveryPreferences,
			AutoRecoveryManager retainedRecovery) throws HeadlessException {
		if ((workspaceRoot == null || recoveryStore == null || recoveryPreferences == null)
				&& (workspaceRoot != null || recoveryStore != null || recoveryPreferences != null))
			throw new IllegalArgumentException("Test workspace, recovery store and preferences must be supplied together");
		this.workspaceRoot = workspaceRoot;
		AssignmentCalendarWarningPresenter.install();
		DependencyWarningPresenter.install();
		MANAGER_REGISTRY.register(this);
		container.addFocusListener(new FocusListener() {

			public void focusGained(FocusEvent e) {
				setMeAsLastGraphicManager();
			}

			public void focusLost(FocusEvent e) {
			}});

		projectFactory = ProjectFactory.getInstance();
		try {
			boolean opened = workspaceRoot == null
				? projectArtifactLifecycleCoordinator.openDefaultWorkspace(LocalSession.MPO_PROJECT_IMPORTER)
				: projectArtifactLifecycleCoordinator.ownWorkspace(LocalSession.MPO_PROJECT_IMPORTER,
					com.microproject.application.TemporaryWorkspace.open(workspaceRoot,
						com.microproject.application.TemporaryWorkspace.DEFAULT_RETENTION));
			if (!opened)
				logger.warning("No MPO project artifact lifecycle provider is registered");
		} catch (IOException exception) {
			if (workspaceRoot != null) throw new java.io.UncheckedIOException(exception);
			// MPOF falls back to the same platform default when the workspace cannot
			// be initialized; opening ordinary project files must remain available.
			logger.log(Level.WARNING, "Unable to initialize temporary workspace", exception);
		}
		autoRecoveryManager = retainedRecovery != null ? retainedRecovery
			: recoveryStore == null ? new AutoRecoveryManager(projectFactory, this)
			: new AutoRecoveryManager(projectFactory, this, recoveryStore, java.util.Objects.requireNonNull(recoveryPreferences));
		projectFactory.getPortfolio().addObjectListener(this);
		projectFactory.getPortfolio().addReplacementGuard(documentClose.replacementGuard);

		this.container=container;
		if (container instanceof Frame ownerFrame)
			frame=ownerFrame;
		if (container instanceof FrameHolder frameHolder)
			frameHolder.setGraphicManager(this);
		registerForMacOSXEvents();
	}
	// The frame manager disposes its views synchronously on the EDT during a rebuild.
	private boolean retainingProjectArtifactsDuringFrameCleanup;
	// New/Template has already passed Portfolio admission, but its queued registration may
	// still be pending when the visible document is captured for a warm shell rebuild.
	private final java.util.Set<Project> pendingNewFrames = java.util.Collections.synchronizedSet(
		java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
	private Map<Long, Project> restoringPendingNew = Map.of();

	public void cleanUp() {
		cleanUp(false, false);
	}

	/** Tears down the old UI while keeping its open Project instances and native artifacts. */
	void cleanUpForWorkspaceRebuild() {
		cleanUp(true, false);
	}

	/** The real desktop rebuild also passes its recovery lifetime to the replacement. */
	AutoRecoveryManager handoffRecoveryForWorkspaceRebuild() {
		autoRecoveryManager.pauseForWorkspaceRebuild(this);
		try {
			cleanUp(true, true);
			return autoRecoveryManager;
		} catch (RuntimeException | Error failure) {
			autoRecoveryManager.stop();
			throw failure;
		}
	}

	private void cleanUp(boolean rebuildingWorkspace, boolean retainingRecovery) {
		cleanedUp = true;
		if (rebuildingWorkspace) informationDialogCoordinator.dispose();
		documentOpen.close();
		// Discard any document-load completions already queued on the EDT before
		// tearing down the frame manager they would otherwise target.
		documentGeneration.advance();
		if (!retainingRecovery) autoRecoveryManager.stopForOwner(this);
		if (!rebuildingWorkspace && !projectArtifactLifecycleCoordinator.closeAll(LocalSession.MPO_PROJECT_IMPORTER))
			logger.warning("Unable to close MPO project artifacts: no lifecycle provider is registered");
		// This releases the old manager's workspace wrapper, not the extraction
		// sessions owned by live Projects. The replacement manager can still
		// resolve those same Projects and their existing files.
		projectArtifactLifecycleCoordinator.closeWorkspace();

//		On quitting, a sleep interrupted exception (below) is thrown by Substance. Without changing the source
//		java.lang.InterruptedException: sleep interrupted
//		at java.lang.Thread.sleep(Native Method)
//		at org.jvnet.substance.utils.FadeTracker$FadeTrackerThread.run(FadeTracker.java:210)
//		I have submitted a bug report: https://substance.dev.java.net/issues/show_bug.cgi?id=155 with a proposed fix

		projectFactory.getPortfolio().removeObjectListener(this);
		projectFactory.getPortfolio().removeReplacementGuard(documentClose.replacementGuard);
		if (frameManager != null) {
			retainingProjectArtifactsDuringFrameCleanup = rebuildingWorkspace;
			try {
				frameManager.cleanUp();
			} finally {
				retainingProjectArtifactsDuringFrameCleanup = false;
			}
		}
		// Portfolio events may already be queued on the EDT when a window closes.
		// Mark this manager inactive before they are delivered; objectChanged()
		// must never route a later project-open event into an emptied workspace.
		frameManager = null;
		pendingNewFrames.clear();
		MANAGER_REGISTRY.remove(this);
		viewCommands.stopFollowingViewBar();
		if (MANAGER_REGISTRY.isEmpty())
			getLafManager().clean();

		if (jobQueue != null)
			jobQueue.cancel();
		jobQueue = null;
	}

	public LafManager getLafManager(){
		if (lafManager==null)
			lafManager = new LafManagerImpl(() -> {
				GraphicManager active = GraphicManager.getInstance();
				return active == null ? null : active.getContainer();
			});
		return lafManager;
	}


    static String getTabIdForProject(Project project) {
    	if (project == null)
    		return null;
    	return "" + project.getUniqueId(); //see later //$NON-NLS-1$
    }

    void setTabNameAndTitle(DocumentFrame frame, Project project) {
    	frame.setTabNameAndTitle(project);
    }


    public void switchToProject(long projectId) {
    	Project project = ProjectFactory.getInstance().findFromId(projectId);
    	if (project == null)
    		return;
		DocumentFrame f = getFrameForProject(project);
    	if (f == null)
    		return;
    	setCurrentFrame(f);

    }
	public DocumentFrame getFrameForProject(Project project) {
		if (project == null || frameManager == null)
			return null;
		NamedFrame frame = frameManager.getFrame(getTabIdForProject(project));
		return frame instanceof DocumentFrame documentFrame && documentFrame.getProject() == project
			? documentFrame : null;
	}

	List<DocumentFrame> getOpenDocumentFrames() {
		if (frameManager == null)
			return List.of();
		return frameManager.getDocumentFrames();
	}
	/** Finds an already-open document by canonical file identity. */
	public DocumentFrame findFrameForProjectFile(String fileName) {
		if (frameManager == null)
			return null;
		return findFrameForProjectIdentity(OpenProjectFileIdentity.capture(fileName));
	}

	DocumentFrame findFrameForProjectIdentity(OpenProjectFileIdentity identity) {
		return frameManager == null ? null : frameManager.findFrameForProjectIdentity(identity);
	}

	/** Activates a linked subproject in its own document view without duplicating its model. */
	/** Linked subproject commands: every route ends in {@link LinkedSubprojectCommands}. */
	public boolean activateSubproject(SubProj reference) {
		return new LinkedSubprojectCommands(this).activate(reference);
	}

	public boolean removeLinkedSubproject(SubProj reference) {
		return new LinkedSubprojectCommands(this).remove(reference);
	}

	public boolean refreshLinkedSubproject(SubProj reference) {
		return new LinkedSubprojectCommands(this).refresh(reference);
	}

	public boolean refreshLinkedSubprojects() {
		return new LinkedSubprojectCommands(this).refreshAll();
	}

	public boolean locateLinkedSubproject(SubProj reference) {
		return new LinkedSubprojectCommands(this).locate(reference);
	}

	/** Factory seam for refresh recovery; production always uses the normal merge service. */
	protected ProjectMergeService projectMergeService() {
		return new ProjectMergeService();
	}

	/** The load status stays in the log; the user reads a plain reason for it. */
	static String loadFailureWarning(String key, ProjectMergeService.LoadStatus status, Throwable cause) {
		logger.log(Level.WARNING, "Linked or external project load failed ({0})", status);
		return FailureDetail.paragraphs(Messages.getString(key),
			Messages.getString("Message.externalLoadReason." + status.name()), externalLoadFailureDetail(cause));
	}

	static String externalLoadFailureDetail(Throwable cause) {
		return FailureDetail.of(cause);
	}

	/** The pane retains the draft; the manager supplies its dialog decision. */
	int chooseInformationDraft(Component owner) {
		String[] choices = { InformationPane.text("apply"), InformationPane.text("discard"), InformationPane.text("cancel") };
		return PopupDialogSupport.showOptionDialog(owner, InformationPane.text("prompt"), InformationPane.text("title"),
			JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, choices[2]);
	}

	/** The same decision for a dialog that a rebuild of the screens is about to close. */
	int chooseInformationDialogDraft(InformationDialog dialog) {
		String[] choices = { InformationPane.text("apply"), InformationPane.text("discard"), InformationPane.text("cancel") };
		dialog.toFront();
		return PopupDialogSupport.showOptionDialog(dialog, Messages.getString("InformationDialog.RebuildDraft"), dialog.getTitle(),
			JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, choices[2]);
	}

	/** Settles the information dialogs, which would otherwise outlive the screen they belong to (#3540). */
	boolean closeInformationDialogsBeforeRebuild() {
		return informationDialogCoordinator.closeBeforeRebuild(this::chooseInformationDialogDraft);
	}

	/** The form retains the draft; the manager supplies the decision to discard it when the form is hidden. */
	boolean confirmTaskFormDiscard(TaskFormView form) {
		return form.confirmDiscardOnClose();
	}

	/** The same decision when the document of the form is about to close, on its own or with the application. */
	boolean confirmTaskFormDiscardOnDocumentClose(TaskFormView form) {
		return form.confirmDiscardOnDocumentClose();
	}

	/** Resolve the departing document before changing ownership or publishing a new one. */
	boolean prepareDocumentSwitch(DocumentFrame target) {
		DocumentFrame current = getCurrentFrame();
		return current == null || current == target || current.finishInformationEdit();
	}

	/** Requests an existing document transition and reports whether it became active. */
	boolean activateDocument(DocumentFrame frame) {
		if (frame == null || !prepareDocumentSwitch(frame)) return false;
		setCurrentFrame(frame);
		return getCurrentFrame() == frame;
	}

	protected void setCurrentFrame(DocumentFrame frame){
		setCurrentFrame(frame, true);
	}

	void setCurrentFrame(DocumentFrame frame, boolean requestNativeFocus){
		if (frame instanceof DocumentFrame) {
			DocumentFrame previousFrame = getCurrentFrame();
			if (!prepareDocumentSwitch(frame)) {
				getFrameManager().activateFrame(previousFrame);
				// The other document's window can already have the desktop focus; activating the frame does not take it back.
				previousFrame.resumeInformationEdit();
				return;
			}
			if (previousFrame != frame)
				documentGeneration.advance();

			if (requestNativeFocus)
				getFrameManager().activateFrame(frame);
			else
				getFrameManager().activateFrameFromWindow(frame);
			// Native window focus callbacks can repeat while this document is already
			// selected. Keep the host's active/title state current, but avoid replaying
			// document-selection listeners and the expensive ribbon/menu/view refresh.
			if (!requestNativeFocus && previousFrame == frame) {
				setTitle(false);
				return;
			}
			if (previousFrame != null&&!Environment.isPlugin())
				previousFrame.refreshViewButtons(false); // disable buttons for old view
			DocumentSelectedEvent.fire(this,frame);
			informationDialogCoordinator.documentSelected(new DocumentSelectedEvent(this,frame));

			setTitle(false);
			frame.refreshViewButtons(true);
			frame.refreshSharedViewType();
			updateRibbonContext(frame.getRibbonContextViewId());

			if(!Environment.isPlugin()){
				setEnabledDocumentMenuActions(true);
				setButtonState(null,frame.getProject());
				// Ribbon construction can be deferred until the frame is laid out;
				// refresh once more after that registration point so the value is not
				// lost behind the bundle's static button text.
				SwingUtilities.invokeLater(this::refreshStatusDateControl);
			}
			if (frame.getProject() != null) {
				Project.activateCalendarOption(frame.getProject());
			} else {
				Project.activateCalendarOption(null);
			}
		}
	}

	void setTitle(boolean isSaving) {
		DocumentFrame dframe = getCurrentFrame();
		Project project = dframe == null ? null : dframe.getProject();
		String title = DocumentTitles.windowTitle(project, project == null ? null : project.getTitle(), isSaving);
		FrameManager frameManager = getFrameManager();
		if (dframe != null && frameManager != null && frameManager.setDocumentWindowTitle(dframe, title))
			return;
		Frame f=getFrame();
		if (f != null) f.setTitle(title);

	}
    /**
	 * Adds a new document frame and shows it
	 * @param project
	 * @return
	 */

	public DocumentFrame addProjectFrame(final Project project) {
		if (project == null) // in case of out of memory error
			return null;
		DocumentFrame existing = getFrameForProject(project);
		if (existing == null)
			existing = findFrameForProjectIdentity(project.getOpenedFileIdentity());
		if (existing != null) return existing; // Repeated portfolio publication must not activate a canceled background document.
		// An accepted async load may finish after another draft was started. On Cancel, register it in the background.
		boolean activate = prepareDocumentSwitch(null);
		String tabId = getTabIdForProject(project);
		final DocumentFrame frame = new DocumentFrame(this,project,tabId);
		if (frame == null) // in case of out memory error
			return null;
		getFrameManager().addFrame(frame, false); // registration is not ownership publication

		setTabNameAndTitle(frame,project);
		frame.setShowTitleBar(false);
		frame.addNamedFrameListener(this); // main frame listens to changes in selection

		project.addProjectListener(frame);


		if (activate) {
			setCurrentFrame(frame);
			showDocumentRibbon();
		}

		// A secondary MainRibbonFrame is created while addFrame() is running,
		// before the project is attached to the DocumentFrame.  Refresh all
		// native window titles after the frame is fully registered so the
		// secondary ribbon shell identifies the document it actually contains.
		getFrameManager().update();
		if (project.getFileName() != null) recentProjectStore.recordOpened(project.getFileName());

		DocumentFrame current = getCurrentFrame();
		getMenuManager().setActionEnabled(ACTION_OPEN_PROJECT,current==null || !current.isEditingResourcePool());
		getMenuManager().setActionEnabled(ACTION_RECENT_PROJECTS,current==null || !current.isEditingResourcePool());
		return frame;
	}

	String getCollaborationUserKey() {
		return CollaborationUserIdentity.currentUserKey();
	}

	void repaintProject(Project project) {
		DocumentFrame frame = getFrameForProject(project);
		if (frame != null) {
			frame.repaint();
		}
	}

	public void doWelcomeDialog() {
		welcomeDialog.showAtStartup();
	}

	/** Opens one selected recent path through the same workflow used by the File menu action. */
	public boolean openRecentProject(String fileName) {
		setMeAsLastGraphicManager();
		return loadLocalDocument(fileName, false);
	}

	/**
	 * Keeps startup and document-open dialogs above the normal ribbon. The File
	 * tab uses the same ribbon surface as every other tab.
	 */
	void showDocumentRibbon() {
		if (container instanceof MainRibbonFrame ribbonFrame) ribbonFrame.showProjectRibbon();
	}


	public boolean doNewProjectDialog() {
		return newDocument.createWithDialog();
	}

	/** Creates a local master shell for linked subprojects. */
	public boolean doNewMasterProjectDialog() {
		return newDocument.createMasterWithDialog();
	}

	public boolean doNewProjectNoDialog(HashMap<String, Object> opts) {
		return newDocument.createWithoutDialog(opts);
	}

	String determineNewProjectManagerName() {
		return newDocument.defaultManagerName();
	}

	protected void closeProject(Project project){
		documentClose.close(project);
	}

	/** Routes a secondary desktop window close request through normal project close handling. */
	public void closeDocumentWindow(DocumentFrame frame) {
		documentClose.closeWindow(frame);
	}

	void closeProjectFrame(Project project) {
		documentClose.removeFrame(project);
	}

	/** Registers a freshly created project without waiting for Portfolio's event. */
	void registerNewProjectFrame(Project project) {
		if (project == null) return;
		DocumentFrame frame = addProjectFrame(project);
		if (frame != null && frame.getProject() == project
				&& projectFactory.findFromId(project.getUniqueId()) != project)
			pendingNewFrames.add(project);
	}

	static boolean refuseExternalAttachment(Project project) {
		if (!ProjectLoadWorkflow.inspection().preventsAttachment(project)) return false;
		Alert.warn(Messages.getString("Message.externalAttachment"));
		return true;
	}

	/** Called by an independent project window when it receives desktop focus. */
	public void activateDocumentWindow(DocumentFrame frame) {
		// Between two questions the desktop gives the focus to a window that the user did not choose. The last question
		// takes the focus as well, so a window reports it again when that one closes.
		if (frame == null) return;
		if (askingBeforeClose) {
			focusedWhileAsking = frame;
			return;
		}
		DocumentFrame questioned = questionedDocument;
		questionedDocument = null;
		DocumentFrame current = getCurrentFrame();
		if (frame == questioned && current != null && current != frame && current.hasInformationDraft()) {
			// The desktop gave the focus back to this window because the question closed. Asking again would never end.
			current.resumeInformationEdit();
			return;
		}
		setCurrentFrame(frame, false);
		if (getCurrentFrame() != frame) questionedDocument = frame;
	}

	void doProjectInformationDialog() {
		if (!isDocumentActive())
			return;
		DocumentFrame frame = getCurrentFrame();
		Project project = frame.getProject();
		if (!beforeProjectInformationRoute(project))
			return;

		informationDialogCoordinator.showProject(getFrame(), frame, project);

	}

	/**
	 * Resolves one selected node before ending an active cell edit.  The caller
	 * receives an immutable model target, so ribbon focus changes and editor
	 * teardown cannot silently redirect the Information command.
	 */
	InformationSelection informationSelectionSnapshot() {
		if (!isDocumentActive() || getCurrentFrame() == null)
			return InformationSelection.empty(InformationSelectionKind.NONE);
		DocumentFrame frame = getCurrentFrame();
		return InformationSelectionResolver.snapshot(frame);
	}

	/** Execution-only wrapper; enablement calls the pure snapshot directly. */
	InformationTarget resolveInformationTarget(boolean allowProject,
			boolean allowTask, boolean allowResource) {
		InformationSelection selection = informationSelectionSnapshot();
		if (selection.kind() == InformationSelectionKind.MULTIPLE)
			Alert.warn(Messages.getString("Message.onlySelectOneElement"), getContainer()); //$NON-NLS-1$
		InformationTarget target = selection.targetFor(allowProject, allowTask, allowResource,
			taskType, resourceType);
		if (target != null)
			traceUi("information.selection snapshot kind=" + target.kind());
		return target;
	}

	InformationTarget resolveTaskInspectorTarget(InformationSelection selection, boolean taskMode) {
		return selection.targetFor(false, true, false, taskMode, false);
	}

	Task getTaskInspectorTarget(DocumentFrame frame) {
		BaseView activeTopView = frame == null ? null : frame.getActiveTopView();
		boolean frameTaskType = frame == getCurrentFrame() ? taskType
			: activeTopView != null && activeTopView.showsTasks();
		InformationTarget target = resolveTaskInspectorTarget(InformationSelectionResolver.snapshot(frame), frameTaskType);
		return target == null ? null : target.task();
	}

	/** Canonical Information command: target snapshot, edit teardown, route, view. */
	void executeInformation(InformationTarget target, boolean notes) {
		if (target == null)
			return;
		finishAnyOperations();
		switch (target.kind()) {
		case TASK:
			if (!beforeTaskInformationRoute(target.task(), notes, target.assignmentResourcesTab()))
				return;
			openTaskInformation(target.task(), notes, target.assignmentResourcesTab());
			break;
		case RESOURCE:
			if (!beforeResourceInformationRoute(target.resource(), notes))
				return;
			informationDialogCoordinator.showResource(getFrame(), getCurrentFrame(), target.resource(), notes);
			break;
		case PROJECT:
			doProjectInformationDialog();
			break;
		default:
			break;
		}
	}

	public void doInformationDialog(boolean notes) {
		executeInformation(resolveInformationTarget(true, true, true), notes);
	}

	public void doInformationDialog(Task task, boolean notes) {
		if (task == null)
			return;
		// A Gantt double-click supplies the exact clicked task. Keep that explicit
		// target even while focus/activation events are still settling.
		setMeAsLastGraphicManager();
		executeInformation(InformationTarget.task(task, false), notes);
	}

	/**
	 * Opens task details without acquiring an edit lock.  Task Information is also
	 * the inspection surface for read-only and collaboratively locked tasks; the
	 * dialog's fields already enforce their individual read-only state.  Editing
	 * commands acquire locks at the point where they change the model.
	 */
	private void openTaskInformation(Task task, boolean notes, boolean resourcesTab) {
		if (task != null && !showTaskInformationDialog(task, notes, resourcesTab))
			logger.warning("UI_BUTTON_FAILURE id=TaskInformation reason=dialog-not-visible taskId=" + task.getId());
	}

	/** Delegates task information dialog presentation to its lifecycle owner. */
	private boolean showTaskInformationDialog(Task task, boolean notes, boolean resourcesTab) {
		traceUi("task-information.dialog requested taskId=" + task.getId()
			+ " existingDialog=" + (informationDialogCoordinator.hasTaskDialog())
			+ " notes=" + notes + " resourcesTab=" + resourcesTab);
		boolean visible = informationDialogCoordinator.showTask(getFrame(), getCurrentFrame(), task, notes, resourcesTab);
		if (visible) {
			traceUi("task-information.dialog visible taskId=" + task.getId());
		}
		return visible;
	}

	/** Presents Task Information and reports whether its lifecycle owner made it visible. */
	protected boolean presentTaskInformationDialog(Task task, boolean notes, boolean resourcesTab) {
		return showTaskInformationDialog(task, notes, resourcesTab);
	}

	protected boolean beforeActionRoute(String actionId) {
		return false;
	}

	/**
	 * Canonical task-command route shared by menu, ribbon, popup and shortcuts.
	 * The frame owns the typed selection/precondition/mutation pipeline; this
	 * manager only records the semantic result for diagnostics and enablement.
	 */
	RibbonCommandResult dispatchTaskCommand(CommandId command) {
		Objects.requireNonNull(command, "command");
		if (getCurrentFrame() == null)
			return RibbonCommandResult.rejected(command.actionId(), "no-active-document");
		DocumentFrame frame = getCurrentFrame();
		List<Long> selectedTaskIds = frame.getSelectedTaskIds();
		RibbonCommandResult result = frame.routeTaskCommand(command);
		if (result.status() == RibbonCommandResult.Status.DISPATCHED && result.selectedTaskIds().isEmpty())
			return result.withSelectedTaskIds(selectedTaskIds);
		return result;
	}

	List<Long> selectedTaskIdsForActiveFrame() {
		DocumentFrame frame = getCurrentFrame();
		return frame == null ? List.of() : frame.getSelectedTaskIds();
	}

	void publishTaskCommandOutcome(Action action, RibbonCommandResult result) {
		if (result != null && getCurrentFrame() != null) {
			DocumentFrame frame = getCurrentFrame();
			result = result.withActiveView(frame.getTopViewId());
		}
		action.putValue(RibbonCommandResult.STATUS_ACTION_PROPERTY, result.status());
		action.putValue(RibbonCommandResult.REASON_ACTION_PROPERTY, result.reason());
		action.putValue(RibbonCommandResult.SELECTED_TASK_IDS_ACTION_PROPERTY, result.selectedTaskIds());
		action.putValue(RibbonCommandResult.AFFECTED_TASK_IDS_ACTION_PROPERTY, result.affectedTaskIds());
		action.putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY, result);
		action.putValue(RibbonCommandResult.ACTIVE_VIEW_ACTION_PROPERTY, result.activeViewId());
		recordRibbonCommandResult(result);
	}

	protected boolean beforeExternalRoute(String routeId) {
		return true;
	}

	/** Executes an external ribbon route and records its dispatch outcome. */
	protected final RibbonCommandResult executeExternalRibbonCommand(String commandId, Runnable command) {
		Objects.requireNonNull(command, "command");
		if (Boolean.getBoolean("microproject.session.traceQueueLifecycle")) {
			GraphicManager active = MANAGER_REGISTRY.getActiveManager();
			logger.warning("EXTERNAL_COMMAND_START id=" + commandId + " manager=" + diagnosticIdentity(this)
				+ " activeManager=" + diagnosticIdentity(active) + " cleanedUp=" + cleanedUp
				+ " managerQueue=" + diagnosticIdentity(jobQueue) + " factoryQueue="
				+ diagnosticIdentity(SessionFactory.getInstance().getJobQueue()) + " sessionQueue="
				+ diagnosticIdentity(SessionFactory.getInstance().getLocalSession().getJobQueue()));
		}
		if (cleanedUp) {
			RibbonCommandResult result = RibbonCommandResult.rejected(commandId, "manager-closed");
			recordRibbonCommandResult(result);
			logger.fine("Ignoring external command for a closed GraphicManager: " + commandId);
			return result;
		}
		if (!beforeExternalRoute(commandId)) {
			RibbonCommandResult result = RibbonCommandResult.rejected(commandId, "route-rejected");
			recordRibbonCommandResult(result);
			return result;
		}
		try {
			command.run();
			// Several File routes schedule work or show a modal dialog.  Returning
			// from the listener only proves dispatch, not that a project was created,
			// loaded, saved, or rendered; callers must record those semantic outcomes
			// at their completion boundary.
			RibbonCommandResult result = RibbonCommandResult.dispatched(commandId);
			recordRibbonCommandResult(result);
			return result;
		} catch (RuntimeException | Error failure) {
			RibbonCommandResult result = RibbonCommandResult.failed(commandId, failure);
			recordRibbonCommandResult(result);
			logger.log(Level.WARNING, "UI_COMMAND_FAILURE id=" + commandId + " reason=" + result.reason(), failure);
			throw failure;
		}
	}

	private static String diagnosticIdentity(Object value) {
		return value == null ? "null" : value.getClass().getSimpleName() + "@"
			+ Integer.toHexString(System.identityHashCode(value));
	}

	public RibbonCommandResult getLastRibbonCommandResult() {
		return lastRibbonCommandResult;
	}

	/** Records a semantic outcome for a user gesture that has no Swing Action route. */
	public RibbonCommandResult recordUserCommandOutcome(RibbonCommandResult result) {
		Objects.requireNonNull(result, "result");
		DocumentFrame frame = getCurrentFrame();
		if (frame != null)
			result = result.withActiveView(frame.getTopViewId());
		recordRibbonCommandResult(result);
		return result;
	}

	private void recordRibbonCommandResult(RibbonCommandResult result) {
		lastRibbonCommandResult = result;
		logger.fine("UI_COMMAND_RESULT id=" + result.commandId() + " status=" + result.status()
			+ (result.reason().isEmpty() ? "" : " reason=" + result.reason())
			+ " selectedTaskIds=" + result.selectedTaskIds()
			+ " affectedTaskIds=" + result.affectedTaskIds()
			+ " activeView=" + result.activeViewId());
	}

	protected boolean beforeViewSwitchRoute(String viewId) {
		return true;
	}

	protected boolean beforeChooserRoute(String chooserId) {
		return true;
	}

	protected boolean beforeFindRoute(Searchable searchable, Field field) {
		return true;
	}

	protected boolean beforeToggleRoute(String actionId) {
		return true;
	}

	protected boolean beforeProjectInformationRoute(Project project) {
		return true;
	}

	protected boolean beforeProjectsDialogRoute(Project project) {
		return true;
	}

	protected boolean beforeTaskInformationRoute(Task task, boolean notes, boolean resourcesTab) {
		return true;
	}

	protected boolean beforeResourceInformationRoute(Resource resource, boolean notes) {
		return true;
	}

	protected boolean beforeAssignResourcesRoute(DocumentFrame documentFrame) {
		return true;
	}

	protected boolean beforeTimesheetRoute(DocumentFrame documentFrame) {
		return true;
	}

	protected boolean beforeChangeWorkingTimeRoute(Project project, boolean restrict) {
		return true;
	}

	protected boolean beforeCalendarOptionsRoute() {
		return true;
	}

	protected boolean beforeUpdateTasksRoute(DocumentFrame documentFrame) {
		return true;
	}

	protected boolean beforeUpdateProjectRoute(DocumentFrame documentFrame) {
		return true;
	}

	protected boolean beforeMoveProjectRoute(DocumentFrame documentFrame) {
		return true;
	}

	protected boolean beforeSaveBaselineRoute(DocumentFrame documentFrame) {
		return true;
	}

	protected boolean beforeClearBaselineRoute(DocumentFrame documentFrame) {
		return true;
	}


	public Action getAction(String key) throws MissingListenerException {
		if (actionsMap == null)
			addHandlers();

		return actionsMap.requireAction(key, "mainFrame", getClass().getName()); //$NON-NLS-1$
	}

	public String getStringFromAction(Action action) throws MissingListenerException {
		return actionsMap.getStringFromAction(action);
	}

	public void addHandlers() {
		if (menuManager == null)
			menuManager = MenuManager.getInstance(this);
		actionsMap = new MenuActionsMap(menuManager);
		menuManager.setRibbonDropDownSource(new RibbonDropDownLists(this));

		new FileCommandActions(this).register();
		new ApplicationCommandActions(this).register();
		new ProjectCommandActions(this).register();
		new LinkedProjectCommandActions(this).register();
		new CriticalChainCommandActions(this).register();
		new InformationCommandActions(this).register();
		new TaskCommandActions(this).register();
		new EditCommandActions(this).register();
		viewCommands.register();
		viewTransforms.register();
		new TimescaleCommands(this).register();
		new ChartStyleCommands(this).register();
		recentReports.register();
		new ViewFormatCommands(this).register();
	}

	/** Selection routing must tolerate a cleared table selection. */
	static boolean isEmptySelection(List<?> nodes) {
		return nodes == null || nodes.isEmpty();
	}

	/** Presents the assignment dialog and reports whether it actually opened. */
	protected boolean presentAssignmentInformationDialog(Assignment assignment) {
		AtomicBoolean opened = new AtomicBoolean();
		AssignmentInformationDialog dialog = new AssignmentInformationDialog(getFrame(), assignment);
		dialog.addWindowListener(new WindowAdapter() {
			@Override public void windowOpened(WindowEvent event) { opened.set(true); }
		});
		dialog.doModal();
		return dialog.isShowing() || opened.get();
	}

	/** Task context menu: opens the Task Inspector on the clicked task. */
	public void fixTaskInInspector(Task task) {
		DocumentFrame frame = getCurrentFrame();
		if (frame != null && task != null) frame.fixTaskInInspector(task);
	}

	/** Task context menu: undoably sets Ignore Warnings on the clicked task. */
	public void ignoreTaskProblems(Task task) {
		DocumentFrame frame = getCurrentFrame();
		if (frame != null && task != null) frame.setIgnoreWarnings(List.of(task), true);
	}

	void syncTaskDiagnosticToggles() {
		GlobalPreferences prefs = getPreferences();
		getMenuManager().setActionSelected(ACTION_SHOW_TASK_WARNINGS, prefs.isShowTaskWarnings());
		getMenuManager().setActionSelected(ACTION_SHOW_TASK_SUGGESTIONS, prefs.isShowTaskSuggestions());
	}

	public void setTaskModeAutomatic(Task task) {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || task == null || frame.getActiveSpreadSheet() == null) return;
		List<Node> selected = frame.getSelectedTaskNodes(true, false);
		if (selected.size() != 1 || selected.get(0).getImpl() != task) return;
		publishTaskCommandOutcome(getMenuManager().getActionFromId(ACTION_TASK_MODE_AUTOMATIC),
			dispatchTaskCommand(CommandId.TASK_MODE_AUTOMATIC));
	}

	public boolean canSetTaskModeAutomatic(Task task) {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || task == null || frame.getActiveSpreadSheet() == null || task.isReadOnly()) return false;
		List<Node> selected = frame.getSelectedTaskNodes(true, false);
		Action action = getMenuManager().getActionFromId(ACTION_TASK_MODE_AUTOMATIC);
		return selected.size() == 1 && selected.get(0).getImpl() == task && action != null && action.isEnabled();
	}

	// Document actions
	SpreadSheet currentSearchSheet() {
		DocumentFrame frame = getCurrentFrame();
		return frame != null && frame.isActive() ? frame.getActiveSpreadSheet() : null;
	}

	void refreshSearchActions(DocumentFrame owner) {
		if (owner == null || owner != getCurrentFrame() || Environment.isPlugin())
			return;
		assignmentDialogCoordinator.taskSheetChanged(owner);
		boolean searchable = currentSearchSheet() != null;
		getMenuManager().setActionEnabled(ACTION_FIND, searchable);
		getMenuManager().setActionEnabled(ACTION_GOTO, searchable);
		getMenuManager().setActionEnabled("ReplaceAction", searchable && isDocumentWritable());
	}

	void recalculateProject(Project project) {
		if (project != null)
			project.recalculate();
	}


	public void doUndoRedo(boolean isUndo) {
		replayHistoryStep(getCurrentFrame(), isUndo);
	}

	boolean replayHistoryStep(DocumentFrame frame, boolean isUndo) {
		if (frame == null || frame != getCurrentFrame() || frame.rejectRetiredHistory()) return false;
		UndoController undoController = frame.getUndoController();
		var guard = undoController == null ? null
			: com.microproject.undo.EditSupport.userReplayGuard(undoController.nextEdit(isUndo));
		if (guard != null) {
			String notice = Messages.getString(guard.refusalMessageKey());
			if (!guard.permitsReplay(isUndo)) {
				frame.statusBar.setMessage(notice);
				return false;
			}
			frame.statusBar.clearMessageIfEquals(notice);
		}
		Object[] args=null;
		if (undoController!=null){
			if (isUndo){
	            String name=undoController.getUndoName();
	            if (name!=null) args=new Object[]{true,name};
			}else{
	            String name=undoController.getRedoName();
	            if (name!=null) args=new Object[]{false,name};
			}
		}
		if (args==null) args=new Object[]{isUndo};
		addHistory("doUndoRedo",args);
		return DependencyHistoryFeedback.replay(undoController, isUndo, () -> frame.doUndoRedo(isUndo),
			frame.statusBar.historyFeedbackLabel()) != DependencyHistoryFeedback.Result.REFUSED;
	}

	/** Typed view-to-context contract; unsupported contexts remain absent rather than fake-enabled. */
	static record ContextualRibbonDescriptor(String viewId, String tabId, String titleKey, boolean implemented) { }

	static ContextualRibbonDescriptor contextualRibbonDescriptor(String topViewId) {
		if (ACTION_GANTT.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "FormatRibbonTask", "GanttChartFormat.contextualTitle", true);
		if (ACTION_TRACKING_GANTT.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "FormatRibbonTask", "TrackingGanttFormat.contextualTitle", true);
		if (ACTION_TASK_SHEET.equals(topViewId) || ACTION_CCPM_MANAGEMENT.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "TaskSheetFormatRibbonTask", "TaskSheetFormat.contextualTitle", true);
		if (ACTION_NETWORK.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "NetworkFormatRibbonTask", "NetworkFormat.contextualTitle", true);
		if (ACTION_CALENDAR_VIEW.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "CalendarFormatRibbonTask", "CalendarFormat.contextualTitle", true);
		if (ACTION_TIMELINE.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "TimelineFormatRibbonTask", "TimelineFormat.contextualTitle", true);
		if (ACTION_DELEGATE_TASKS.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "TeamPlannerFormatRibbonTask", "TeamPlannerFormat.contextualTitle", true);
		if (ACTION_TASK_USAGE_DETAIL.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "TaskUsageFormatRibbonTask", "TaskUsageFormat.contextualTitle", true);
		if (ACTION_RESOURCES.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "ResourceSheetFormatRibbonTask", "ResourceSheetFormat.contextualTitle", true);
		if (ACTION_RESOURCE_USAGE_DETAIL.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "ResourceUsageFormatRibbonTask", "ResourceUsageFormat.contextualTitle", true);
		if (ACTION_HISTOGRAM.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "ResourceGraphFormatRibbonTask", "ResourceGraphFormat.contextualTitle", true);
		if (ACTION_TASK_FORM.equals(topViewId) || ACTION_TASK_DETAILS_FORM.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "TaskFormFormatRibbonTask", "TaskFormFormat.contextualTitle", true);

		if (ACTION_REPORT_CHART_DESIGN.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "ReportChartDesignRibbonTask", "ReportChartDesign.contextualTitle", true);
		if (ACTION_REPORT_TABLE_DESIGN.equals(topViewId))
			return new ContextualRibbonDescriptor(topViewId, "ReportTableDesignRibbonTask", "ReportTableDesign.contextualTitle", true);
		return new ContextualRibbonDescriptor(topViewId == null ? "" : topViewId, "", "", false);
	}

	/** Keeps the Format tab contextual, matching the active Project view. */
	void updateRibbonContext(String topViewId) {
		if (!(container instanceof MainRibbonFrame ribbonFrame)) return;
		ContextualRibbonDescriptor descriptor = contextualRibbonDescriptor(topViewId);
		ribbonFrame.setVisibleContextualRibbonTabs(descriptor.implemented()
			? List.of(descriptor.tabId()) : List.of());
		ribbonFrame.setContextualRibbonTabTitles(descriptor.implemented()
			? Map.of(descriptor.tabId(), getMenuManager().getString(descriptor.titleKey())) : Map.of());
		syncGanttViewRibbonState();
	}

	/** The view whose contextual tab applies: the Resource Graph while its lower pane is active, else the top view. */
	public String getRibbonContextViewId() {
		if (getCurrentFrame() == null)
			return ACTION_GANTT;
		return getCurrentFrame().getRibbonContextViewId();
	}

	com.microproject.ui.report.ReportView getActiveNamedChartReport() {
		DocumentFrame frame = getCurrentFrame();
		return frame != null && ACTION_REPORT_CHART_DESIGN.equals(frame.getRibbonContextViewId())
			&& frame.getActiveTopView() instanceof com.microproject.ui.report.ReportView report && report.hasSelectedNamedChart() ? report : null;
	}

	com.microproject.ui.report.ReportView getActiveNamedTableReport() {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || frame.getProject() == null
				|| !ACTION_REPORT_TABLE_DESIGN.equals(frame.getRibbonContextViewId())) return null;
		return frame.getActiveTopView() instanceof com.microproject.ui.report.ReportView report
			&& report.hasSelectedNamedTable() ? report : null;
	}

	/** The Resource Graph while it is the active pane of the current document, otherwise null. */
	ChartView getActiveResourceGraphView() {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || frame.getProject() == null)
			return null;
		return frame.getActiveResourceGraphView();
	}

	String formatText(String key) {
		return getMenuManager().getString(key);
	}

	/** Presentation boundary; only an explicit OK applies the live panel. */
	boolean confirmNetworkFormatOptions(NetworkCalendarFormatDialogs.OptionPanel panel, String titleKey) {
		return !GraphicsEnvironment.isHeadless() && PopupDialogSupport.showConfirmDialog(getFrame(), panel, formatText(titleKey),
			JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION) == JOptionPane.OK_OPTION;
	}
	boolean canStartSplitOnActiveGantt() {
		GanttView ganttView = getActiveGanttView();
		return ganttView != null && ganttView.getGantt() != null
			&& ganttView.getGantt().getInteractor().canStartSplitMode();
	}

	static final String RIBBON_FONT_NAME_ID = "RibbonFontName";
	static final String RIBBON_FONT_SIZE_ID = "RibbonFontSize";

	/** Re-reads the filter and group labels of the ribbon from the active view. */
	void refreshNamedFilterRibbon() {
		viewTransforms.refreshList(ViewTransformCommands.RIBBON_FILTER_ID);
	}


	public void closeApplication(){
		addHistory("closeApplication");
		performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null);
	}

	public void initLayout() {
		getFrameManager().getWorkspace().setLayout(new BorderLayout());
	}
	public void initProject(){
		//projects loaded in doStartupAction
		if (getCurrentFrame() != null)
			getCurrentFrame().activateView(ACTION_GANTT);

	}

	void setEnabledDocumentMenuActions(boolean enable) {
		if (Environment.isPlugin()) return;
       actionsMap.setEnabledDocumentMenuActions(enable);
		assignmentDialogCoordinator.taskSheetChanged(getCurrentFrame());
        if (getCurrentFrame() != null && getCurrentFrame().getFilterToolBarManager() != null) {
        	getCurrentFrame().getFilterToolBarManager().setEnabled(enable);
        }
		syncGanttViewRibbonState();
	}

	protected boolean loadLocalDocument(String fileName,boolean merge){
		return documentOpen.load(fileName, merge, null);
	}

	boolean loadLocalDocument(String fileName, boolean merge, Consumer<Object> afterLoad,
			boolean completionMayFollowFrameSwitch, OpenProjectFileIdentity requestedIdentity) {
		return documentOpen.load(fileName, merge, afterLoad, completionMayFollowFrameSwitch, requestedIdentity);
	}

	public void openLocalProject(){
		documentOpen.chooseAndOpen();
	}

	/** Used by launcher arguments and drag-and-drop. */
	void openLocalProjectsSequentially(String[] fileNames) {
		documentOpen.openSequentially(fileNames);
	}

	boolean hasDesktopOpenRequests() {
		return documentOpen.hasReceivedRequests();
	}

	protected void saveLocalDocument(String fileName,final boolean saveAs){
		documentSave.saveTo(fileName, saveAs);
	}

	/** Shows the local save chooser and forces the master portable format. */
	public boolean saveMasterAsMpo() {
		return documentSave.saveMasterAsMpo();
	}

	/** A torn-down frame may be immediately rebuilt for the same still-open model. */
	void closeProjectArtifactsFromFrameCleanup(Project project) {
		if (!retainingProjectArtifactsDuringFrameCleanup) closeProjectArtifacts(project);
	}

	void closeProjectArtifacts(Project project) {
		if (project == null) return;
		projectFactory.afterAcceptedCloseTransportCleanup(project, () -> {
			if (!projectArtifactLifecycleCoordinator.close(LocalSession.MPO_PROJECT_IMPORTER, project))
				logger.warning("Unable to close MPO project artifacts: no lifecycle provider is registered");
		});
	}

	SubProj selectedSubprojectReference() {
		DocumentFrame frame = getCurrentFrame();
		return frame != null && frame.getSelectedImpl() instanceof SubProj reference ? reference : null;
	}

	public boolean saveLocalProject(boolean saveAs){
		return saveLocalProject(saveAs, null);
	}

	boolean saveLocalProject(boolean saveAs, Path initialFolder){
		return documentSave.save(saveAs, initialFolder);
	}

	/** A Backstage folder choice arrives as an absolute directory command value. */
	public static Path saveAsFolderFromCommand(String value) {
		if (value == null || value.isBlank()) return null;
		try {
			Path candidate = Path.of(value);
			if (!candidate.isAbsolute() || !java.nio.file.Files.isDirectory(candidate)) return null;
			return candidate.toAbsolutePath().normalize();
		} catch (RuntimeException invalidPath) {
			return null;
		}
	}

	/** Keeps the default MPO file name while pointing the existing chooser at the picked folder. */
	public static String saveAsInFolder(String suggested, Path folder) {
		if (suggested == null || suggested.isBlank() || folder == null) return suggested;
		try {
			Path name = Path.of(suggested).getFileName();
			return name == null ? suggested : folder.resolve(name).toString();
		} catch (RuntimeException invalidPath) {
			return suggested;
		}
	}

	static final String RIBBON_TIMESCALE_ID = "RibbonTimescaleGallery";
	static final String RIBBON_LOWER_VIEW_PICKER_ID = "RibbonDetailsViewPicker";
	static final String RIBBON_RECENT_REPORTS_ID = "RibbonReportRecent";

	List<DocumentFrame> openDocumentFrames() {
		return getFrameManager() == null ? List.of() : getFrameManager().getDocumentFrames();
	}


    public void showAboutDialog() {
		applicationInfoDialogCoordinator.showAbout(getFrame());
    }

    public void showHelpDialog(/*DocumentFrame documentFrame*/) {
		applicationInfoDialogCoordinator.showHelp(getFrame());
    }


/**
 * Show or focus the assignment dialog.  If showing, initilize to project
 * @param project
 */
    public void showAssignmentDialog(DocumentFrame documentFrame) {
		if (getCurrentFrame()==null||!getCurrentFrame().isActive())
			return;
		assignmentDialogCoordinator.show(documentFrame);
    }


	void doCalendarOptionsDialog() {
		finishAnyOperations();
		DocumentFrame frame = getCurrentFrame();
		editCalendarOptions(getFrame(), frame == null ? null : frame.getProject());
	}

	/** Resolves the original document once, even if the active document changes during the modal. */
	public void editCalendarOptions(Frame dialogOwner, Project project) {
		FrameManager owner = frameManager;
		DocumentFrame document = getFrameForProject(project);
		CalendarDialogBox.editForProject(dialogOwner, project, () -> {
			if (cleanedUp || owner == null || owner != frameManager || !owner.isActive()) return false;
			if (project == null) return getCurrentFrame() == null;
			if (document == null || getFrameForProject(project) != document) return false;
			if (!project.isReadOnly() && !getProjectFactory().hasPendingClose(project)) return true;
			document.statusBar.setMessage(Messages.getString("CalendarDialogBox.ProjectNotEditable"));
			return false;
		});
	}

	/** The active top view when the shared sheet Format commands apply to it (a spreadsheet-based view), else null. */
	BaseView getActiveSheetView() {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || frame.getProject() == null)
			return null;
		String topViewId = frame.getTopViewId();
		if (!(ACTION_GANTT.equals(topViewId) || ACTION_TRACKING_GANTT.equals(topViewId) || ACTION_TASK_SHEET.equals(topViewId)
				|| ACTION_CCPM_MANAGEMENT.equals(topViewId)
				|| ACTION_TASK_USAGE_DETAIL.equals(topViewId) || ACTION_RESOURCE_USAGE_DETAIL.equals(topViewId)
				|| ACTION_RESOURCES.equals(topViewId)))
			return null;
		BaseView view = frame.getActiveTopView();
		return view != null && view.getSpreadSheet() != null ? view : null;
	}

	/** The active Network Diagram view, else null. */
	PertView getActiveNetworkView() {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || frame.getProject() == null || !ACTION_NETWORK.equals(frame.getTopViewId()))
			return null;
		return frame.getActiveTopView() instanceof PertView view ? view : null;
	}

	/** The active embedded Calendar view's dialog, else null. */
	com.microproject.ui.dialog.CalendarViewDialogBox getActiveCalendarDialog() {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || frame.getProject() == null || !ACTION_CALENDAR_VIEW.equals(frame.getTopViewId()))
			return null;
		if (!(frame.getActiveTopView() instanceof javax.swing.JComponent view))
			return null;
		for (java.awt.Component child : view.getComponents())
			if (child instanceof javax.swing.JComponent component
					&& component.getClientProperty(com.microproject.ui.dialog.CalendarViewDialogBox.DIALOG_PROPERTY) instanceof com.microproject.ui.dialog.CalendarViewDialogBox dialog)
				return dialog;
		return null;
	}

	/** The active embedded Timeline view's dialog, else null. */
	com.microproject.ui.dialog.TimelineDialogBox getActiveTimelineDialog() {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || frame.getProject() == null || !ACTION_TIMELINE.equals(frame.getRibbonContextViewId()))
			return null;
		return frame.getEmbeddedTimelineDialog();
	}

	/** The active embedded Team Planner view's dialog, else null. */
	com.microproject.ui.dialog.TeamPlannerDialogBox getActiveTeamPlannerDialog() {
		DocumentFrame frame = getCurrentFrame();
		if (frame == null || frame.getProject() == null || !ACTION_DELEGATE_TASKS.equals(frame.getTopViewId()))
			return null;
		return frame.getEmbeddedTeamPlannerDialog();
	}

	/** The view whose summary rows/boxes the Summary Tasks command toggles: a sheet view or the Network Diagram. */
	BaseView getActiveSummaryTasksView() {
		BaseView sheet = getActiveSheetView();
		return sheet != null ? sheet : getActiveNetworkView();
	}

	UsageDetailView getActiveUsageView() {
		return getActiveSheetView() instanceof UsageDetailView view ? view : null;
	}

	GanttView getActiveGanttView() {
		if (!isActiveGanttView() || getCurrentFrame() == null)
			return null;
		return getCurrentFrame().getGanttView();
	}

	/** The chart popup and the ribbon dialog share the edit in {@link ProgressLineCommands}. */
	public boolean canChangeProgressLineVisibility(Gantt chart) {
		return new ProgressLineCommands(this).canChangeVisibility(chart);
	}

	public boolean setProgressLineVisibility(Gantt chart, boolean visible) {
		return new ProgressLineCommands(this).setVisibility(chart, visible);
	}

	boolean applyProgressLineSettings(Project project, GanttView ganttView,
		ProgressLineSettings requested, boolean postUndo) {
		return new ProgressLineCommands(this).apply(project, ganttView, requested, postUndo);
	}


	public DocumentFrame getCurrentFrame() {
		FrameManager manager = getFrameManager();
		if (manager == null)
			return null;
		NamedFrame activeFrame = manager.getActiveFrame();
		return activeFrame instanceof DocumentFrame documentFrame ? documentFrame : null;
	}

	public Frame getFrame(){
		return frame;
	}

	public Container getContainer() {
		return container;
	}

	public JobQueue getJobQueue(){
		if (jobQueue==null){
			jobQueue=new JobQueue("GraphicManager",false); //$NON-NLS-1$
		}
		return jobQueue;
	}


	public boolean isDocumentActive() {
		return getCurrentFrame() != null && getCurrentFrame().isActive();
	}
	public boolean isDocumentWritable() {
		// A document frame can remain active for one EDT turn while its project is
		// being detached during cleanup.  A detached frame is never writable; do
		// not let deferred Undo/Redo button refreshes turn that normal lifecycle
		// state into an EDT exception.
		return getCurrentFrame() != null && getCurrentFrame().isActive()
				&& getCurrentFrame().getProject() != null && !getCurrentFrame().getProject().isReadOnly();
	}


	public void namedFrameActivated(NamedFrameEvent evt) {
		NamedFrame frame = evt.getNamedFrame();
		if (frame instanceof DocumentFrame){
			DocumentFrame df=(DocumentFrame)frame;
			setCurrentFrame(df);

		}
	}
	public void namedFrameShown(NamedFrameEvent arg0) {
	}
	public void namedFrameTabShown(NamedFrameEvent evt) {
		NamedFrame frame = evt.getNamedFrame();
		if (frame instanceof DocumentFrame){
			DocumentFrame df=(DocumentFrame)frame;
			setCurrentFrame(df);

		}
	}
	public void windowActivated(WindowEvent arg0) {
	}
	public void windowClosed(WindowEvent evt) {
		assignmentDialogCoordinator.windowClosed(evt.getWindow());
	}

	public void windowClosing(WindowEvent arg0) {
	}

	public void windowDeactivated(WindowEvent arg0) {
	}

	public void windowDeiconified(WindowEvent arg0) {
	}

	public void windowIconified(WindowEvent arg0) {
	}

	public void windowStateChanged(WindowEvent arg0) {
	}

	protected boolean resourceType=false;
	protected boolean taskType=false;
	public void setTaskInformation(boolean taskType,boolean resourceType){
		this.taskType=taskType;
		this.resourceType=resourceType;
	}


	public void setConnected(boolean connected){
		getMenuManager().setActionEnabled(ACTION_IMPORT_MSPROJECT,connected);
		getMenuManager().setActionEnabled(ACTION_OPEN_PROJECT,connected);
		getMenuManager().setActionEnabled(ACTION_RECENT_PROJECTS,connected);
		getMenuManager().setActionEnabled(ACTION_NEW_PROJECT,connected);
		if (connected) refreshSaveStatus(true);

	}

	void setButtonState(Object currentImpl, Project project) {
		ribbonState.setButtonState(currentImpl, project);
	}

	public void setZoomButtons() {
		ribbonState.setZoomButtons();
	}

	/** Also called on selection changes that do not mutate the document. */
	public void syncNetworkAlignmentRibbonState() {
		ribbonState.syncNetworkAlignmentRibbonState();
	}

	void syncGanttViewRibbonState() {
		ribbonState.syncGanttViewRibbonState();
	}

	/** Refreshes the visible label commands only for the active chart. */
	public void refreshGanttAnnotationRibbonState(GanttView changed) {
		ribbonState.refreshGanttAnnotationRibbonState(changed);
	}

	public void refreshColumnWrapRibbonState(SpreadSheet changed) {
		ribbonState.refreshColumnWrapRibbonState(changed);
	}

	/** Keeps the ribbon control identical to MSP's "Status Date: <date>" field. */
	public void refreshStatusDateControl() {
		DocumentFrame frame = getCurrentFrame();
		refreshStatusDateControl(frame == null ? null : frame.getProject());
	}

	void refreshStatusDateControl(Project project) {
		StatusDateControlUpdater.refresh(getMenuManager(), getFrame(), project);
	}

	boolean isActiveGanttView() {
		return isGanttView(getCurrentFrame());
	}

	static boolean isGanttView(DocumentFrame frame) {
		if (frame == null || frame.getProject() == null)
			return false;
		String topViewId = frame.getTopViewId();
		return ACTION_GANTT.equals(topViewId) || ACTION_TRACKING_GANTT.equals(topViewId)
			|| ACTION_CCPM_MANAGEMENT.equals(topViewId);
	}

	/**
	 * React to selection changed events and forward them on to any bottom window
	 */
	// Dialog switching needs only the previous selection category, not a node that owns a model.
	enum SelectionKind {
		TASK_OR_ASSIGNMENT, RESOURCE, OTHER;
		static SelectionKind of(Object value) {
			if (value instanceof Task || value instanceof Assignment) return TASK_OR_ASSIGNMENT;
			return value instanceof Resource ? RESOURCE : OTHER;
		}
	}
	private SelectionKind lastSelectionKind = SelectionKind.OTHER;
	public void selectionChanged(SelectionNodeEvent e) {
		setZoomButtons();
		assignmentDialogCoordinator.selectionChanged(e);
		if (isActiveGanttView())
			getCurrentFrame().getGanttView().refreshTaskPath();

		Node currentNode=e.getCurrentNode();
		Object currentImpl=currentNode == null ? null : currentNode.getImpl();
		traceUi("selection changed impl=" + describeUiObject(currentImpl));
		setButtonState(currentImpl,getCurrentFrame().getProject());
		// if on resource view, hide task info and vice versa.  Otherwise just show it
		SelectionKind currentKind = SelectionKind.of(currentImpl);
		if (lastSelectionKind == SelectionKind.TASK_OR_ASSIGNMENT
				&& currentKind == SelectionKind.RESOURCE && informationDialogCoordinator.hasTaskDialog()) {
			informationDialogCoordinator.hideTaskDialog();
			doInformationDialog(false);
		} else if (lastSelectionKind == SelectionKind.RESOURCE
				&& currentKind == SelectionKind.TASK_OR_ASSIGNMENT && informationDialogCoordinator.hasResourceDialog()) {
			informationDialogCoordinator.hideResourceDialog();
			doInformationDialog(false);
		}else{
			informationDialogCoordinator.selectionChanged(e);
		}
		lastSelectionKind = currentKind;
	}

	static void traceUi(String message) {
		if (Boolean.getBoolean(UI_DEBUG_PROPERTY))
			logger.fine("UI_DEBUG " + message);
	}

	static String describeUiObject(Object object) {
		return object == null ? "null" : object.getClass().getSimpleName();
	}

	void refreshSaveAvailability() {
		if (ribbonState != null) ribbonState.updateSaveAvailability(false);
	}

	void refreshSaveStatus(boolean isSaving) {
		ribbonState.updateSaveAvailability(isSaving);
		FrameManager dm=getFrameManager();
		if (dm!=null) dm.update(); //update project combo; it titles every window as not saving
		setTitle(isSaving); // so the saving title of the current frame is applied last
	}

	public void objectChanged(ObjectEvent objectEvent) {
		// A manager can receive a queued portfolio event while its enclosing test
		// or application window is being disposed.  It is no longer a valid frame
		// owner at that point; ignore the event rather than preventing the active
		// desktop manager from opening its document.
		if (frameManager == null || !frameManager.isActive())
			return;

		if (objectEvent.getObject() instanceof Project) {
			Project project = (Project)objectEvent.getObject();
			if (objectEvent.isCreate()) {
				pendingNewFrames.remove(project);
				if (project.isOpenedAsSubproject())
					closeProjectFrame(project); // because it's now in a project
				else {
					DocumentFrame f = addProjectFrame(project);
				}

			} else if (objectEvent.isDelete()) {
				pendingNewFrames.remove(project);
				documentClose.release(project);
				closeProjectFrame(project);
			}
			informationDialogCoordinator.objectChanged(objectEvent);

		}
	}


	/**
	 * @return Returns the menuManager.
	 */
	public MenuManager getMenuManager() {
		if (menuManager == null) {
			menuManager = MenuManager.getInstance(this);
			addHandlers();
		}

		return menuManager;
	}

	private static java.util.stream.Stream<DocumentFrame> liveDocumentFrames() {
		return MANAGER_REGISTRY.snapshot().stream()
			.filter(manager -> !manager.cleanedUp && manager.frameManager != null)
			.flatMap(manager -> manager.getOpenDocumentFrames().stream());
	}

	/** No form or information pane loses its draft unless every document may close. */
	boolean finishDraftsBeforeExit() {
		return settleDraftsBeforeClose(liveDocumentFrames().toList());
	}

	/** A question about the document has closed, so its window gets the focus back without the user choosing it. */
	void expectFocusAfterQuestion(DocumentFrame frame) {
		if (getCurrentFrame() != frame) questionedDocument = frame;
	}

	/**
	 * A native file chooser gives the focus back before the questions end, and no later event reports it. Keys go to
	 * that window, so commands have to as well. A pane with a draft stays in front, as after any other question.
	 */
	void followWindowFocusedWhileAsking() {
		DocumentFrame focused = focusedWhileAsking;
		focusedWhileAsking = null;
		DocumentFrame current = getCurrentFrame();
		if (focused == null || focused == current || !getOpenDocumentFrames().contains(focused)) return;
		if (current != null && current.hasInformationDraft()) current.resumeInformationEdit();
		else setCurrentFrame(focused, false);
	}

	void forgetFocusAfterQuestion(DocumentFrame frame) {
		if (questionedDocument == frame) questionedDocument = null;
	}

	static boolean isAskingBeforeClose() {
		return askingBeforeClose;
	}

	/** Runs questions about a close; a window that gets the focus between them was not chosen by the user. */
	static <T> T askingBeforeClose(java.util.function.Supplier<T> questions) {
		boolean outerQuestions = askingBeforeClose;
		askingBeforeClose = true;
		try {
			return questions.get();
		} finally {
			askingBeforeClose = outerQuestions;
		}
	}

	/** Asks about the drafts of documents that close together, and drops them only when every answer allows it. */
	static boolean settleDraftsBeforeClose(List<DocumentFrame> closing) {
		// Open cell entries go into their documents first: one that cannot be committed keeps every document.
		if (!askingBeforeClose(() -> closing.stream().allMatch(DocumentFrame::commitOpenCellEntries)
				&& closing.stream().allMatch(frame -> {
					if (frame.hasDraft()) frame.getGraphicManager().questionedDocument = frame;
					return frame.mayCloseWithDrafts();
				}))) return false;
		closing.forEach(DocumentFrame::dropDrafts);
		return true;
	}

	/**
	 * Commits the cell entries open in every window of the project, before it is saved.
	 *
	 * @return false when an entry cannot be committed and the project must not be reported as saved
	 */
	static boolean commitOpenCellEntries(Project project) {
		return liveDocumentFrames().filter(frame -> frame.getProject() == project).toList().stream()
			.allMatch(DocumentFrame::commitOpenCellEntries);
	}

	/**
	 * Text still being typed into a chart drawing is part of its document, but is not in it yet and does not make
	 * it dirty. Save, close and quit commit it before they look: a button or a dialog does not do so on its own.
	 */
	void finishDrawingTexts() {
		liveDocumentFrames().forEach(DocumentFrame::finishDrawingText);
	}

	public void finishAnyOperations() {
		if (getCurrentFrame() != null)
			getCurrentFrame().finishAnyOperations();
	}
	public void showWaitCursor(boolean show) {
		Frame frame=getFrame();
		if (frame==null) return;
		if (show)
			frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		else
			frame.setCursor(Cursor.getDefaultCursor());
	}


	public final ProjectFactory getProjectFactory() {
		return projectFactory;
	}


    public String getTopViewId() {
    	if (getCurrentFrame() == null)
    		return ACTION_GANTT;
    	else
    		return getCurrentFrame().getTopViewId();
    }


    public void setToolBarAndMenus() {
		MenuManager documentMenuManager = getMenuManager();
		installDocumentShortcuts((RootPaneContainer) container);
		documentMenuManager.setDocumentShortcuts(((RootPaneContainer) container).getRootPane()
			.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW));
		MicroProjectShell.installRibbonShell((MainRibbonFrame) container, documentMenuManager, this::showHelpDialog,
			autoRecoveryManager);
    }

	/** Installs this document manager's shortcuts on one native document window. */
	public void installDocumentShortcuts(RootPaneContainer shortcutRoot) {
		JRootPane rootPane = shortcutRoot.getRootPane();
		new DocumentShortcuts(this, shortcutRoot instanceof MainRibbonFrame mainFrame ? mainFrame : null)
			.install(rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW), rootPane.getActionMap());
	}

	/** The key bindings and their routing are owned by {@link DocumentShortcuts}. */
	void applyMicrosoftShortcuts(InputMap inputMap, ActionMap actionMap) {
		new DocumentShortcuts(this, container instanceof MainRibbonFrame mainFrame ? mainFrame : null)
			.install(inputMap, actionMap);
	}

	/** Returns the menu action of a shortcut, or null when the menus do not define it yet. */
	Action shortcutMenuAction(String actionConstant) {
		try {
			return menuManager.getActionFromId(actionConstant);
		} catch (RuntimeException e) {
			// An action constant without a menu.properties definition (or handler) must
			// not crash shortcut wiring. Leave the key bound but the action unresolved;
			// a later, fully-initialized environment may still resolve it, and callers
			// that need a guaranteed action pass it explicitly.
			return null;
		}
	}

	boolean isCleanedUp() {
		return cleanedUp;
	}

    private LookAndFeel getPlaf() {
    	return getLafManager().getPlaf();
    }

    public void invalidate() {
    	container.invalidate();
    	((RootPaneContainer)container).getContentPane().invalidate();
    	((RootPaneContainer)container).getContentPane().repaint();
    }

    public void initLookAndFeel() {
   		getLafManager().initLookAndFeel();

    }


	private HashMap<String, String> colorThemes = null;
	public HashMap<String, String> getColorThemes() {
		if (colorThemes == null) {
			colorThemes = new HashMap<>();
			colorThemes.put(ACTION_GANTT,"Bloody Moon"); //$NON-NLS-1$
			colorThemes.put(ACTION_TRACKING_GANTT,"Mahogany"); //$NON-NLS-1$
			colorThemes.put(ACTION_TASK_SHEET,"Bloody Moon"); //$NON-NLS-1$
			colorThemes.put(ACTION_NETWORK,"Emerald Grass"); //$NON-NLS-1$
			colorThemes.put(ACTION_RESOURCES,"Blue Yonder"); //$NON-NLS-1$
			colorThemes.put(ACTION_PROJECTS,"Emerald Grass"); //$NON-NLS-1$
			colorThemes.put(ACTION_WBS,"Sepia"); //$NON-NLS-1$
			colorThemes.put(ACTION_RBS,"Steel Blue"); //$NON-NLS-1$
			colorThemes.put(ACTION_REPORT,"Aqua"); //$NON-NLS-1$
			colorThemes.put(ACTION_TASK_USAGE_DETAIL,"Brown Velvet"); //$NON-NLS-1$
			colorThemes.put(ACTION_RESOURCE_USAGE_DETAIL,"Earth Fresco"); //$NON-NLS-1$
		}
		return colorThemes;
	}

	void setColorTheme(String viewName){
		getLafManager().setColorTheme(viewName);
	}

	/** Replaces this screen over the same open documents and gives {@code drafts} to the new one. */
	void restartApplication(FormDrafts drafts) {
		applicationRestartCoordinator.restart(drafts);
	}


	public Workspace decodeWorkspace() {
		WorkspaceSetting workspace = WorkspaceTransferStore.restore();
		return workspace instanceof Workspace decodedWorkspace ? decodedWorkspace : null;
	}

	public void encodeWorkspace() {
		Map<Long, Project> pending = new HashMap<>();
		for (DocumentFrame frame : getOpenDocumentFrames()) {
			Project project = frame.getProject();
			if (project != null && pendingNewFrames.contains(project)
					&& projectFactory.findFromId(project.getUniqueId()) != project) {
				long id = project.getUniqueId();
				// A conflicting captured ID is not an authority to select either project.
				if (pending.containsKey(id) && pending.get(id) != project) pending.put(id, null);
				else pending.put(id, project);
			}
		}
		WorkspaceTransferStore.capture(createWorkspace(SavableToWorkspace.VIEW), pending);
	}


	public void restoreWorkspace(WorkspaceSetting w, int context) {
		Workspace ws = (Workspace) w;
		colorThemes = ws.colorThemes;
		Map<Long, Project> previous = restoringPendingNew;
		restoringPendingNew = ws.pendingNew == null ? Map.of() : ws.pendingNew.claim();
		// Keep the shared receipt: later restores must still reject consumed pending IDs.
		try {
			getFrameManager().restoreWorkspace(ws.frames, context);
		} finally {
			restoringPendingNew = previous;
		}
	}

	/** Resolves the actual open owner, or completes the exact verified New admission canceled by the warm handoff. */
	public Project resolveWorkspaceProject(long id) {
		Project registered = projectFactory.findFromId(id);
		if (!restoringPendingNew.containsKey(id)) return registered;
		Project pending = restoringPendingNew.get(id);
		if (pending == null || (registered != null && registered != pending)) return null;
		if (registered == pending) return pending;
		// New already passed the duplicate-name admission before it became visible. Its old
		// Swing registration job cannot run concurrently with this EDT warm rebuild. Do not
		// open an unsaved document by ID or wait on the old queue.
		if (!SwingUtilities.isEventDispatchThread()) return null;
		projectFactory.addProject(pending, false, false);
		return projectFactory.findFromId(id) == pending ? pending : null;
	}

	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
		ws.colorThemes = getColorThemes();
		ws.frames = getFrameManager().createWorkspace(context);
		return ws;
	}

	public static class Workspace implements WorkspaceSetting   {
		private static final long serialVersionUID = -6606344141026658401L;
		private HashMap<String, String> colorThemes;
		WorkspaceSetting frames;
		transient WorkspaceTransferStore.PendingNewReceipt pendingNew;
		public HashMap<String, String> getColorThemes() {
			return colorThemes;
		}
		public void setColorThemes(HashMap<String, String> colorThemes) {
			this.colorThemes = colorThemes;
		}
		public WorkspaceSetting getFrames() {
			return frames;
		}
		public void setFrames(WorkspaceSetting frames) {
			this.frames = frames;
		}
	}

	public static final Object getLastWorkspace() {
		return WorkspaceTransferStore.getSnapshot();
	}


	public GraphicManager getGraphicManager() {
		return this;
	}


	public void setGraphicManager(GraphicManager manager) {
	}

	public FrameManager getFrameManager() {
		return frameManager;
	}

	public void setFrameManager(FrameManager frameManager) {
		this.frameManager = frameManager;
	}

	public void initView() {
		Container c=container;
		if (container!=null && container instanceof RootPaneContainer){
			c=((RootPaneContainer)container).getContentPane();
		}
        JPanel panel = new JPanel();
        c.add(panel, "Center"); //$NON-NLS-1$
        setFrameManager(new DefaultFrameManager(container, panel,this));

		initLayout();

		if (!Environment.isPlugin()) setToolBarAndMenus();

        setEnabledDocumentMenuActions(false);
        Workspace workspace = decodeWorkspace();
        if (workspace != null) {
			try {
				restoreWorkspace(workspace, SavableToWorkspace.VIEW);
			} finally {
				SwingUtilities.invokeLater(WorkspaceTransferStore::clear);
			}
		} else {
			WorkspaceTransferStore.clear();
			initProject();
		}
		// Embedded hosts that build a view without the launcher gate are ready here.
		if (!startupInitializationInProgress) documentOpen.ready();
 	}

	void setRestartAction(java.util.function.Consumer<FormDrafts> restartAction) {
		applicationRestartCoordinator.setRestartAction(restartAction);
	}

	public boolean isEditingMasterProject() {
		if (getCurrentFrame() == null)
			return false;
		Project currentProject=getCurrentFrame().getProject();
		if (currentProject == null)
			return false;
		return currentProject.isMaster() && !currentProject.isReadOnly();

	}

	public GlobalPreferences getPreferences(){
		if (preferences==null) {
			preferences=new GlobalPreferences();
			if (Environment.isExternal())
				preferences.setShowProjectResourcesOnly(true);
			applyPreferenceFont(preferences);
		}
		return preferences;
	}

	/** Applies persisted typography to Swing defaults and refreshes the active window. */
	public void applyPreferenceFont(GlobalPreferences value) {
		if (value == null) return;
		FlatLafSupport.applyUserFontPreference(value.getFontFamily(), value.getFontSize());
		if (getFrame() != null) FlatUiSupport.updateComponentTreeUI(getFrame());
	}


	//for AssignmentDialog
	private ResourceInTeamFilter assignmentDialogTransformerInitializationClosure;
	public Consumer<Object> setAssignmentDialogTransformerInitializationClosure(){
		return new Consumer<Object>() { public void accept(Object arg) {
				ViewTransformer transformer=(ViewTransformer)arg;
		        NodeFilter hiddenFilter=transformer.getHiddenFilter();
		        if (hiddenFilter!=null&& hiddenFilter instanceof ResourceInTeamFilter){
		        	assignmentDialogTransformerInitializationClosure=(ResourceInTeamFilter)hiddenFilter;
		        	assignmentDialogTransformerInitializationClosure.setFilterTeam(getGraphicManager().getPreferences().isShowProjectResourcesOnly());
		        }else assignmentDialogTransformerInitializationClosure=null;
			}
		};
	}
	public ResourceInTeamFilter getAssignmentDialogTransformerInitializationClosure() {
		return assignmentDialogTransformerInitializationClosure;
	}

	private volatile boolean initialized=true;
	private boolean startupInitializationInProgress;
	private final Object initializationMonitor=new Object();
	public void beginInitialization(){
		startupInitializationInProgress = true;
		showWaitCursor(true);
		initialized=false;
	}
	public void finishInitialization(){
		// Showing a visible window again would raise it over the window of the current document.
		if (!container.isVisible()) container.setVisible(true);
		// A native FlatLaf window can be visible without becoming the active
		// foreground window after synchronous startup.  In that state its ribbon
		// looks ready but physical input is delivered to the previously active
		// window.  Complete the desktop startup transition by activating the
		// window of the current document once the complete command surface has been installed.
		// Use robust activation with retry logic (previously in StartupFactory.activateStartupWindow)
		// so both cold start and session reconstruction paths behave identically.
		activateWindowRobustly();
		initialized=true;
		startupInitializationInProgress = false;
		synchronized (initializationMonitor) {
			initializationMonitor.notifyAll();
		}
		showWaitCursor(false);
		// Schedule background cleanup of temporary workspace after EDT initialization.
		Path effectiveRoot = workspaceRoot != null ? workspaceRoot : com.microproject.util.temporary.TemporaryRoot.defaultRoot();
		com.microproject.application.TemporaryWorkspace.startBackgroundCleanup(effectiveRoot,
			com.microproject.application.TemporaryWorkspace.DEFAULT_RETENTION);
		documentOpen.ready();
	}

	/**
	 * Robust window activation with retry logic for Windows.
	 * Shows the window, sets focus, and retries briefly if the OS rejects
	 * the first foreground request while the launcher is handing off focus.
	 * Uses temporary {@code setAlwaysOnTop(true)} to force foreground on Windows.
	 * Does not steal focus if the window is already active (background request safety).
	 */
	private void activateWindowRobustly() {
		if (!(container instanceof Window mainWindow)) return;
		settlingWindows = getOpenDocumentFrames().size() > 1;
		// The desktop can still move the focus once between windows that appeared together.
		boolean severalWindows = settlingWindows;
		int requiredActiveChecks = severalWindows ? 3 : 1;
		java.util.Set<Window> raised = new java.util.HashSet<>();
		Runnable activate = () -> {
			Window window = currentDocumentWindow(mainWindow);
			if (cleanedUp || !window.isDisplayable() || !window.isVisible() || severalWindows && showingModalDialog() != null) return;
			raised.add(window);
			window.setFocusableWindowState(true);
			if (!window.isAlwaysOnTop()) window.setAlwaysOnTop(true);
			window.toFront();
			window.requestFocus();
			window.requestFocusInWindow();
		};
		WindowAdapter opened = new WindowAdapter() {
			@Override public void windowOpened(WindowEvent event) { activate.run(); }
		};
		mainWindow.addWindowListener(opened);
		SwingUtilities.invokeLater(activate);
		// Windows can reject the first foreground request while the launcher is
		// still handing off focus. Retry briefly without listening to
		// windowActivated (that event is emitted by requestFocus itself and would
		// recurse through DefaultFrameManager).
		javax.swing.Timer retry = new javax.swing.Timer(100, null);
		final int[] attempts = {0};
		final int[] activeChecks = {0};
		retry.addActionListener(event -> {
			Window window = currentDocumentWindow(mainWindow);
			activeChecks[0] = window.isActive() ? activeChecks[0] + 1 : 0;
			// A dialog can belong to another window than the one raised here, which would cover it.
			Dialog dialog = severalWindows ? showingModalDialog() : null;
			if (cleanedUp || !window.isDisplayable() || !window.isVisible() || dialog != null
					|| activeChecks[0] >= requiredActiveChecks || ++attempts[0] >= 10) {
				((javax.swing.Timer) event.getSource()).stop();
				mainWindow.removeWindowListener(opened);
				boolean lowered = false;
				for (Window shown : raised)
					if (shown.isDisplayable() && shown.isVisible() && shown.isAlwaysOnTop()) {
						shown.setAlwaysOnTop(false);
						lowered = true;
					}
				if (lowered && dialog != null) dialog.toFront();
				finishSettlingWindows();
				return;
			}
			if (activeChecks[0] == 0) activate.run();
		});
		retry.setInitialDelay(100);
		retry.start();
	}

	/**
	 * True while the windows of a rebuilt screen take their places. A window that gets the desktop focus meanwhile
	 * was not chosen by the user, so its document does not become the current one.
	 */
	private boolean settlingWindows;

	public boolean isSettlingWindows() {
		return settlingWindows;
	}

	private void finishSettlingWindows() {
		if (!settlingWindows) return;
		settlingWindows = false;
		if (cleanedUp) return;
		for (DocumentFrame document : getOpenDocumentFrames()) {
			Window host = SwingUtilities.getWindowAncestor(document);
			if (document != getCurrentFrame() && host != null && host.isFocused()) {
				activateDocumentWindow(document); // keys go to this window, so commands have to as well
				return;
			}
		}
	}

	/** @return the newest one, which blocks the others */
	private static Dialog showingModalDialog() {
		Dialog newest = null;
		for (Window window : Window.getWindows())
			if (window instanceof Dialog dialog && dialog.isShowing() && dialog.isModal()) newest = dialog;
		return newest;
	}

	/** Every document but the first has a window of its own. */
	private Window currentDocumentWindow(Window mainWindow) {
		DocumentFrame current = getCurrentFrame();
		Window host = current == null ? null : SwingUtilities.getWindowAncestor(current);
		return host == null ? mainWindow : host;
	}

	public void waitInitialization(){
		synchronized (initializationMonitor) {
			while (!initialized){
				try {
					initializationMonitor.wait(200);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt(); // the caller stops waiting instead of ignoring the interrupt
					return;
				}
			}
		}
	}

	/**
	 * Methods that are called using reflection to save workspace stuff into project
	 * @return
	 */
	public static SpreadSheetFieldArray getCurrentFieldArray() {
		return getDocumentFrameInstance().getGanttView().documentTaskLayout();
	}
	public static void setCurrentFieldArray(Object fieldArray) {
		getDocumentFrameInstance().getGanttView().restoreDocumentTaskLayout((SpreadSheetFieldArray)fieldArray);
	}

	public static UndoController getUndoController(){
		DocumentFrame frame=GraphicManager.getDocumentFrameInstance();
		if (frame==null) return null;
		return frame.getUndoController();
	}
	public void doFind(Searchable searchable, Field field) {
		doFind(searchable, field, null);
	}
	public void showReportView() {
		if (getCurrentFrame() != null) {
			getCurrentFrame().activateView(MenuActionConstants.ACTION_REPORT);
		}
	}
	public void doFind(Searchable searchable, Field field, String initialQuery) {
		doFind(searchable, field, initialQuery, false);
	}
	public void doFind(Searchable searchable, Field field, String initialQuery, boolean replaceMode) {
		if (getCurrentFrame()==null||!getCurrentFrame().isActive())
			return;
		if (searchable == null)
			return;
		if (!beforeFindRoute(searchable, field))
			return;
		getCurrentFrame().doFind(searchable, field, initialQuery, replaceMode);

	}


    public void registerForMacOSXEvents() {

		if (Desktop.isDesktopSupported()) { //Mac OS X
			Desktop desktop = Desktop.getDesktop();

			// Check if AboutHandler is supported
			if (desktop.isSupported(Desktop.Action.APP_ABOUT)) {
				desktop.setAboutHandler(new AboutHandler() {
					@Override
					public void handleAbout(AboutEvent e) {
						showAboutDialog();
					}
				});
			}
			if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) {
				desktop.setQuitHandler(new QuitHandler() {
					@Override
					public void handleQuitRequestWith(QuitEvent e, QuitResponse response){
						requestQuit(response);
                    }
				});
			}

			if (desktop.isSupported(Desktop.Action.APP_OPEN_FILE)) {
				desktop.setOpenFileHandler(event -> openDesktopFiles(event.getFiles()));
			}

		}
	}

	void openDesktopFiles(List<File> files) {
		if (files != null) documentOpen.queue(files.stream().map(File::getPath).toList(), false);
	}

	public void openFile(String fileName) {
		if (fileName != null) documentOpen.queue(List.of(fileName), false);
	}

	public boolean quitApplication() throws Exception {
		return performExit(ApplicationQuitCoordinator.QuitMode.MACOS_QUIT_BLOCKING, null);
	}

	/** Every way to quit enters {@link ApplicationQuitCoordinator}, which owns the one exit in flight. */
	boolean performExit(ApplicationQuitCoordinator.QuitMode mode, QuitResponse response) {
		return new ApplicationQuitCoordinator(this).performExit(mode, response);
	}

	/** Clears recovery state on the exit worker; overridable by lifecycle tests. */
	void finalizeRecoveryForExit() {
		autoRecoveryManager.completeNormalShutdown();
	}

	/** Ends the process after a successful window close; overridable by lifecycle tests. */
	void terminateProcess() {
		System.exit(0);
	}

	private void requestQuit(QuitResponse response) {
		if (response != null) performExit(ApplicationQuitCoordinator.QuitMode.MACOS_QUIT_ASYNC, response);
	}

	public static Project getProject() {
		GraphicManager lastGraphicManager = MANAGER_REGISTRY.getActiveManager();
		if (lastGraphicManager == null)
			return null;
		if (lastGraphicManager.getCurrentFrame()==null)
			return null;
		return lastGraphicManager.getCurrentFrame().getProject();
	}

	public void addHistory(String command,Object[] args){
		history.add(new CommandInfo(command,args));
	}
	public void addHistory(String command){
		history.add(new CommandInfo(command,null));
	}
	public static List<CommandInfo> getHistory() {
		GraphicManager lastGraphicManager = MANAGER_REGISTRY.getActiveManager();
		if (lastGraphicManager == null)
			return null;
		return lastGraphicManager.history;
	}

	void loadRecoveryDocument(com.microproject.application.AutoRecoveryStore.Entry entry,
			java.util.function.Consumer<Project> completed) {
		AutoRecoveryManager.loadRecoveryDocument(entry, getCollaborationUserKey(), options -> projectFactory.openProject(options),
			project -> { if (!cleanedUp) collaboration.initialize(project); }, completed);
	}

	void offerRecoveryAtStartup(java.util.function.Consumer<Boolean> completed) {
		autoRecoveryManager.offerRecoveryAtStartup(completed);
	}

}

