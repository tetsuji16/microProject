package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.io.*;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.configuration.Configuration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.ui.dialog.*;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.RibbonGuiSupport;

/** The displayed options are private until OK, even across tab switches and another edit. */
class InformationCheckboxGuiAcceptanceTest {
    @ParameterizedTest @ValueSource(booleans={false,true})
    @GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
    void checkboxDraftsStayPrivateUntilAccepted(boolean resource) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        try (var fixture=RibbonCommandGuiFixture.open(2)) {
            var project=fixture.manager.getCurrentFrame().getProject();
            var task=project.getTasks().iterator().next();
            String originalName=task.getName();
            var person=project.getResourcePool().getResourceList().stream()
                .filter(r->"Ribbon acceptance resource 1".equals(r.getName())).findFirst().orElseThrow();
            var ids=resource ? List.of("Field.generic") : List.of("Field.effortDriven","Field.ignoreResourceCalendar");
            Object owner=resource?person:task;
            var fields=new FieldComponentMap(owner);
            var initial=ids.stream().map(id -> (Boolean)Configuration.getFieldFromId(id).getValue(fields,null)).toList();
            var undo=project.getUndoController();
            for (String ending : List.of("cancel","escape","close","ok")) {
                if (resource) {
                    var resources=fixture.showCommand("RibbonResources");
                    if(!fixture.isSelected(resources)) RibbonGuiSupport.clickSplitPrimary(fixture.robot,resources);
                    GuiAcceptanceSupport.await(()->fixture.manager.getCurrentFrame().getActiveTopView() instanceof com.microproject.ui.view.views.ResourceView,"resource sheet unavailable");
                    fixture.clickRow(0); fixture.click(fixture.showCommand("RibbonResourceInformation"));
                } else SwingUtilities.invokeAndWait(()->fixture.manager.doInformationDialog(task,false));
                GuiAcceptanceSupport.await(()->window(resource)!=null,"coordinator did not open the requested dialog");
                var d=window(resource);
                SwingUtilities.invokeAndWait(()->{undo.discardAllEdits(); project.setDirty(false);project.setGroupDirty(false);});
                try {
                    var tabs=find(d,JTabbedPane.class,null);
                    int target=tabs.indexOfTab(Messages.getString(resource?"ResourceInformationDialog.General":"TaskInformationDialog.Advanced"));
                    assertTrue(target>=0);
                    SwingUtilities.invokeAndWait(()->tabs.setSelectedIndex(target));
                    for (var id:ids) {
                        var field=Configuration.getFieldFromId(id);
                        var box=find(tabs.getSelectedComponent(),JCheckBox.class,field.getName());
                        assertNotNull(box,id); fixture.click(box);
                        assertEquals(!initial.get(ids.indexOf(id)),box.isSelected(),id);
                        assertEquals(initial.get(ids.indexOf(id)),field.getValue(fields,null),"pending "+id);
                    }
                    SwingUtilities.invokeAndWait(()->{tabs.setSelectedIndex(target==0?1:0);tabs.setSelectedIndex(target);});
                    for(var id:ids) assertEquals(!initial.get(ids.indexOf(id)),
                        find(tabs.getSelectedComponent(),JCheckBox.class,Configuration.getFieldFromId(id).getName()).isSelected());
                    assertFalse(undo.canUndo()); assertFalse(project.needsSaving(),"editing a private option dirtied the project");
                    if (!resource && ending.equals("ok")) {
                        SwingUtilities.invokeAndWait(()->tabs.setSelectedIndex(tabs.indexOfTab(Messages.getString("TaskInformationDialog.General"))));
                        var name=find(tabs.getSelectedComponent(),JTextField.class,originalName);
                        assertNotNull(name);fixture.click(name);
                        fixture.robot.keyPress(KeyEvent.VK_CONTROL);fixture.robot.keyPress(KeyEvent.VK_A);
                        fixture.robot.keyRelease(KeyEvent.VK_A);fixture.robot.keyRelease(KeyEvent.VK_CONTROL);
                        fixture.robot.keyPress(KeyEvent.VK_Z);fixture.robot.keyRelease(KeyEvent.VK_Z);
                        fixture.robot.keyPress(KeyEvent.VK_TAB);fixture.robot.keyRelease(KeyEvent.VK_TAB);
                        GuiAcceptanceSupport.await(()->"z".equals(task.getName()),"normal focus-verified Name edit did not apply");
                    }
                    if(ending.equals("escape")) {fixture.robot.keyPress(KeyEvent.VK_ESCAPE);fixture.robot.keyRelease(KeyEvent.VK_ESCAPE);}
                    else if(ending.equals("close")) SwingUtilities.invokeAndWait(()->d.dispatchEvent(new WindowEvent(d,WindowEvent.WINDOW_CLOSING)));
                    else fixture.click(GuiAcceptanceSupport.findShowingButtonByText(d,Messages.getString(ending.equals("ok")?"ButtonText.OK":"ButtonText.Cancel")));
                    GuiAcceptanceSupport.await(()->!d.isShowing(),"dialog did not close: "+ending);
                    for(var id:ids) assertEquals(ending.equals("ok")?!initial.get(ids.indexOf(id)):initial.get(ids.indexOf(id)),
                        Configuration.getFieldFromId(id).getValue(fields,null),id);
                    if (!ending.equals("ok")) {
                        assertFalse(project.needsSaving()); assertFalse(undo.canUndo()); assertFalse(undo.canRedo());
                    } else {
                        assertTrue(undo.canUndo()); SwingUtilities.invokeAndWait(undo::undo);
                        for(var id:ids)assertEquals(initial.get(ids.indexOf(id)),Configuration.getFieldFromId(id).getValue(fields,null));
                        if(!resource) assertEquals(originalName,task.getName());
                        assertFalse(undo.canUndo(),"OK must be a single edit"); SwingUtilities.invokeAndWait(undo::redo);
                        if(!resource) assertEquals("z",task.getName());
                        var bytes=new ByteArrayOutputStream(); var mpo=new MpoFileImporter(); assertTrue(mpo.saveProject(project,bytes));
                        var loaded=mpo.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
                        var round=new FieldComponentMap(resource?ResourcePool.findResourceByName(person.getName(),loaded.getResourcePool()):loaded.findByUniqueId(task.getUniqueId()));
                        for(var id:ids)assertEquals(!initial.get(ids.indexOf(id)),Configuration.getFieldFromId(id).getValue(round,null));
                    }
                } finally { SwingUtilities.invokeAndWait(()->d.setVisible(false)); }
            }
        }
    }
    private static InformationDialog window(boolean resource) {
        return java.util.Arrays.stream(Window.getWindows()).filter(w -> w.isShowing() &&
            (resource?w instanceof ResourceInformationDialog:w instanceof TaskInformationDialog))
            .map(w -> (InformationDialog)w).findFirst().orElse(null);
    }

    @org.junit.jupiter.api.Test
    @GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
    void staleTaskWindowCannotAcceptDuringRetargetCloseSessionOrSaveAs() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        try(var fixture=RibbonCommandGuiFixture.open(2)) {
            var manager=fixture.manager;
            var a=manager.getCurrentFrame().getProject(); var first=a.getTasks().iterator().next();
            var undoB=new com.microproject.undo.DataFactoryUndoController();
            var b=com.microproject.model.task.Project.createProject(ResourcePool.createRourcePool("peer",undoB),undoB);
            b.initialize(false,false);var other=b.createScriptedTask();other.setName("Other document");
            var generic=Configuration.getFieldFromId("Field.ignoreResourceCalendar");
            var ref=new FieldComponentMap(first);
            var original=(Boolean)generic.getValue(ref,null);
            SwingUtilities.invokeAndWait(()->manager.doInformationDialog(first,false));
            GuiAcceptanceSupport.await(()->window(false)!=null,"Task Information not open");
            var d=window(false); var tabs=find(d,JTabbedPane.class,null);
            SwingUtilities.invokeAndWait(()->tabs.setSelectedIndex(tabs.indexOfTab(Messages.getString("TaskInformationDialog.Advanced"))));
            fixture.click(find(tabs.getSelectedComponent(),JCheckBox.class,generic.getName()));
            String title=d.getTitle();
            boolean batch=com.microproject.util.Environment.isBatchMode();
            var initialIdentity=a.getOpenedFileIdentity();var session=a.getCollaborationSession();
            try {
                com.microproject.util.Environment.setBatchMode(true); // don't display a modal warning during rejected OK
                SwingUtilities.invokeAndWait(()->{manager.addProjectFrame(b);manager.doInformationDialog(other,false);});
                assertEquals(title,d.getTitle(),"must not present A as B");
                SwingUtilities.invokeAndWait(d::onOk);
                assertTrue(d.isShowing());assertEquals(original,generic.getValue(ref,null));
                assertFalse((Boolean)generic.getValue(new FieldComponentMap(other),null));
                SwingUtilities.invokeAndWait(()->manager.addProjectFrame(a));
                manager.getProjectFactory().addClosingProject(a.getUniqueId());
                try { SwingUtilities.invokeAndWait(d::onOk);assertTrue(d.isShowing());assertEquals(original,generic.getValue(ref,null)); }
                finally {manager.getProjectFactory().removeClosingProject(a.getUniqueId());}
                a.setOpenedFileIdentity(new com.microproject.util.OpenProjectFileIdentity(java.nio.file.Path.of("new-location.mpo")));
                SwingUtilities.invokeAndWait(d::onOk);assertTrue(d.isShowing());assertEquals(original,generic.getValue(ref,null));
                a.setOpenedFileIdentity(initialIdentity);
                a.setCollaborationSession(new com.microproject.collaboration.CollaborationSession(a,"new-session.mpo","peer"));
                SwingUtilities.invokeAndWait(d::onOk);assertTrue(d.isShowing());assertEquals(original,generic.getValue(ref,null));
            } finally {
                a.setCollaborationSession(session);a.setOpenedFileIdentity(initialIdentity);com.microproject.util.Environment.setBatchMode(batch);
                SwingUtilities.invokeAndWait(()->d.setVisible(false));
            }
        }
    }
    private static <T> T find(Component root,Class<T> type,String text) {
        if(type.isInstance(root) && (text==null || root instanceof AbstractButton b && text.equals(b.getText()) || root instanceof JTextField input && text.equals(input.getText())))return type.cast(root);
        if(root instanceof Container c)for(var child:c.getComponents()){T found=find(child,type,text);if(found!=null)return found;}
        return null;
    }
}
