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
import java.awt.Frame;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.logging.Logger;

import javax.swing.InputVerifier;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import com.microproject.undo.EditSupport;
import com.microproject.undo.UndoController;

import org.apache.commons.lang3.StringUtils;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.FormLayout;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.ui.dialog.util.FieldVerifier;
import com.microproject.ui.frame.DocumentSelectedEvent;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeListener;
import com.microproject.document.Document;
import com.microproject.document.ObjectEvent;
import com.microproject.node.Node;
import com.microproject.field.Field;
import com.microproject.model.resource.Resource;
import com.microproject.schedule.Schedule;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.model.task.BelongsToDocument;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;
import com.microproject.node.NodeSelections;


/**
 *
 */
@SuppressWarnings("deprecation")
public abstract class FieldDialog extends AbstractDialog  implements ObjectEvent.Listener,ScheduleEventListener,SelectionNodeListener, DocumentSelectedEvent.Listener {
	private static final long serialVersionUID = -17895260647383345L;

	private static final Logger logger = Logger.getLogger(FieldDialog.class.getName());
	private boolean multipleObjects;
	private Class<?> objectClass;
	private UndoController.Session editSession;
	private UndoController sessionController;
	private boolean accepting;
	protected FieldDialog(Frame owner, String title, boolean modal, boolean multipleObjects/*,EditSupport undoableEditSupport*/) {
		super(owner,title,modal);
		this.multipleObjects = multipleObjects;
		SwingUtilities.invokeLater(this::updateAll);
	}

	protected List<FieldComponentMap> maps = new ArrayList<>();
	protected Object object;
	protected List<Object> collection = new ArrayList<>();
	private JComponent dirtyComponent;
	protected JComponent mainComponent = null;
	
	protected FieldComponentMap createMap() {
		FieldComponentMap map;
		if (multipleObjects)
			map = new FieldComponentMap(collection);
		else
			map = new FieldComponentMap(object);
			
		maps.add(map);
		return map;
	}

	protected Object getObject() {
		return object;
	}
	protected Collection<Object> getCollection() {
		return collection;
	}

	protected Object getFirstObject() {
		if (collection == null)
			return object;
		Iterator<Object> i = collection.iterator();
		if (i.hasNext())
			return i.next();
		return null;
	}

	/**
	 * Dialogs with OK/Cancel semantics return true: every edit made while the dialog is open is collected, OK keeps
	 * them as one undoable action and Cancel (or closing the window) discards them.
	 */
	protected boolean usesEditSession() {
		return false;
	}

	private UndoController findUndoController() {
		Object target = object != null ? object : getFirstObject();
		Document document = null;
		if (target instanceof Project project)
			document = project;
		else if (target instanceof BelongsToDocument belongsToDocument)
			document = belongsToDocument.getDocument();
		// Both owners post information edits to their own data-factory history:
		// tasks belong to Project; Resource.getDocument() returns its ResourcePool.
		return document instanceof com.microproject.node.model.NodeModelDataFactory factory ? factory.getUndoController() : null;
	}

	private void beginEditSession() {
		if (editSession != null || !usesEditSession())
			return;
		sessionController = findUndoController();
		if (sessionController != null)
			editSession = sessionController.beginSession(this);
	}

	/**
	 * Ends the edit session: the edits are merged into one undo step, or undone when not accepted.
	 *
	 * @return false when edits that are not accepted could not be taken back, because another window made a later one
	 */
	protected boolean endEditSession(boolean accept) {
		UndoController.Session session = editSession;
		editSession = null;
		sessionController = null;
		if (session == null)
			return true;
		try {
			if (!accept)
				return session.rollback();
			session.commit();
		} catch (RuntimeException failure) {
			logger.log(java.util.logging.Level.WARNING, "Could not finish the dialog edit session", failure);
			return accept;
		}
		return true;
	}

	final UndoController.Session currentEditSession() { return editSession; }

	protected boolean hasEditSession() {
		return editSession != null;
	}

