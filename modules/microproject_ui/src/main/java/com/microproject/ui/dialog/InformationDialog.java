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

import java.awt.Component;
import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.ui.dialog.util.ComponentFactory;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.IconManager;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.ui.util.FlatUiSupport;

/**
 *
 */
public abstract class InformationDialog extends FieldDialog {
	private static final long serialVersionUID = -787191572811883955L;

	private JButton changeWorkingTimeButton = null;
	private JButton assignResourceButton = null;
  	protected InformationDialog(final Frame owner, String title) {
		super(owner, title, false, false);
		// Information dialogs host spreadsheet tables (availability, cost rates,
		// dependencies). Microsoft Project edits those rows with the keyboard, so the
		// dialog root pane owns Delete/Ctrl+X/Ctrl+C/Ctrl+V for its own table.
		com.microproject.ui.view.spreadsheet.DialogSpreadSheetShortcuts.install(this);
	}
  	
  	protected JButton getChangeWorkingTimeButton() {
  		if (changeWorkingTimeButton == null) {
			changeWorkingTimeButton= new JButton();
			changeWorkingTimeButton.setToolTipText(Messages.getString("InformationDialog.ChangeWorkingTime")); //$NON-NLS-1$
			ImageIcon icon = IconManager.getRibbonIcon("ribbon.calendar", 16, 16); //$NON-NLS-1$
			changeWorkingTimeButton.setIcon(icon);
			FlatUiSupport.styleToolBarButton(changeWorkingTimeButton);
			changeWorkingTimeButton.addActionListener(new ActionListener() {
				public void actionPerformed(ActionEvent arg0) {
					//route message to main frame
					GraphicManager.getInstance(changeWorkingTimeButton).getMenuManager().getActionFromId(MenuActionConstants.ACTION_CHANGE_WORKING_TIME).actionPerformed(arg0);
				}});
  		}
  		return changeWorkingTimeButton;
  	}
  	protected JButton getAssignResourceButton() {
  		if (assignResourceButton == null) {
			assignResourceButton= new JButton();
			assignResourceButton.setToolTipText(Messages.getString("InformationDialog.AssignResources")); //$NON-NLS-1$
			ImageIcon icon = IconManager.getRibbonIcon("ribbon.assignResources", 16, 16); //$NON-NLS-1$
			assignResourceButton.setIcon(icon);
			FlatUiSupport.styleToolBarButton(assignResourceButton);
			assignResourceButton.addActionListener(new ActionListener() {
				public void actionPerformed(ActionEvent arg0) {
					//route message to main frame
					GraphicManager.getInstance(assignResourceButton).getMenuManager().getActionFromId(MenuActionConstants.ACTION_ASSIGN_RESOURCES).actionPerformed(arg0);
				}});
  		}
  		return assignResourceButton;
  	}

  	protected abstract JComponent createHeaderFieldsPanel(FieldComponentMap map);
	protected  JComponent createNotesPanel(){
		FieldComponentMap map = createMap();
		FormLayout layout = new FormLayout(
		        "p:grow", // extra padding on right is for estimated field //$NON-NLS-1$
				// Header, label and notes; only the notes row takes the remaining height.
				"p,3dlu,p,1dlu,fill:50dlu:grow"); //$NON-NLS-1$

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		builder.setDefaultDialogBorder();
		JComponent header = createHeaderFieldsPanel(map);
		if (header != null)
			builder.add(header,cc.xyw(builder.getColumn(), builder
				.getRow(), 1));
		
		builder.nextLine(2);
		builder.append(FlatUiSupport.fieldLabel(map.getLabel("Field.notes"))); //$NON-NLS-1$ //$NON-NLS-2$
		builder.nextLine(2);
		builder.append(map.getComponent("Field.notes", 0)); //$NON-NLS-1$
		return builder.getPanel();
	}

	protected  JComponent pairedComponents(FieldComponentMap map,String fieldId,int fieldFlag,JComponent tool){
		FormLayout layout = new FormLayout(
		        "p:grow,0dlu,16dlu", // extra padding on right is for estimated field //$NON-NLS-1$
				"p"); //$NON-NLS-1$

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		Component c = map.getComponent(fieldId, fieldFlag);
		Field field = Configuration.getFieldFromId(fieldId);
		builder.append(c);
		if (field.getHelp() != null)
			HelpUtil.addDocHelp(c,field.getHelp());
		if (fieldFlag!=ComponentFactory.READ_ONLY) builder.append(tool);
		return builder.getPanel();
	}
	
    // Resource text and option flags share one draft transaction, not two independent OK paths.
    protected final ResourceInformationTextDrafts pendingFields = new ResourceInformationTextDrafts();
    private java.lang.ref.WeakReference<com.microproject.ui.frame.DocumentFrame> documentOwner;
    private java.lang.ref.WeakReference<com.microproject.ui.frame.DocumentFrame> selectedDocument;
    private com.microproject.model.task.Project initialProject;
    private com.microproject.collaboration.CollaborationSession initialSession;
    private com.microproject.util.OpenProjectFileIdentity initialFile;

    public boolean mayShowFor(com.microproject.ui.frame.DocumentFrame frame, Object target) {
        return !(hasPendingComposition() || pendingFields.changed()) || getObject()==target && documentOwner!=null && documentOwner.get()==frame;
    }

