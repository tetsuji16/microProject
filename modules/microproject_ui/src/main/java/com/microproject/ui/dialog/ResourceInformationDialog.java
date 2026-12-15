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
package com.microproject.ui.dialog;

import java.awt.Dimension;
import java.awt.Frame;
import java.util.LinkedList;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.frame.DocumentSelectedEvent;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.association.AssociationList;
import com.microproject.configuration.Settings;
import com.microproject.node.Node;
import com.microproject.node.event.HierarchyEvent;
import com.microproject.node.event.HierarchyListener;
import com.microproject.node.model.NodeModel;
import com.microproject.model.costing.CostRateTable;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.i18n.Messages;
import com.microproject.ui.util.FlatUiSupport;

/**
 *
 */
@SuppressWarnings("deprecation")
public class ResourceInformationDialog extends InformationDialog {
	private static final long serialVersionUID = 1L;

	public static ResourceInformationDialog getInstance(Frame owner, Resource resource) {
		return new ResourceInformationDialog(owner, resource);
	}

	private ResourceInformationDialog(Frame owner, Resource resource) {
		super(owner, Messages.getString("ResourceInformationDialog.ResourceInformation")); //$NON-NLS-1$
		setObjectClass(Resource.class);
		setObject(resource);
		addDocHelp("Resource_Information_Dialog");
	}
 
	private final ResourceInformationTextDrafts pendingText = new ResourceInformationTextDrafts();
	private java.lang.ref.WeakReference<com.microproject.ui.frame.DocumentFrame> documentOwner;
	private java.lang.ref.WeakReference<com.microproject.ui.frame.DocumentFrame> selectedDocument;
	private com.microproject.model.task.Project initialProject;
	private com.microproject.collaboration.CollaborationSession initialSession;
	private com.microproject.util.OpenProjectFileIdentity initialFile;
	/** The active document is not inferable from a shared resource pool. */
	public void bindDocumentOwner(com.microproject.ui.frame.DocumentFrame frame,Resource displayed) {
		if (getObject()!=displayed || pendingText.changed()) return;
		if (documentOwner!=null && documentOwner.get()!=frame && isVisible() && (!commitPendingEdit() || pendingText.changed())) return;
		documentOwner=frame==null?null:new java.lang.ref.WeakReference<>(frame);
	}
	private boolean validDocument(Object target,boolean checkStamp) {
		if (documentOwner==null) return true; // explicitly hosted independent resource editor
		var frame=documentOwner.get();
		if (frame==null || frame.getGraphicManager().getCurrentFrame()!=frame) return false;
		var project=frame.getProject();
		if (project==null || project.isReadOnly() || frame.getGraphicManager().getProjectFactory().hasPendingClose(project)
				|| !(target instanceof ResourceImpl r) || r.getResourcePool()!=project.getResourcePool()) return false;
		if (!checkStamp) {
			initialProject=project; initialSession=project.getCollaborationSession(); initialFile=project.getOpenedFileIdentity(); return true;
		}
		return project==initialProject && initialSession==project.getCollaborationSession()
			&& java.util.Objects.equals(initialFile,project.getOpenedFileIdentity());
	}
	public boolean stageText(com.microproject.field.Field field, Object target, com.microproject.field.FieldContext context,
			Object displayedBefore,String value) throws com.microproject.field.FieldParseException {
		if (!(target instanceof Resource resource) || !pendingText.supports(field,target)) return false;
		if (getObject()!=resource || !validDocument(resource,pendingText.changed())) throw new com.microproject.field.FieldParseException(field.syntaxErrorForField());
		return pendingText.stage(resource,field,context,displayedBefore,value);
	}
	@Override public void setObject(Object next) {
		// A modeless selection event is not an instruction to commit or discard the previous object's input.
		if (getObject()!=next && isVisible() && (!commitPendingEdit() || pendingText.changed())) return;
		var previous=getObject();
		super.setObject(next);
		if (previous!=getObject() && getObject() instanceof Resource shown && selectedDocument!=null
				&& selectedDocument.get()!=null) bindDocumentOwner(selectedDocument.get(),shown);
	}
	@Override protected boolean beforeAccept() {
		if (!super.beforeAccept() || (pendingText.changed() && !validDocument(getObject(),true))
				|| !pendingText.accept((Resource)getObject(),this,() -> validDocument(getObject(),true))) {
			com.microproject.util.Alert.warn(Messages.getString("ResourceInformationDialog.DraftConflict")); return false;
		}
		clearStamp(); return true;
	}
	private void clearStamp() { initialProject=null; initialSession=null; initialFile=null; }
	@Override protected void onCancel() {
		pendingText.clear(); clearStamp();
		super.onCancel();
	}
	@Override public void setVisible(boolean visible) {
		// Closing the window any other way than OK (Alt+F4, the title bar) discards the drafts too (#2492).
		if (!visible) { pendingText.clear(); clearStamp(); }
		super.setVisible(visible);
	}
	/** Text being typed when another window changes this resource; it is not verified yet. */
	private Runnable typedTextToKeep() {
		if (!isVisible()) return null;
		var focus=getMostRecentFocusOwner();
		if (focus==null) return null;
		for (var map : maps) {
			if (map.getObject()!=getObject() || getObject()==null) continue;
			for (String id : ResourceInformationTextDrafts.fieldIds()) {
				var component=map.existingComponent(id);
				if (component!=null && (component==focus || javax.swing.SwingUtilities.isDescendingFrom(focus,component)))
					return com.microproject.ui.dialog.util.ComponentFactory.keepTypedText(component);
			}
		}
		return null;
	}
	private JTabbedPane resourceTabbedPane;
	private int notesTabIndex;
	private JLabel availabilityLabel;
	private JButton changeWorkingTimeButton;