	@Override
	public void setVisible(boolean visible) {
		if (visible)
			beginEditSession();
		else if (accepting)
			endEditSession(true);
		else if (editSession != null)
			rollbackAndRefresh();
		super.setVisible(visible);
	}

	private void rollbackAndRefresh() {
		com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.clearComposition(getContentPane());
		boolean complete = endEditSession(false);
		updateAll();
		dirtyComponent = null;
		// History is shared with other views. Do not undo their newer edits
		// to reach this dialog's changes; tell the user what was retained.
		if (!complete)
			com.microproject.util.Alert.warn(Messages.getString("InformationDialog.RebuildKeptEdits"), this);
	}

	protected void onCancel() {
		rollbackAndRefresh();
		super.onCancel();
	}


	public void setType(boolean task){
		objectClass=(task)?Task.class:Resource.class;
		setTitle((task)?Messages.getString("FieldDialog.TaskInformation"):Messages.getString("FieldDialog.ResourceInformation")); //$NON-NLS-1$ //$NON-NLS-2$
	}
	
	public void setObjectClass(Class<?> objectClass) {
		this.objectClass = objectClass;
	}
	
	public Class<?> getObjectClass() {
		return objectClass;
	}
	public void objectChanged(ObjectEvent objectEvent) {
		if (!isVisible()) return;
		if (multipleObjects && collection.contains(objectEvent.getObject())) {
			updateAll(); // if in list, need to update all
		} else if (objectEvent.getObject() == getObject()) {
			updateAll();
		}
	}
	public void scheduleChanged(ScheduleEvent scheduleEvent){
		if (!isVisible()) return;
		if (multipleObjects) {
			updateAll(); // if in list, need to update all
		} else if (getObject()!=null&&((Schedule)getObject()).isJustModified()) {
			updateAll();
		}
	}

	public void documentSelected(DocumentSelectedEvent evt) {
		logger.info(Messages.getString("FieldDialog.document") + evt.getCurrent()); //$NON-NLS-1$
	}

	public void selectionChanged(SelectionNodeEvent e) {
		if (!isVisible() || hasPendingComposition())
			return;
		Node selected;
		Object nodeObject;
		if (multipleObjects) {
			setCollection(e.getNodes());
		} else {
			selected = e.getCurrentNode();
			if (selected == null)
				return;
			nodeObject = selected.getImpl();
			nodeObject = NodeSelections.extractObjectOfClass(nodeObject,objectClass);
			setObject(nodeObject);
			updateAll();
		}
	}

	public void setCollection(Collection<?> nodeList) {
		if (isVisible() && hasPendingComposition()) return;
		collection.clear();
		NodeSelections.extractObjectsOfClassFromNodeList(collection,nodeList,objectClass);
	}
	
	public void setObject(Object object) {
		if (object == this.object || object != null && isVisible() && hasPendingComposition())
			return;
		boolean followingSelection = editSession != null;
		if (followingSelection) {
			commitPendingEdit(); // the edits of the previous object are accepted when the dialog moves on
			endEditSession(true);
		}
		if (this.object instanceof BelongsToDocument belongsToDocument) {
			Document document = belongsToDocument.getDocument();
			document.removeObjectListener(this);
			if (document instanceof Project project)
				project.removeScheduleListener(this);
		}
		this.object = object;
		if (object instanceof BelongsToDocument belongsToDocument) {
			Document document = belongsToDocument.getDocument();
			document.addObjectListener(this);
			if (document instanceof Project project)
				project.addScheduleListener(this);
		}
		if (followingSelection && object != null && isVisible())
			beginEditSession();
	}

	protected void desactivateListeners() {
		setObject(null);
	}

	public abstract JComponent createContentPanel();

	protected void updateAll() {
		setVisibleAndEnabledState();
		for (FieldComponentMap map : maps) {
			map.setObject(object);
			map.updateAll();
		}
	}
	
