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

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

import javax.swing.JCheckBox;

import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.field.ObjectRef;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.Task;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.undo.UndoController;
import com.microproject.util.Alert;

/** A user checkbox activation is an edit; reflecting the model with setSelected is not. */
public final class FieldChangeListener implements ActionListener {
    private final Field field;
    private final ObjectRef objectRef;
    private final FieldContext context;

    public FieldChangeListener(Field field, ObjectRef objectRef, FieldContext context) {
        this.field = field;
        this.objectRef = objectRef;
        this.context = context;
    }

    @Override public void actionPerformed(ActionEvent event) {
        JCheckBox box = (JCheckBox) event.getSource();
        boolean selected = box.isSelected();
        if (field.isReadOnly(objectRef, context)) {
            restore(box);
            return;
        }

        UndoController.enterDialogEditScope(ComponentFactory.getParentFieldDialog(box));
        try {
            Object target = objectRef.getObject();
            if (ComponentFactory.getParentFieldDialog(box) instanceof com.microproject.ui.dialog.InformationDialog dialog
                    && dialog.stageCheckbox(field,target,context,!selected,selected)) return;
            if (!CollaborationHelper.tryLockFieldTarget(objectRef, box, "edit")) { restore(box); return; }
            if (Boolean.valueOf(selected).equals(field.getValue(objectRef, context))) return;
            NodeModel model;
            if (target instanceof Task task && task.getProject() != null)
                model = task.getProject().getTaskOutline();
            else if (target instanceof ResourceImpl resource && resource.getResourcePool() != null)
                model = resource.getResourcePool().getResourceOutline();
            else {
                // Non-row fields keep their original binding (e.g. project preferences).
                field.setValue(objectRef, box, selected, context);
                return;
            }
            var node = model.search(target);
            if (node != null) model.setFieldValue(field, node, box, selected, context, NodeModel.NORMAL);
            restore(box);
        } catch (FieldParseException failure) {
            restore(box);
            Alert.error(failure.getMessage());
            box.requestFocusInWindow();
        } finally {
            UndoController.exitDialogEditScope();
        }
    }

    private void restore(JCheckBox box) {
        box.setSelected(Boolean.TRUE.equals(field.getValue(objectRef, context)));
    }
}