	public JComponent createContentPanel() {	
		FormLayout layout = new FormLayout("400dlu:grow","fill:275dlu:grow"); //$NON-NLS-1$ //$NON-NLS-2$
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		resourceTabbedPane= new JTabbedPane();
		FlatUiSupport.styleTabbedPane(resourceTabbedPane);
		JComponent generalTab=createGeneralPanel();
		JComponent costsTab=createCostsPanel();
		JComponent availabilityTab=createAvailabilityPanel();

		resourceTabbedPane.addTab(Messages.getString("ResourceInformationDialog.General"),generalTab); //$NON-NLS-1$
		resourceTabbedPane.addTab(Messages.getString("ResourceInformationDialog.Costs"),costsTab); //$NON-NLS-1$
		resourceTabbedPane.addTab(Messages.getString("ResourceInformationDialog.ResourceAvailability"),availabilityTab); //$NON-NLS-1$
		resourceTabbedPane.addTab(Messages.getString("ResourceInformationDialog.Tasks"),createTasksPanel()); //$NON-NLS-1$
		String notes = Messages.getString("ResourceInformationDialog.Notes"); //$NON-NLS-1$
		resourceTabbedPane.addTab(notes,createNotesPanel());
		notesTabIndex =resourceTabbedPane.indexOfTab(notes);
		
		builder.add(resourceTabbedPane);
		mainComponent = resourceTabbedPane;
		updateAssignmentSpreadsheet();
		updateCostTableSpreadsheets();
		updateAvailabilitySpreadsheet();
		setVisibleAndEnabledState();
		return builder.getPanel();
	}
	

	public void showNotes() {
		resourceTabbedPane.setSelectedIndex(notesTabIndex);
		
	}

	
	public JComponent createGeneralPanel(){
		FieldComponentMap map = createMap();

		FormLayout layout = new FormLayout(
        "p, 3dlu, 160dlu, 3dlu, p, 3dlu, p:grow", //$NON-NLS-1$
		  FlatUiSupport.preferredFormRows(5)); //$NON-NLS-1$
	
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();
		map.append(builder,"Field.name"); //$NON-NLS-1$
		map.append(builder,"Field.initials"); //$NON-NLS-1$
	   	builder.nextLine(2);
		map.append(builder,"Field.emailAddress"); //$NON-NLS-1$
		map.append(builder,"Field.group"); //$NON-NLS-1$
		builder.nextLine(2);	
		map.append(builder,"Field.rbsCode"); //$NON-NLS-1$
		map.append(builder,"Field.generic"); //$NON-NLS-1$
		map.append(builder,"Field.inactive"); //$NON-NLS-1$
		builder.nextLine(2);
		map.append(builder,"Field.resourceType"); //$NON-NLS-1$
		map.appendSometimesReadOnly(builder,"Field.materialLabel"); //$NON-NLS-1$
		builder.nextLine(2);
		builder.addLabel(map.getLabel("Field.baseCalendar")+":"); //$NON-NLS-1$ //$NON-NLS-2$
		builder.nextColumn(2);
		changeWorkingTimeButton=getChangeWorkingTimeButton();
		builder.append(pairedComponents(map,"Field.baseCalendar",0,changeWorkingTimeButton)); //$NON-NLS-1$
	   	return builder.getPanel();
		  
	}