	protected void setVisibleAndEnabledState() {
		boolean showing = (object != null);
		if (mainComponent != null)
			mainComponent.setEnabled(showing);
	}

	public void setDirtyComponent(JComponent dirtyComponent) {
		this.dirtyComponent = dirtyComponent;
	}

	/** Do not let a clean settled editor retire another field's pending validation. */
	public void clearDirtyComponent(JComponent expected) {
		if (dirtyComponent == expected) dirtyComponent = null;
	}

	/**
	 * Verifies edits which have not been applied yet: the component which still holds invalid text and the component
	 * which has the focus, whose text is only verified when it loses the focus.
	 * @return false if a pending edit was rejected
	 */
	protected boolean commitPendingEdit() {
		return !hasPendingComposition() && commit(pendingComponents(java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()));
	}

	private static boolean commit(List<JComponent> pending) {
		for (JComponent component : pending) {
			InputVerifier verifier = component.getInputVerifier();
			if (verifier != null && !verifier.shouldYieldFocus(component))
				return false;
		}
		return true;
	}

	private List<JComponent> pendingComponents(java.awt.Component focusOwner) {
		List<JComponent> pending = new ArrayList<>(2);
		if (dirtyComponent != null)
			pending.add(dirtyComponent);
		if (focusOwner instanceof JComponent focused && focused != dirtyComponent
				&& SwingUtilities.isDescendingFrom(focused, this))
			pending.add(focused);
		return pending;
	}

	/**
	 * Whether Cancel would lose something that was entered since the dialog opened. Text that is still being typed
	 * counts, although this window need not have the focus: another window can ask while this one stays open. Asking
	 * changes nothing, neither the object nor its history.
	 */
	public boolean hasUnconfirmedInput() {
		if (!isVisible())
			return false;
		if (hasPendingComposition() || editSession != null && editSession.hasEdits() || !editingTables().isEmpty())
			return true;
		// Entering or leaving a date or a number marks it as dirty although nothing was typed.
		return pendingComponents(getMostRecentFocusOwner()).stream().anyMatch(component ->
			component.getInputVerifier() instanceof FieldVerifier verifier && verifier.hasUnappliedText(component));
	}

	/**
	 * Ends what is being typed, before this window is closed from another one. Clicking OK or Cancel moves the focus,
	 * which does the same.
	 *
	 * @return false if the input was rejected
	 */
	protected final boolean settleTyping(boolean accept) {
		if (accept && hasPendingComposition()) return false;
		for (JTable table : editingTables())
			if (!accept) table.getCellEditor().cancelCellEditing();
			else if (!table.getCellEditor().stopCellEditing()) return false;
		return !accept || commit(pendingComponents(getMostRecentFocusOwner()));
	}

	private List<JTable> editingTables() {
		List<JTable> editing = new ArrayList<>(1);
		collectEditingTables(this, editing);
		return editing;
	}

	private static void collectEditingTables(java.awt.Container parent, List<JTable> editing) {
		for (java.awt.Component child : parent.getComponents()) {
			if (child instanceof JTable table && table.isEditing()) editing.add(table);
			else if (child instanceof java.awt.Container container) collectEditingTables(container, editing);
		}
	}

/**
 * On pressing enter key, check any unvalidated component
 */	
	public void onOk() {
		if (!commitPendingEdit())
			return;
		accepting = true;
		try {
			super.onOk();
		} finally {
			accepting = false;
		}
	}

protected JComponent createFieldsPanel(FieldComponentMap map, Collection<Field> fields) {
	if (fields == null || fields.isEmpty())
		return null;
	 
	FormLayout layout = new FormLayout(
			"p, 3dlu, fill:160dlu:grow", //$NON-NLS-1$
			StringUtils.chomp(StringUtils.repeat("p,3dlu,", fields.size()))); // repeats and gets rid of last comma //$NON-NLS-1$
	DefaultFormBuilder builder = new DefaultFormBuilder(layout);
	map.append(builder,fields);
	return builder.getPanel();
}
}
