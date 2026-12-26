package com.microproject.ui.dialog.util;

import static org.junit.jupiter.api.Assertions.*;

import com.microproject.configuration.Configuration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.swing.JCheckBox;
import javax.swing.SwingUtilities;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DialogCheckboxHistoryTest {
    @ParameterizedTest
    @ValueSource(strings={"Field.effortDriven", "Field.ignoreResourceCalendar", "Field.generic"})
    void refreshIsNotAnEditAndUserEditsParticipateInCancelUndoAndSave(String id) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var history = new DataFactoryUndoController();
            var project = Project.createProject(ResourcePool.createRourcePool("checkbox", history), history);
            project.initialize(false, false);
            boolean resource = id.equals("Field.generic");
            var task = project.createScriptedTask();
            var person = project.getResourcePool().createScriptedResource();
            person.setName("Checkbox owner");
            Object target = resource ? person : task;
            var fields = new FieldComponentMap(target);
            var field = Configuration.getFieldFromId(id);
            var box = (JCheckBox) fields.getComponent(id, 0);
            boolean original = (Boolean) field.getValue(fields, null);
            history.discardAllEdits();
            var cancelled = history.beginSession();
            box.doClick(0);
            assertEquals(!original, field.getValue(fields, null));
            assertTrue(cancelled.hasEdits());
            cancelled.rollback();
            assertEquals(original, field.getValue(fields, null));
            assertFalse(history.canUndo());
            assertFalse(history.canRedo());
            ComponentFactory.updateValueOfComponent(box, field, fields);
            box.setSelected(!original);
            ComponentFactory.updateValueOfComponent(box, field, fields);
            assertEquals(original, box.isSelected());
            assertFalse(history.canUndo());
            var accepted = history.beginSession();
            box.doClick(0);
            accepted.commit();
            history.undo();
            assertEquals(original, field.getValue(fields, null));
            history.redo();
            assertEquals(!original, field.getValue(fields, null));
            try {
                var bytes = new ByteArrayOutputStream();
                var mpo = new MpoFileImporter();
                assertTrue(mpo.saveProject(project, bytes));
                var reopened = mpo.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
                Object loaded = resource ? ResourcePool.findResourceByName("Checkbox owner", reopened.getResourcePool()) :
                    reopened.findByUniqueId(task.getUniqueId());
                assertNotNull(loaded);
                assertEquals(!original, field.getValue(new FieldComponentMap(loaded), null));
            } catch (Exception failure) { throw new AssertionError(failure); }
        });
    }
}
