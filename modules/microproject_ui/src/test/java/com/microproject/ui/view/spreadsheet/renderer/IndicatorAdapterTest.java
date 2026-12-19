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
package com.microproject.ui.view.spreadsheet.renderer;

import static org.junit.jupiter.api.Assertions.*;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class IndicatorAdapterTest {
    @Test
    void taskFieldKeepsTheModelAndRendersNotes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var undo = new DataFactoryUndoController();
            var pool = ResourcePool.createRourcePool("indicators", undo);
            var project = Project.createProject(pool, undo);
            project.initialize(false, false);
            var task = new NormalTask(project);
            project.connectTask(task);
            task.setNotes("inspection");
            Object value = Configuration.getFieldFromId("Field.indicators").getValue(task);
            assertSame(task, value);
            var renderer = new TaskIndicatorsComponent();
            assertTrue(renderer.acceptValue(value));
            assertFalse(ResourceIndicatorsComponent.acceptResource(value));
            var panel = new JPanel();
            var text = new StringBuilder();
            renderer.setIndicators(value, panel, text, false, false);
            assertEquals(1, panel.getComponentCount());
            assertSame(renderer.notes, panel.getComponent(0));
            assertEquals(java.text.MessageFormat.format(Messages.format("Format.join", Messages.getString("TaskIndicatorsComponent.Notes"),
                    "inspection") + "'<br>", new Object[0]), text.toString());
        });
    }

    @Test
    void resourceFieldKeepsTheModelAndRendersTeamMembership() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var resource = new ResourceImpl() {
                @Override public boolean isInTeam() { return true; }
                @Override public boolean isUser() { return false; }
            };
            Object value = Configuration.getFieldFromId("Field.indicators").getValue(resource);
            assertSame(resource, value);
            var renderer = new ResourceIndicatorsComponent();
            assertTrue(renderer.acceptValue(value));
            assertFalse(TaskIndicatorsComponent.acceptTask(value));
            var panel = new JPanel();
            var text = new StringBuilder();
            renderer.setIndicators(value, panel, text, true, true);
            assertEquals(1, panel.getComponentCount());
            assertSame(renderer.team, panel.getComponent(0));
            assertEquals(Messages.getString("ResourceIndicatorsComponent.ThisResourceIsOnTheProjectTeam"),
                    text.toString());
        });
    }
}