	public JComponent createAvailabilityPanel() {
		FieldComponentMap map = createMap();
		
		FormLayout layout = new FormLayout("p:grow","p,p,p,p,fill:150dlu:grow"); //$NON-NLS-1$ //$NON-NLS-2$

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();
		builder.add(createHeaderFieldsPanel(map),cc.xyw(builder.getColumn(), builder
				.getRow(), 1));
		builder.nextLine(2);
		builder.add(createAvailabilitySpreadsheet(),cc.xyw(builder.getColumn(), builder
				.getRow(), 1));
		
		return builder.getPanel();	
	}

	public JComponent createTasksPanel() {
		FieldComponentMap map = createMap();
		
		FormLayout layout = new FormLayout("p:grow","p,p,p,p,fill:150dlu:grow"); //$NON-NLS-1$ //$NON-NLS-2$

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();
		builder.add(createHeaderFieldsPanel(map),cc.xyw(builder.getColumn(), builder
				.getRow(), 1));
		builder.nextLine(2);
		builder.append(Messages.getString("ResourceInformationDialog.AssignedToTasks")); // not using assigned button //$NON-NLS-1$
		builder.nextLine(2);
		builder.add(createAssignmentSpreadsheet(),cc.xyw(builder.getColumn(), builder
				.getRow(), 1));
		JComponent panel = builder.getPanel();
		HelpUtil.addDocHelp(panel,"Assign_Resources");
		
		return panel;	
	}

    protected SpreadSheet assignmentSpreadSheet;
    private JScrollPane assignmentPane;
    protected JScrollPane createAssignmentSpreadsheet() {
		assignmentSpreadSheet = AssignmentSpreadsheetSupport.create(this,
				AssignmentSpreadsheetSupport.Perspective.RESOURCE_ASSIGNMENTS);
        updateAssignmentSpreadsheet();
		assignmentPane = AssignmentSpreadsheetSupport.scrollPane(assignmentSpreadSheet);
		return assignmentPane;
    }
    protected void updateAssignmentSpreadsheet() {
		if (assignmentSpreadSheet == null)
			return;
		AssociationList assignments = object == null ? null : ((Resource)object).getAssignments();
		AssignmentSpreadsheetSupport.update(assignmentSpreadSheet, assignments,
				AssignmentSpreadsheetSupport.Perspective.RESOURCE_ASSIGNMENTS);
    }
	
	
	/**
	 * Availability and cost-rate rows are not DataObjects and their tables have no owner link, so a
	 * committed cell edit would never reach the project's save state.  The resource pool is the
	 * established owner of that state (ResourcePool.setGroupDirty marks every project using it).
	 * Row removal and insertion never pass through the cell-commit path, so the rows' hierarchy
	 * reports them; refilling the sheet for another resource only fires structureChanged or
	 * adds the trailing void row, neither of which is an edit (#987).
	 */
	static void trackTableEdits(SpreadSheet sheet, java.util.function.Supplier<Object> resource) {
		Runnable markEdited = () -> {
			if (resource.get() instanceof ResourceImpl resourceImpl) {
				resourceImpl.setDirty(true);
				if (resourceImpl.getResourcePool() != null)
					resourceImpl.getResourcePool().setGroupDirty(true);
			}
		};
		((SpreadSheetModel) sheet.getModel()).setCommittedValueListener(markEdited);
		sheet.getCache().getModel().getHierarchy().addHierarchyListener(new HierarchyListener() {
			@Override
			public void nodesRemoved(HierarchyEvent e) {
				markIfDataRows(e);
			}

			@Override
			public void nodesInserted(HierarchyEvent e) {
				markIfDataRows(e);
			}

			@Override
			public void nodesChanged(HierarchyEvent e) {
			}

			@Override
			public void structureChanged(HierarchyEvent e) {
			}

			private void markIfDataRows(HierarchyEvent e) {
				for (Object node : e.getNodes()) {
					if (node instanceof Node row && !row.isVoid()) {
						markEdited.run();
						return;
					}
				}
			}
		});
	}

	private SpreadSheet availabilitySpreadsheet;
	JScrollPane availabilityPane;
	
