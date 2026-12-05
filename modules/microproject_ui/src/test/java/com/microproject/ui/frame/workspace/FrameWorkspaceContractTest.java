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
package com.microproject.ui.frame.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;

import javax.swing.ImageIcon;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.ui.frame.workspace.NamedFrame;
import com.microproject.ui.frame.workspace.NamedFrameEvent;
import com.microproject.ui.frame.workspace.NamedFrameListener;
import com.microproject.ui.frame.workspace.Workspace;
import com.microproject.workspace.WorkspaceSetting;

class FrameWorkspaceContractTest {

    @Test
    void frameHolderContractGettersAndSetters() throws Exception {
        // GraphicManager is the product FrameHolder: it returns itself and ignores setGraphicManager.
        GraphicManager manager = new GraphicManager(new JPanel());
        GraphicManager another = new GraphicManager(new JPanel());
        try {
            FrameHolder holder = manager;
            assertSame(manager, holder.getGraphicManager(), "GraphicManager is its own graphic manager");
            holder.setGraphicManager(another);
            assertSame(manager, holder.getGraphicManager(), "GraphicManager.setGraphicManager is a no-op");

            // getFrameManager returns what setFrameManager stored
            FrameManager fm = new TestFrameManager();
            manager.setFrameManager(fm);
            assertSame(fm, holder.getFrameManager(), "getFrameManager returns the installed FrameManager");
            assertSame(fm, holder.getFrameManager(), "getFrameManager is stable");

            // A GraphicManager built on a FrameHolder container registers itself with that holder.
            BindingHolder container = new BindingHolder();
            GraphicManager bound = new GraphicManager(container);
            try {
                assertSame(bound, container.manager, "constructor binds the new manager to the FrameHolder container");
                assertSame(bound, GraphicManager.getInstance(container), "getInstance resolves through the FrameHolder");
            } finally {
                bound.cleanUp();
            }
        } finally {
            another.cleanUp();
            manager.cleanUp();
        }
    }

    private static final class BindingHolder extends JPanel implements FrameHolder {
        private static final long serialVersionUID = 1L;
        GraphicManager manager;

        @Override public FrameManager getFrameManager() { return null; }
        @Override public GraphicManager getGraphicManager() { return manager; }
        @Override public void setGraphicManager(GraphicManager manager) { this.manager = manager; }
    }

    private static class TestFrameManager implements FrameManager {
        @Override public void showFrame(NamedFrame frame) {}
        @Override public void addFrame(NamedFrame frame) {}
        @Override public void removeFrame(NamedFrame frame) {}
        @Override public Workspace getWorkspace() { return new Workspace(); }
        @Override public void activateFrame(NamedFrame frame) {}
        @Override public Component getSelectedFrame() { return null; }
        @Override public AbstractList getAllFrames() { return new AbstractList() {
            @Override public Object get(int index) { return null; }
            @Override public int size() { return 0; }
        }; }
        @Override public void setTabTitle(NamedFrame frame, String tabTitle) {}
        @Override public void update() {}
        @Override public void cleanUp() {}
        @Override public void restoreWorkspace(WorkspaceSetting setting, int context) {}
        @Override public WorkspaceSetting createWorkspace(int context) {
            return new WorkspaceSetting() {
                private static final long serialVersionUID = 1L;
            };
        }
    }

