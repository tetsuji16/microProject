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
package com.microproject.ui.dialog.util;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import javax.swing.JCheckBox;
import javax.swing.JComponent;

import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.dialog.FieldDialog;
import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.layout.FormRowBuilder;
import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.ObjectRef;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.node.model.WalkersNodeModel;
import com.microproject.model.task.BelongsToDocument;
/**
 *
 */
public class FieldComponentMap implements ObjectRef {
	private Object object;
	private Node node = null;
	private NodeModel nodeModel = null;
	private Collection<?> collection = null;
	private Map<String, JComponent> map = new HashMap<>();
	private FieldDialog fieldDialog;
	private NodeModelDataFactory dataFactory;
	private FieldContext editContext;

	public FieldComponentMap(Object object) {
		this(object, null);
	}

	public FieldComponentMap(Object object, FieldContext editContext) {
		this.object = object;
		this.editContext = editContext;
		setDataFactoryFromObject(object);
	}
	
	public FieldComponentMap(Node node, NodeModel nodeModel) {
		this.node = node;
		this.nodeModel = nodeModel;
		dataFactory=nodeModel.getDataFactory();
	}

	public FieldComponentMap(Collection<?> collection) {
		this.collection = collection;
		if (collection!=null&& collection.size()>0){
			setDataFactoryFromObject(collection.iterator().next());
		}
	}
	
	private void setDataFactoryFromObject(Object object){
		if (object instanceof BelongsToDocument documentObject)
			dataFactory=(NodeModelDataFactory)documentObject.getDocument();
	}
	
	/** Does not allocate a control when a pending edit is repainted across existing tabs. */
	public JComponent existingComponent(String fieldId) { return map.get(fieldId); }

	public JComponent getComponent(String fieldId, int flag) {
		JComponent component = map.get(fieldId);
		if (component == null) {
			Field field = Configuration.getFieldFromId(fieldId);
			component = ComponentFactory.componentFor(field,this, flag, editContext);
			map.put(fieldId,component);
		}
		return component;
	}
	public String getLabel(String fieldId) {
		Field field = Configuration.getFieldFromId(fieldId);
		return field.getName();
	}
	
	// updates all components
	public void updateAll() {
		for (String fieldId : map.keySet()) {
			Field field = Configuration.getFieldFromId(fieldId);
			JComponent component = getComponent(fieldId, 0); // argument 0 shouldn't matter because exists already
			ComponentFactory.updateValueOfComponent(component,field,this);
		}
	}
	
	public JComponent append(FormRowBuilder builder, String fieldId) {
		return appendField(builder,fieldId,0);
	}

	public void append(FormRowBuilder builder, Collection<? extends Field> fields) {
		for (Field field : fields) {
			appendField(builder,field.getId(),0);
			builder.nextLine(2);
		}
	}

	public JComponent appendReadOnly(FormRowBuilder builder, String fieldId) {
		return appendField(builder,fieldId,ComponentFactory.READ_ONLY);
	}

	public JComponent appendSometimesReadOnly(FormRowBuilder builder, String fieldId) {
		return appendField(builder,fieldId,ComponentFactory.SOMETIMES_READ_ONLY);
	}

	public JComponent appendField(FormRowBuilder builder, String fieldId, int flag) {
		Field field = Configuration.getFieldFromId(fieldId);
		if (field == null)
			return null;
		JComponent component = getComponent(fieldId, flag);
		if (component instanceof JCheckBox) // checkboxes already have a label to the right
			builder.append(component);
		else 
			builder.append(FlatUiSupport.fieldLabel(getLabel(fieldId)),component);
		String fieldDoc = field.getHelp();
		if (fieldDoc != null)
			HelpUtil.addDocHelp(component,fieldDoc);
		return component;
	}
	
	public JComponent append(FormRowBuilder builder, String fieldId, int span) {
		Field field = Configuration.getFieldFromId(fieldId);
		if (field == null)
			return null;
		JComponent component = getComponent(fieldId,0);
		boolean isCheckbox = component instanceof JCheckBox;
		int column = builder.getColumn() + (isCheckbox ? 0 : 2);
		int row = builder.getRow();
		if (isCheckbox) {// checkboxes already have a label to the right
			builder.addSpanning(component, column, row, span);
		} else {
			builder.addLabel(FlatUiSupport.fieldLabel(getLabel(fieldId)));
			builder.nextColumn(2);
			builder.addSpanning(component, column, row, span);
			builder.nextColumn(1);
		}
		String fieldDoc = field.getHelp();
		if (fieldDoc != null)
			HelpUtil.addDocHelp(component,fieldDoc);
		return component;
	}
	
	public Node getNode() {
		return node;
	}
	public WalkersNodeModel getNodeModel() {
		return nodeModel;
	}
	public Object getObject() {
		return object;
	}
	public void setObject(Object object) {
		if (this.object == object) return;
		var composing = retireComposingControls();
		this.object = object;
		setDataFactoryFromObject(object);
		if (object != null) refillRetiredControls(composing);
	}

	private java.util.List<String> retireComposingControls() {
		var composing = new java.util.ArrayList<String>();
		for (var entry : map.entrySet()) {
			if (com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.hasComposition(entry.getValue())) {
				ComponentFactory.discardCompositionForRebind(entry.getValue());
				composing.add(entry.getKey());
			}
		}
		return composing;
	}

	// A direct map rebind is an explicit owner change, not a refresh of the previous
	// draft. Fill any formerly composing controls now, before they can verify.
	private void refillRetiredControls(java.util.List<String> composing) {
		for (String id : composing)
			ComponentFactory.updateValueOfComponent(map.get(id), Configuration.getFieldFromId(id), this);
	}

	/**
	 * @return Returns the collection.
	 */
	public Collection<?> getCollection() {
		return collection;
	}
	/**
	 * @param collection The collection to set.
	 */
	public void setCollection(Collection<?> collection) {
		if (this.collection == collection) return;
		var composing = retireComposingControls();
		this.collection = collection;
		if (collection != null && !collection.isEmpty()) {
			setDataFactoryFromObject(collection.iterator().next());
			refillRetiredControls(composing);
		}
	}

	public void setFieldDialog(FieldDialog fieldDialog) {
		this.fieldDialog = fieldDialog;
	}
	
	public NodeModelDataFactory getDataFactory(){
		return dataFactory;
	}
}