	protected JScrollPane createAvailabilitySpreadsheet() {
		availabilitySpreadsheet = new SpreadSheet() {
	   		protected void doPostExceptionTreatment() {
	   			updateAvailabilitySpreadsheet(); 
	   			requestFocus();
	   		}

	   	};

		availabilitySpreadsheet.setSpreadSheetCategory("availabilitySpreadsheet"); //$NON-NLS-1$
    	availabilitySpreadsheet.setCanSelectFieldArray(false);
    	//availabilitySpreadsheet.setActions(new String[]{SpreadSheet.DELETE});

//    	availabilitySpreadsheet.setHasRowPopup(false);
    	ResourceImpl resourceImpl=(ResourceImpl)object;
    	SpreadSheetUtils.createCollectionSpreadSheet(availabilitySpreadsheet
				,(object==null)?new LinkedList():resourceImpl.getAvailabilityTable().getList()
				//,(object==null)?null:((Resource)object).getDocument()
				,"View.ResourceInformation.Availability" //$NON-NLS-1$
				,"availabilitySpreadsheet" //$NON-NLS-1$
				,"Spreadsheet.availability" //$NON-NLS-1$
				,false
				,(object==null)?null:((ResourceImpl)object).getAvailabilityTable()
				,1
//				,resourceImpl.getGlobalResource().isLocal()
//				,resourceImpl.getGlobalResource().isMaster()
				);
		trackTableEdits(availabilitySpreadsheet, () -> object);
		availabilityPane = SpreadSheetUtils.makeSpreadsheetScrollPane(availabilitySpreadsheet);
		if (availabilitySpreadsheet.getCache() != null)
			availabilitySpreadsheet.getCache().setReceiveEvents(listenersActivated);
		return availabilityPane;
    }
	
    protected void updateAvailabilitySpreadsheet() {
		if (availabilitySpreadsheet == null)
			return;
    	SpreadSheetUtils.updateCollectionSpreadSheet(availabilitySpreadsheet
				,(object==null)?new LinkedList():((ResourceImpl)object).getAvailabilityTable().getList()
				,(object==null)?null:((ResourceImpl)object).getAvailabilityTable(),
				1);
    	if (object!=null){
    		ResourceImpl resourceImpl=(ResourceImpl)object;
    		NodeModel model=((SpreadSheetModel)availabilitySpreadsheet.getModel()).getCache().getModel();
//    		availabilitySpreadsheet.clearActions();
    		availabilitySpreadsheet.setReadOnly(resourceImpl.isReadOnly());
    		availabilitySpreadsheet.setEnabled(!resourceImpl.isReadOnly());

    		model.setMaster(resourceImpl.getGlobalResource().isMaster());
    		model.setLocal(resourceImpl.getGlobalResource().isLocal());
    		// This remains split between the table and model until the read-only field path is unified.
    	}
    	
    }
	
	private SpreadSheet costTableSpreadsheets[] = new SpreadSheet[Settings.NUM_COST_RATES];
	
	protected SpreadSheet createCostTableSpreadsheet(CostRateTable costRateTable) {
	   	SpreadSheet ss = new SpreadSheet() {
	   		protected void doPostExceptionTreatment() {
	   			updateCostTableSpreadsheets();
	   			requestFocus();
	   		}

	   	};
	   	//ss.setActions(new String[]{SpreadSheet.DELETE});

		ss.setSpreadSheetCategory("costRates"); //$NON-NLS-1$
		ss.setCanSelectFieldArray(false);
//    	ss.setHasRowPopup(false);

    	return ss;

    }
	
	protected void createCostTableSpreadsheets() {
    	ResourceImpl resourceImpl=(ResourceImpl)object;
    	for (int i = 0; i < Settings.NUM_COST_RATES; i++) {
        	SpreadSheetUtils.createCollectionSpreadSheet(costTableSpreadsheets[i]
					,(object==null)?new LinkedList():resourceImpl.getCostRateTable(i).getList()
					//,(object==null)?null:((Resource)object).getDocument()
					,"View.ResourceInformation.CostRate" //$NON-NLS-1$
					,"costRates" //$NON-NLS-1$
					,"Spreadsheet.costRates" //$NON-NLS-1$
					,false
					,(object==null)?null:((Resource)object).getCostRateTable(i)
					, 1
//					,resourceImpl.getGlobalResource().isLocal()
//					,resourceImpl.getGlobalResource().isMaster()
					);
			trackTableEdits(costTableSpreadsheets[i], () -> object);
		}
		setCostTableReceiveEvents(listenersActivated);
    }
    protected void updateCostTableSpreadsheets() {
    	for (int i = 0; i < Settings.NUM_COST_RATES; i++) {
			if (costTableSpreadsheets[i] == null)
				continue;
        	SpreadSheetUtils.updateCollectionSpreadSheet(costTableSpreadsheets[i]
					,(object==null)?new LinkedList():((Resource)object).getCostRateTable(i).getList()
					,(object==null)?null:((Resource)object).getCostRateTable(i)
					, 1);
        	if (object!=null){
        		ResourceImpl resourceImpl=(ResourceImpl)object;
        		NodeModel model=((SpreadSheetModel)costTableSpreadsheets[i].getModel()).getCache().getModel();
//        		costTableSpreadsheets[i].clearActions();
        		costTableSpreadsheets[i].setReadOnly(resourceImpl.isReadOnly());
        		costTableSpreadsheets[i].setEnabled(!resourceImpl.isReadOnly());
        		model.setMaster(resourceImpl.getGlobalResource().isMaster());
        		model.setLocal(resourceImpl.getGlobalResource().isLocal());
        		// This remains split between the table and model until the read-only field path is unified.
        	}
     	}
    }