    @Test
    void namedFrameEventHoldsFrameReference() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NamedFrame frame = new TestNamedFrame("test-id", new ImageIcon());
            NamedFrameEvent event = new NamedFrameEvent(frame);
            assertSame(frame, event.getNamedFrame(), "NamedFrameEvent.getNamedFrame returns the constructor argument");
        });
    }

    @Test
    void namedFrameListenerNotificationPaths() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NamedFrame frame = new TestNamedFrame("test-id", new ImageIcon());
            List<String> notifications = new ArrayList<>();

            NamedFrameListener listener = new NamedFrameListener() {
                @Override
                public void namedFrameShown(NamedFrameEvent evt) {
                    notifications.add("shown:" + evt.getNamedFrame().getId());
                }

                @Override
                public void namedFrameActivated(NamedFrameEvent evt) {
                    notifications.add("activated:" + evt.getNamedFrame().getId());
                }

                @Override
                public void namedFrameTabShown(NamedFrameEvent evt) {
                    notifications.add("tabShown:" + evt.getNamedFrame().getId());
                }
            };

            frame.addNamedFrameListener(listener);

            // Fire each notification type
            frame.fireNamedFrameActivated(new NamedFrameEvent(frame));
            frame.fireNamedFrameTabShown(new NamedFrameEvent(frame));
            // Note: fireNamedFrameTabShown invokes namedFrameShown on listeners (current behavior)
            // namedFrameTabShown is not fired by any existing fire method

            assertEquals(2, notifications.size(), "Two notifications fired");
            assertTrue(notifications.contains("activated:test-id"), "namedFrameActivated path works");
            assertTrue(notifications.contains("shown:test-id"), "fireNamedFrameTabShown invokes namedFrameShown");

            frame.removeNamedFrameListener(listener);
            notifications.clear();
            frame.fireNamedFrameActivated(new NamedFrameEvent(frame));
            assertTrue(notifications.isEmpty(), "Removed listener receives no notifications");
        });
    }

    @Test
    void workspaceClassIdentityAndFields() throws Exception {
        // Fully qualified class name
        assertEquals("com.microproject.ui.frame.workspace.Workspace", Workspace.class.getName(),
                "Workspace fully qualified class name is fixed");

        // serialVersionUID
        Field uidField = Workspace.class.getDeclaredField("serialVersionUID");
        assertTrue(Modifier.isStatic(uidField.getModifiers()), "serialVersionUID is static");
        assertTrue(Modifier.isFinal(uidField.getModifiers()), "serialVersionUID is final");
        assertEquals(long.class, uidField.getType(), "serialVersionUID is long");
        uidField.setAccessible(true);
        assertEquals(-8443468269296437581L, uidField.get(null),
                "Workspace serialVersionUID is -8443468269296437581L");

        // Declared fields: only serialVersionUID (inherited from Container)
        Field[] declared = Workspace.class.getDeclaredFields();
        assertEquals(1, declared.length, "Workspace declares exactly one field (serialVersionUID)");
        assertEquals("serialVersionUID", declared[0].getName(), "The declared field is serialVersionUID");

        // Extends Container
        assertEquals(java.awt.Container.class, Workspace.class.getSuperclass(),
                "Workspace extends java.awt.Container");
    }

    @Test
    void workspaceSerializationRoundTrip() throws Exception {
        Workspace original = new Workspace();
        // Workspace has no custom state, but we verify the type survives round-trip

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(original);
        }

        byte[] data = baos.toByteArray();
        assertTrue(data.length > 0, "Serialized form is non-empty");

        ByteArrayInputStream bais = new ByteArrayInputStream(data);
        try (ObjectInputStream ois = new ObjectInputStream(bais)) {
            Object restored = ois.readObject();
            assertInstanceOf(Workspace.class, restored, "Deserialized object is a Workspace");
            assertEquals(Workspace.class, restored.getClass(), "Exact class identity preserved");
        }
    }

    @Test
    void namedFrameListenerInterfaceContract() throws Exception {
        // NamedFrameListener extends EventListener
        assertTrue(java.util.EventListener.class.isAssignableFrom(NamedFrameListener.class),
                "NamedFrameListener extends EventListener");

        // Three notification methods
        java.lang.reflect.Method[] methods = NamedFrameListener.class.getDeclaredMethods();
        assertEquals(3, methods.length, "NamedFrameListener declares exactly three methods");
        boolean hasShown = false, hasActivated = false, hasTabShown = false;
        for (java.lang.reflect.Method m : methods) {
            if (m.getName().equals("namedFrameShown") && m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == NamedFrameEvent.class) {
                hasShown = true;
            } else if (m.getName().equals("namedFrameActivated") && m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == NamedFrameEvent.class) {
                hasActivated = true;
            } else if (m.getName().equals("namedFrameTabShown") && m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == NamedFrameEvent.class) {
                hasTabShown = true;
            }
        }
        assertTrue(hasShown, "namedFrameShown(NamedFrameEvent) present");
        assertTrue(hasActivated, "namedFrameActivated(NamedFrameEvent) present");
        assertTrue(hasTabShown, "namedFrameTabShown(NamedFrameEvent) present");
    }

    @Test
    void frameHolderInterfaceContract() throws Exception {
        // FrameHolder declares three methods
        java.lang.reflect.Method[] methods = FrameHolder.class.getDeclaredMethods();
        assertEquals(3, methods.length, "FrameHolder declares exactly three methods");
        boolean hasGetFrameManager = false, hasGetGraphicManager = false, hasSetGraphicManager = false;
        for (java.lang.reflect.Method m : methods) {
            if (m.getName().equals("getFrameManager") && m.getParameterCount() == 0
                    && m.getReturnType() == FrameManager.class) {
                hasGetFrameManager = true;
            } else if (m.getName().equals("getGraphicManager") && m.getParameterCount() == 0
                    && m.getReturnType() == GraphicManager.class) {
                hasGetGraphicManager = true;
            } else if (m.getName().equals("setGraphicManager") && m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == GraphicManager.class
                    && m.getReturnType() == void.class) {
                hasSetGraphicManager = true;
            }
        }
        assertTrue(hasGetFrameManager, "getFrameManager() : FrameManager present");
        assertTrue(hasGetGraphicManager, "getGraphicManager() : GraphicManager present");
        assertTrue(hasSetGraphicManager, "setGraphicManager(GraphicManager) : void present");
    }

    private static final class TestNamedFrame extends NamedFrame {
        private TestNamedFrame(String id, ImageIcon icon) {
            super(id, icon);
        }
    }
}