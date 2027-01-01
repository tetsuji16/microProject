/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;
import static org.junit.jupiter.api.Assertions.*;
import java.awt.BorderLayout;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Map;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.view.views.CriticalChainGraphScene;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
class CcpmPrivacyDisplayTest {
 @Test void maskBeforeOrAfterOpeningStatusMustHideNames() throws Exception {
  SwingUtilities.invokeAndWait(() -> {
   var undo=new DataFactoryUndoController();
   var pool=ResourcePool.createRourcePool("PrivatePool",undo);
   pool.setLocal(true);
   var p=Project.createProject(pool,undo);
   p.initialize(false,false);
   long start=java.time.Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();
   p.setStartDate(start);
   var r=pool.newResourceInstance();r.setName("SecretResource");
   r.setBookingTypeKind(com.microproject.model.resource.BookingType.Kind.COMMITTED);
   for(String name: List.of("SecretTaskAlpha","SecretTaskBeta")) {
     var task=(com.microproject.model.task.NormalTask)p.createLocalTaskNode(null).getImpl();
     task.setName(name);task.getCurrentSchedule().setStart(start);task.setDuration(name.endsWith("Alpha")?32*3600000L:8*3600000L);
     if(name.endsWith("Alpha"))task.setPriority(900);
     com.microproject.model.assignment.AssignmentService.getInstance().newAssignment(task,r,1.0,0L,this);
   }
   p.recalculate();
   var service = new CriticalChainService();
   var options=service.settings(p);options.setEnabled(true);
   var analysis=service.preview(p,null,options);
   assertFalse(analysis.levelingPlan().changes().isEmpty());
   var target=analysis.levelingPlan().changes().getFirst().task();
   var graph=new CriticalChainGraphPanel(p); graph.setAnalysis(analysis); graph.setSize(graph.getPreferredSize());
   var scene=CriticalChainGraphScene.from(p,analysis);
   var rect=scene.node("task:"+target.getUniqueId()).bounds();
   var event=new MouseEvent(graph,MouseEvent.MOUSE_MOVED,0,0,rect.x()+10,rect.y()+10,0,false);
   int[] unmaskedPixels=pixels(graph,rect);
   var receipt=new CcpmRelatedTasks(p, analysis);
   var entry=receipt.related("task:"+target.getUniqueId()).getFirst();
   var impact=new CriticalChainImpactPanel(analysis,Map.of(),p.getTaskList(),task->true);
   var combo=(JComboBox<?>)((BorderLayout)impact.getLayout()).getLayoutComponent(BorderLayout.CENTER);
   assertTrue(entry.toString().contains("SecretTask"));
   assertTrue(entry.toString().contains("SecretResource"));
   assertTrue(graph.getToolTipText(event).contains("SecretTask"));
   assertTrue(combo.getToolTipText().contains("SecretTask"));
   long revision=p.getMutationState().revision();
   boolean dirty=p.needsSaving(), canUndo=p.getUndoController().canUndo();
   long startBefore=target.getStart();
   assertTrue(PrivacyDisplayMode.toggle(p));
   try {
    String expected=PrivacyDisplayMode.taskName(p,target);
    assertFalse(expected.contains("Secret"));
    assertTrue(entry.toString().contains(expected));
    assertTrue(entry.toString().contains(PrivacyDisplayMode.resourceName(p,r)));
    assertFalse(entry.toString().contains("Secret"));
    assertFalse(graph.getToolTipText(event).contains("Secret"));
    assertTrue(graph.getToolTipText(event).contains(expected));
    assertFalse(java.util.Arrays.equals(unmaskedPixels,pixels(graph,rect)), "rendered title changes");
    var rendered=render(combo);
    assertFalse(rendered.contains("Secret"));
    assertFalse(combo.getToolTipText().contains("Secret"));
    assertFalse(combo.getSelectedItem().toString().contains("Secret"));
    assertFalse(CriticalChainGraphScene.from(p,analysis).node("task:"+target.getUniqueId()).title().contains("Secret"));
    assertFalse(receipt.related("task:"+target.getUniqueId()).getFirst().toString().contains("Secret"));
    var newImpact=new CriticalChainImpactPanel(p,analysis,Map.of(),p.getTaskList(),task->true);
    var newCombo=(JComboBox<?>)((BorderLayout)newImpact.getLayout()).getLayoutComponent(BorderLayout.CENTER);
    assertFalse(newCombo.getToolTipText().contains("Secret"));
    assertFalse(PrivacyDisplayMode.resourceLabel(p,"SecretUnknownOrRetired").contains("Secret"));
    assertTrue(PrivacyDisplayMode.resourceLabel(p,r.getName()).contains("Resource"));
    var otherUndo=new DataFactoryUndoController();
    var other=Project.createProject(ResourcePool.createRourcePool("Other",otherUndo),otherUndo);
    other.initialize(false,false);
    assertEquals("OtherSecret",PrivacyDisplayMode.resourceLabel(other,"OtherSecret"));
    assertFalse(PrivacyDisplayMode.isMasked(other));
    assertEquals("SecretResource",r.getName());
    assertEquals(revision,p.getMutationState().revision());
    assertEquals(dirty,p.needsSaving());
    assertEquals(canUndo,p.getUndoController().canUndo());
    assertEquals(startBefore,target.getStart());
   } finally { assertFalse(PrivacyDisplayMode.toggle(p)); }
   assertTrue(entry.toString().contains("SecretTask"));
   assertTrue(entry.toString().contains("SecretResource"));
   assertTrue(graph.getToolTipText(event).contains("SecretTask"));
   assertTrue(combo.getToolTipText().contains("SecretTask"));
   assertArrayEquals(unmaskedPixels,pixels(graph,rect),"unmask restores exact rendered title");
  });
 }
 @SuppressWarnings({"rawtypes","unchecked"})
 private static String render(JComboBox combo) {
  var label=combo.getRenderer().getListCellRendererComponent(new javax.swing.JList(),combo.getSelectedItem(),0,false,false);
  return ((javax.swing.JLabel)label).getText();
 }
 private static int[] pixels(CriticalChainGraphPanel graph,CriticalChainGraphScene.Bounds bounds) {
  var image=new java.awt.image.BufferedImage(graph.getWidth(),graph.getHeight(),java.awt.image.BufferedImage.TYPE_INT_RGB);
  var g=image.createGraphics();
  try {graph.paint(g);} finally {g.dispose();}
  return image.getRGB(bounds.x()+5,bounds.y()+6,bounds.width()-10,18,null,0,bounds.width()-10);
 }
 @Test void staleAsyncAnalysisCannotCreateNavigationReceipt() throws Exception {
  SwingUtilities.invokeAndWait(() -> {
   var undo=new DataFactoryUndoController();
   var p=Project.createProject(ResourcePool.createRourcePool("analysis",undo),undo);
   p.initialize(false,false);
   var task=p.createScriptedTask();task.setName("A");p.recalculate();
   var service=new CriticalChainService();
   var settings=service.settings(p);settings.setEnabled(true);
   service.apply(p,null,settings);
   var pending=service.prepareAnalysis(p);
   assertNotNull(pending);
   var work=pending.work().compute();
   var receipt=CriticalChainStatusDialogBox.finishNavigation(p,service,pending,work);
   assertNotNull(receipt);
   assertSame(task,receipt.resolve(p,task));
   long old=p.getMutationState().revision();
   p.runModelMutation(markApplied->{task.setName("A revised");markApplied.run();return true;});
   assertTrue(p.getMutationState().revision()>old);
   assertNull(CriticalChainStatusDialogBox.finishNavigation(p,service,pending,work));
   assertNull(receipt.resolve(p,task));
   var next=service.prepareAnalysis(p);
   var fresh=CriticalChainStatusDialogBox.finishNavigation(p,service,next,next.work().compute());
   assertNotNull(fresh);
   assertSame(task,fresh.resolve(p,task));
  });
 }
}