	JTabbedPane costTabbedPane;
	
	public JComponent createCostsPanel(){
		FieldComponentMap map = createMap();
		FormLayout layout = new FormLayout(
		        "50dlu,3dlu,50dlu,3dlu,p:grow", //$NON-NLS-1$
			  "p,p,p,p,fill:p:grow,p,p,p"); //$NON-NLS-1$
	
	
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();
		builder.add(createHeaderFieldsPanel(map),cc.xyw(builder.getColumn(), builder
				.getRow(), 5));
		
		costTabbedPane= new JTabbedPane();
		FlatUiSupport.styleTabbedPane(costTabbedPane);
		CostRateTable costRateTable;
		for (int i = 0; i < 5; i++) {
			costRateTable = ((Resource)object).getCostRateTable(i);
			costTableSpreadsheets[i] = createCostTableSpreadsheet(costRateTable);
			costTableSpreadsheets[i].setPreferredScrollableViewportSize(new Dimension(500, 200));
			JScrollPane ssPane = SpreadSheet.createScrollPaneForTable(costTableSpreadsheets[i]);
			costTabbedPane.addTab(costRateTable.getName(),ssPane);
		}
		createCostTableSpreadsheets();
		builder.nextLine(2);
		builder.addSeparator(Messages.getString("Text.CostRateTables")); //$NON-NLS-1$
		builder.nextLine();
		builder.add(costTabbedPane,cc.xyw(builder.getColumn(), builder
				.getRow(), 5));
		builder.nextLine(2);
		map.append(builder,"Field.accrueAt"); //$NON-NLS-1$
	   	return builder.getPanel();
		  
	}
	

	protected JComponent createHeaderFieldsPanel(FieldComponentMap map) {
		FormLayout layout = new FormLayout(
        "p, 3dlu, 160dlu", //$NON-NLS-1$
		  "p"); //$NON-NLS-1$
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		map.append(builder,"Field.name"); //$NON-NLS-1$
		return builder.getPanel();
	}
	
	protected void setVisibleAndEnabledState() {
		super.setVisibleAndEnabledState();
		boolean showing = (object != null && object instanceof Resource);
		if (assignmentPane != null)
			assignmentPane.setVisible(showing);
		if (costTabbedPane != null)
			costTabbedPane.setVisible(showing);
		boolean isLaborResource = showing && ((Resource)object).isLabor();
		if (availabilityPane != null)
			availabilityPane.setVisible(isLaborResource);
	}
	public void updateAll() {
		Runnable typing = typedTextToKeep();
		activateListeners();
		super.updateAll();
		pendingText.restore(maps);
		if (typing != null) typing.run();
		updateAssignmentSpreadsheet();
		updateCostTableSpreadsheets();
		updateAvailabilitySpreadsheet();
		if (changeWorkingTimeButton != null)
			changeWorkingTimeButton.setEnabled(getObject() != null && !((ResourceImpl)getObject()).isReadOnly());

	}
	public void documentSelected(DocumentSelectedEvent evt) {
		// Observing another document does not authorize its window to accept the old input.
		selectedDocument = new java.lang.ref.WeakReference<>(evt.getCurrent());
		AssignmentSpreadsheetSupport.selectDocument(assignmentSpreadSheet, evt.getCurrent(),
				AssignmentSpreadsheetSupport.Perspective.RESOURCE_ASSIGNMENTS);
	}
	
	
	
	protected void activateListeners() {
		super.activateListeners();
		setCostTableReceiveEvents(true);
		if (availabilitySpreadsheet != null)
			availabilitySpreadsheet.getCache().setReceiveEvents(true);
	}

	protected void desactivateListeners() {
		super.desactivateListeners();
		setCostTableReceiveEvents(false);
		if (availabilitySpreadsheet != null)
			availabilitySpreadsheet.getCache().setReceiveEvents(false);
		//causes an update problem of the filtered cache
	}

	private void setCostTableReceiveEvents(boolean receiveEvents) {
		for (SpreadSheet spreadsheet : costTableSpreadsheets) {
			if (spreadsheet != null && spreadsheet.getCache() != null)
				spreadsheet.getCache().setReceiveEvents(receiveEvents);
		}
	}

	
}
