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
package com.microproject.undo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Date;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;

/** #2442: Undo of a value entered into a blank custom field gives the blank back. */
class BlankCustomFieldUndoTest {
	private static final Date PASTED_DATE = new Date(1906704000000L);
	private static final Date EARLIER_DATE = new Date(1906617600000L);

	@ParameterizedTest
	@ValueSource(strings = { "Field.customText1", "Field.customDate1", "Field.customStart1", "Field.customFinish1" })
	void undoRestoresTheBlankAndRedoThePastedValue(String fieldId) throws Exception {
		Fixture f = new Fixture(fieldId);
		NormalTask blank = f.task("Blank");
		NormalTask set = f.task("Set");
		NormalTask emptyText = f.task("Empty text");
		Object original = text(fieldId) ? "Original" : EARLIER_DATE;
		f.model.setFieldValue(f.field, f.model.search(set), this, original, f.sheet(), NodeModel.NORMAL);
		if (text(fieldId))
			f.model.setFieldValue(f.field, f.model.search(emptyText), this, "", f.sheet(), NodeModel.NORMAL);
		f.undo.discardAllEdits();
		assertNull(f.value(blank), "the field starts blank");
		Object pasted = text(fieldId) ? "Pasted" : PASTED_DATE;

		// One cell.
		f.model.setFieldValue(f.field, f.model.search(blank), this, pasted, f.sheet(), NodeModel.NORMAL);
		assertEquals(pasted, f.value(blank));
		f.undo.undo();
		assertNull(f.value(blank), "Undo gives the blank back");
		assertTrue(f.undo.canRedo());
		f.undo.redo();
		assertEquals(pasted, f.value(blank), "Redo gives the pasted value back");
		f.undo.undo();
		assertNull(f.value(blank));

		// Several cells in one command, as a paste of a range: blank, set, and an explicit empty text.
		NormalTask[] targets = text(fieldId) ? new NormalTask[] { blank, set, emptyText } : new NormalTask[] { blank, set };
		f.project.runModelCommand(markApplied -> {
			markApplied.run();
			for (NormalTask target : targets)
				f.model.setFieldValue(f.field, f.model.search(target), this, pasted, f.sheet(), NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, ignored -> true);
		for (NormalTask target : targets)
			assertEquals(pasted, f.value(target));
		f.undo.undo();
		assertNull(f.value(blank), "a blank stays different from an entered value");
		assertEquals(original, f.value(set));
		if (text(fieldId))
			assertEquals("", f.value(emptyText), "an explicit empty text is not turned into a blank");
		f.undo.redo();
		for (NormalTask target : targets)
			assertEquals(pasted, f.value(target));
	}

	private static boolean text(String fieldId) {
		return fieldId.startsWith("Field.customText");
	}

	private static final class Fixture {
		final DataFactoryUndoController undo = new DataFactoryUndoController();
		final Project project = Project.createProject(ResourcePool.createRourcePool("blank-undo", undo), undo);
		final NodeModel model;
		final Field field;

		Fixture(String fieldId) {
			project.initialize(false, false);
			model = project.getTaskModel();
			field = Configuration.getFieldFromId(fieldId);
		}

		NormalTask task(String name) {
			NormalTask task = project.createScriptedTask();
			task.setName(name);
			return task;
		}

		Object value(NormalTask task) {
			return field.getValue(model.search(task), model, sheet());
		}

		FieldContext sheet() {
			FieldContext context = new FieldContext();
			context.setTaskSheetUpdate(true);
			return context;
		}
	}
}