    public boolean bindDocumentOwner(com.microproject.ui.frame.DocumentFrame frame,Object displayed) {
        if (getObject()!=displayed || !mayShowFor(frame,displayed)) return false;
        // The text in the focused resource control may not have reached its draft yet (#2492).
        if (documentOwner!=null && documentOwner.get()!=frame && isVisible()
                && (!commitPendingEdit() || pendingFields.changed())) return false;
        documentOwner=frame==null?null:new java.lang.ref.WeakReference<>(frame);
        return true;
    }

    /** The document window that the dialog was opened for, or null when it has none. */
    protected final com.microproject.ui.frame.DocumentFrame ownerFrame() {
        return documentOwner==null ? null : documentOwner.get();
    }

    @Override public void documentSelected(com.microproject.ui.frame.DocumentSelectedEvent evt) {
        selectedDocument=new java.lang.ref.WeakReference<>(evt.getCurrent());
        super.documentSelected(evt);
    }
    public boolean stageCheckbox(com.microproject.field.Field field,Object target,com.microproject.field.FieldContext context,
            boolean displayedBefore,boolean selected) throws com.microproject.field.FieldParseException {
        if (!(target instanceof com.microproject.model.task.Task || target instanceof com.microproject.model.resource.Resource))
            return false;
        if (target != getObject() || !admitDraft(target,pendingFields.changed()))
            throw new com.microproject.field.FieldParseException(field.syntaxErrorForField());
        return pendingFields.stage(target,field,context,displayedBefore,selected);
    }
    protected boolean admitDraft(Object owner,boolean checkStamp) {
        com.microproject.model.task.Project project;
        if (documentOwner!=null) {
            var frame=documentOwner.get();
            if (frame==null || frame.getGraphicManager().getCurrentFrame()!=frame) return false;
            project=frame.getProject();
            if (project==null || project.isReadOnly() || frame.getGraphicManager().getProjectFactory().hasPendingClose(project)) return false;
            if (owner instanceof com.microproject.model.task.Task task && task.getProject()!=project) return false;
            if (owner instanceof com.microproject.model.resource.ResourceImpl resource && resource.getResourcePool()!=project.getResourcePool()) return false;
        } else {
            // Directly hosted standalone editors have no active document frame.
            project=owner instanceof com.microproject.model.task.Task task ? task.getProject() : null;
        }
        if (checkStamp && project!=null && (initialProject!=project || initialSession!=project.getCollaborationSession()
                || !java.util.Objects.equals(initialFile,project.getOpenedFileIdentity()))) return false;
        if (owner instanceof com.microproject.model.task.Task task) {
            if (task.isReadOnly() || project==null || project.isReadOnly()) return false;
            if (!com.microproject.ui.view.collaboration.CollaborationHelper.tryLockFieldTarget(
                    new FieldComponentMap(owner),this,"edit")) return false;
        }
        if (project==null) return documentOwner==null;
        if (checkStamp) return true;
        initialProject=project; initialSession=project.getCollaborationSession(); initialFile=project.getOpenedFileIdentity(); return true;
    }
    @Override public void onOk() {
        if (hasPendingComposition()) return;
        // Refuse before bind(false), which can also commit unrelated task formatting.
        if (pendingFields.changed() && !admitDraft(getObject(),true)) {
            var frame=ownerFrame();
            boolean behind=frame!=null && frame.getGraphicManager().getCurrentFrame()!=frame;
            com.microproject.util.Alert.warn(Messages.getString(behind
                ? "InformationDialog.PendingTarget" : "InformationDialog.DraftConflict")); return;
        }
        super.onOk();
    }
    @Override protected boolean beforeAccept() {
        if (!super.beforeAccept()) return false;
        if (!pendingFields.changed()) return true;
        Object owner=getObject();
        if (!pendingFields.accept(owner,this,() -> getObject()==owner && admitDraft(owner,true))) {
            com.microproject.util.Alert.warn(Messages.getString("InformationDialog.DraftConflict"));
            return false;
        }
        return true;
    }
    @Override public void setObject(Object next) {
        if (pendingFields != null && next != getObject() && isVisible() && pendingFields.changed()) return;
        Object previous=getObject();
        super.setObject(next);
        if (previous!=getObject() && getObject()!=null && selectedDocument!=null && selectedDocument.get()!=null)
            bindDocumentOwner(selectedDocument.get(),getObject());
    }
    @Override protected void onCancel() {
        pendingFields.clear();
        super.onCancel();
    }
    @Override public boolean hasUnconfirmedInput() {
        return super.hasUnconfirmedInput() || isVisible() && pendingFields.changed();
    }

    /** Takes back what was entered, as Cancel does. @return false when a later edit from another window kept some of it */
    public boolean discardInput() {
        com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.clearComposition(getContentPane());
        settleTyping(false);
        pendingFields.clear();
        boolean complete = endEditSession(false);
        updateAll(); // a date or a number being typed must not go in once the focus moves
        setDirtyComponent(null);
        return complete;
    }

    /** Closes the dialog as OK or Cancel does. @return false when OK refused the input and the dialog stays open */
    public boolean close(boolean apply) {
        if (isVisible() && !settleTyping(apply)) return false;
        if (apply) onOk();
        else if (isVisible()) onCancel();
        return !isVisible();
    }

    @Override public void setVisible(boolean visible) {
        if (!visible && pendingFields!=null) {
            pendingFields.clear(); initialProject=null; initialSession=null; initialFile=null;
        }
        super.setVisible(visible);
    }
    @Override protected void updateAll() {
        super.updateAll();
        if (pendingFields!=null) pendingFields.restore(maps);
    }

	/** Information dialogs offer OK and Cancel; all edits are applied as one undoable action on OK. */
	@Override
	protected boolean usesEditSession() {
		return true;
	}
	
}
