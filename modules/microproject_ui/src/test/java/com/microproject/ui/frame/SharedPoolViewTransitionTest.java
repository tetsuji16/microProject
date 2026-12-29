/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;
import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.*;
import java.awt.Component;
import java.awt.Container;
import javax.swing.JTextField;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.Project;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
class SharedPoolViewTransitionTest {
 @org.junit.jupiter.api.extension.RegisterExtension final com.microproject.testsupport.OpenedProjectContext opened=new com.microproject.testsupport.OpenedProjectContext();
 @Test void alreadyOpenResourceSheetsFollowCommittedSharedPool(@TempDir Path temp) throws Exception {
  try(var f=new HeadlessDocumentFixture("Task")){
   var undo=new DataFactoryUndoController();var peer=Project.createProject(ResourcePool.createRourcePool("Pool owner",undo),undo);peer.initialize(false,false);peer.setName("Pool owner");
   var old=f.project.getResourcePool();var newPool=peer.getResourcePool();assertNotSame(old,newPool);
   var local=old.createScriptedResource();local.setName("Local engineer");old.setResourceUniqueId(local,1001);
   var remote=newPool.createScriptedResource();remote.setName("Pool engineer");newPool.setResourceUniqueId(remote,2001);
   f.project.setFileName(temp.resolve("sharer.mpo").toString());peer.setFileName(temp.resolve("pool.mpo").toString());
   save(f.project);save(peer);f.project.setGroupDirty(false);peer.setGroupDirty(false);
   var ref=new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
   HeadlessDocumentFixture.onEdt(()->{
    var p=f.manager.addProjectFrame(peer);ref.set(p);
   });
   HeadlessDocumentFixture.onEdt(()->{
    ref.get().activateResourceView();f.manager.setCurrentFrame(f.frame);f.frame.activateResourceView();
   });
   HeadlessDocumentFixture.onEdt(()->{
    assertTrue(f.frame.getActiveTopView().showsResources());assertTrue(ref.get().getActiveTopView().showsResources());
    assertEquals(List.of("Local engineer"),names(f.frame.getActiveSpreadSheet()));assertEquals(List.of("Pool engineer"),names(ref.get().getActiveSpreadSheet()));
    f.frame.getActiveSpreadSheet().changeSelection(0,1,false,false);f.frame.toggleInformationPane();
    assertNotNull(input(f.frame));
    // Actual model service called by the Share Resources ribbon action, after successful save and policy selection.
    SharedResourcePoolService.getInstance().share(f.project,peer,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
    f.project.setDirty(true);f.frame.repaint();
    assertSame(newPool,f.project.getResourcePool());assertEquals(Set.of("Local engineer","Pool engineer"),newPool.getResourceList().stream().map(Resource::getName).collect(java.util.stream.Collectors.toSet()));
   });
   HeadlessDocumentFixture.onEdt(()->{});
   HeadlessDocumentFixture.onEdt(()->{
    var actualSharer=names(f.frame.getActiveSpreadSheet());var actualOwner=names(ref.get().getActiveSpreadSheet());
    f.frame.activateGanttView();f.frame.activateResourceView();var afterReuse=names(f.frame.getActiveSpreadSheet());
    assertAll(()->assertEquals(Set.of("Local engineer","Pool engineer"),new HashSet<>(actualSharer),"already open sharer sheet must show current shared resources"),
              ()->assertEquals(Set.of("Local engineer","Pool engineer"),new HashSet<>(actualOwner),"already open owner sheet must include transferred resource"),
              ()->assertEquals(Set.of("Local engineer","Pool engineer"),new HashSet<>(afterReuse),"reopening view must not retain old pool"),
              ()->assertSame(newPool.getResourceOutline(),f.project.getResourceModel(),"project's visible resource model must belong to current pool"));
   });
  }
 }

 @Test void openEditorRequiresSaveBeforeTransferAndNewViewUsesCurrentHistory(@TempDir Path temp) throws Exception {
  try(var f=new HeadlessDocumentFixture("Task")){
   var undo=new DataFactoryUndoController();var peer=Project.createProject(ResourcePool.createRourcePool("Pool owner",undo),undo);peer.initialize(false,false);peer.setName("Pool owner");
   var old=f.project.getResourcePool();var pool=peer.getResourcePool();
   var local=old.createScriptedResource();local.setName("Local engineer");old.setResourceUniqueId(local,1001);
   var remote=pool.createScriptedResource();remote.setName("Pool engineer");pool.setResourceUniqueId(remote,2001);
   f.project.setFileName(temp.resolve("sharer.mpo").toString());peer.setFileName(temp.resolve("pool.mpo").toString());save(f.project);save(peer);clean(f.project);clean(peer);
   var ref=new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
   HeadlessDocumentFixture.onEdt(()->ref.set(f.manager.addProjectFrame(peer)));
   HeadlessDocumentFixture.onEdt(()->{ref.get().activateResourceView();f.manager.setCurrentFrame(f.frame);f.frame.activateResourceView();});
   HeadlessDocumentFixture.onEdt(()->{
    assertEquals(LinkedProjectCommandActions.PoolChangeAdmission.READY,LinkedProjectCommandActions.preparePoolChange(f.manager,f.project,peer,old,pool));
    var sheet=ref.get().getActiveSpreadSheet();var editor=editName(sheet,remote);
    editor.setText("Pool engineer changed");assertEquals("Pool engineer",remote.getName());assertTrue(sheet.isEditing());
    assertEquals(LinkedProjectCommandActions.PoolChangeAdmission.SAVE_REQUIRED,LinkedProjectCommandActions.preparePoolChange(f.manager,f.project,peer,old,pool));
    assertEquals("Pool engineer changed",remote.getName());assertFalse(sheet.isEditing());assertSame(old,f.project.getResourcePool());
    assertEquals(List.of("Local engineer"),names(f.frame.getActiveSpreadSheet()));assertEquals(List.of("Pool engineer changed"),names(sheet));
   });
   save(peer);clean(peer);clean(f.project);
   HeadlessDocumentFixture.onEdt(()->{
    assertEquals(LinkedProjectCommandActions.PoolChangeAdmission.READY,LinkedProjectCommandActions.preparePoolChange(f.manager,f.project,peer,old,pool));
    SharedResourcePoolService.getInstance().share(f.project,peer,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
   });
   HeadlessDocumentFixture.onEdt(()->{});
   HeadlessDocumentFixture.onEdt(()->{
    assertSame(peer.getUndoController(),f.frame.getUndoController());var sheet=f.frame.getActiveSpreadSheet();var editor=editName(sheet,remote);
    editor.setText("Shared engineer");assertTrue(sheet.getCellEditor().stopCellEditing());
    assertEquals("Shared engineer",remote.getName());assertEquals("Local engineer",local.getName());
    assertEquals(Set.of("Local engineer","Shared engineer"),new HashSet<>(names(sheet)));
    assertEquals(Set.of("Local engineer","Shared engineer"),new HashSet<>(names(ref.get().getActiveSpreadSheet())));
   });
  }
 }

 @Test void saveReopenKeepsResourcesAndAssignment(@TempDir Path temp) throws Exception {
  try(var f=new HeadlessDocumentFixture("Local task")){
   var undo=new DataFactoryUndoController();var peer=Project.createProject(ResourcePool.createRourcePool("Pool owner",undo),undo);peer.initialize(false,false);peer.setName("Pool owner");
   var old=f.project.getResourcePool();var pool=peer.getResourcePool();
   var local=old.createScriptedResource();local.setName("Local engineer");old.setResourceUniqueId(local,1101);
   var remote=pool.createScriptedResource();remote.setName("Pool engineer");pool.setResourceUniqueId(remote,2201);
   var assignment=com.microproject.model.assignment.AssignmentService.getInstance().newAssignment(f.task(0),local,1.0D,0L,this,false);
   f.project.setFileName(temp.resolve("sharer.mpo").toString());peer.setFileName(temp.resolve("pool.mpo").toString());save(f.project);save(peer);clean(f.project);clean(peer);
   SharedResourcePoolService.getInstance().share(f.project,peer,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
   assertSame(local,assignment.getResource());save(f.project);save(peer);
   var reader=new MpoFileImporter();Project reopenedSharer,reopenedOwner;
   try(var in=Files.newInputStream(Path.of(f.project.getFileName()))){reopenedSharer=opened.open(reader.loadProject(in));}
   try(var in=Files.newInputStream(Path.of(peer.getFileName()))){reopenedOwner=opened.open(reader.loadProject(in));}
   reopenedSharer.setFileName(f.project.getFileName());reopenedOwner.setFileName(peer.getFileName());
   assertNotNull(reopenedSharer.getSharedResourcePoolFile());
   assertTrue(SharedResourcePoolService.getInstance().resolve(reopenedSharer,List.of(reopenedSharer,reopenedOwner)));
   var reopenedPool=reopenedOwner.getResourcePool();assertSame(reopenedPool,reopenedSharer.getResourcePool());
   assertEquals(Set.of("Local engineer","Pool engineer"),new HashSet<>(reopenedPool.getResourceList().stream().map(Resource::getName).toList()));
   assertEquals(2,reopenedPool.getResourceList().size());
   var task=reopenedSharer.getTaskList().stream().filter(t->"Local task".equals(t.getName())).findFirst().orElseThrow();
   var restored=(com.microproject.model.assignment.Assignment)((com.microproject.model.task.NormalTask)task).getAssignments().stream().filter(a->a instanceof com.microproject.model.assignment.Assignment ass&&!ass.isDefault()).findFirst().orElseThrow();
   assertSame(reopenedPool.findById(1101),restored.getResource());assertNotNull(reopenedSharer.getResourceModel().search(restored.getResource()));
  }
 }


 @Test void occupiedSourceRefusesBeforeSettlingAnyLiveThreeDocumentEditor(@TempDir Path temp) throws Exception {
  try(var f=new HeadlessDocumentFixture("Task")){
   Project first=f.project;
   var bUndo=new DataFactoryUndoController();var sharer=Project.createProject(ResourcePool.createRourcePool("Sharer",bUndo),bUndo);sharer.initialize(false,false);sharer.setName("Sharer");
   var cUndo=new DataFactoryUndoController();var target=Project.createProject(ResourcePool.createRourcePool("Different pool",cUndo),cUndo);target.initialize(false,false);target.setName("Different pool");
   var old=first.getResourcePool();var next=target.getResourcePool();var resource=old.createScriptedResource();resource.setName("Original engineer");old.setResourceUniqueId(resource,601L);
   first.setFileName(temp.resolve("first.mpo").toString());sharer.setFileName(temp.resolve("sharer.mpo").toString());target.setFileName(temp.resolve("target.mpo").toString());
   save(first);save(sharer);save(target);clean(first);clean(sharer);clean(target);
   SharedResourcePoolService.getInstance().share(sharer,first,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
   var b=new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();var c=new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
   HeadlessDocumentFixture.onEdt(()->{b.set(f.manager.addProjectFrame(sharer));c.set(f.manager.addProjectFrame(target));});
   HeadlessDocumentFixture.onEdt(()->{f.frame.activateResourceView();f.manager.setCurrentFrame(b.get());b.get().activateResourceView();});
   HeadlessDocumentFixture.onEdt(()->{
    var sheet=b.get().getActiveSpreadSheet();var editor=editName(sheet,resource);editor.setText("Uncommitted editor");
    assertEquals(LinkedProjectCommandActions.PoolChangeAdmission.SOURCE_POOL_IN_USE,
      LinkedProjectCommandActions.preparePoolChange(f.manager,sharer,target,old,next));
    assertTrue(sheet.isEditing());assertEquals("Uncommitted editor",editor.getText());
    assertEquals("Original engineer",resource.getName());
    assertSame(old,sharer.getResourcePool());assertSame(old,first.getResourcePool());assertSame(next,target.getResourcePool());
    assertEquals(List.of("Original engineer"),names(f.frame.getActiveSpreadSheet()));
    sheet.getCellEditor().cancelCellEditing();
   });
  }
 }


 @Test void readOnlyTargetRefusesManualShareBeforeChangingPendingSourceEditor(@TempDir Path temp) throws Exception {
  try(var f=new HeadlessDocumentFixture("Task")){
   var undo=new DataFactoryUndoController();var peer=Project.createProject(ResourcePool.createRourcePool("Pool owner",undo),undo);peer.initialize(false,false);peer.setName("Pool owner");
   var source=f.project.getResourcePool();var target=peer.getResourcePool();
   var local=source.createScriptedResource();local.setName("Local engineer");source.setResourceUniqueId(local,701L);
   var remote=target.createScriptedResource();remote.setName("Read only engineer");target.setResourceUniqueId(remote,702L);
   f.project.setFileName(temp.resolve("sharer.mpo").toString());peer.setFileName(temp.resolve("pool.mpo").toString());save(f.project);save(peer);clean(f.project);clean(peer);
   peer.setReadOnly(true);
   var ref=new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
   HeadlessDocumentFixture.onEdt(()->ref.set(f.manager.addProjectFrame(peer)));
   HeadlessDocumentFixture.onEdt(()->{ref.get().activateResourceView();f.manager.setCurrentFrame(f.frame);f.frame.activateResourceView();});
   HeadlessDocumentFixture.onEdt(()->{
    var sheet=f.frame.getActiveSpreadSheet();var editor=editName(sheet,local);editor.setText("Pending name");
    assertEquals(LinkedProjectCommandActions.PoolChangeAdmission.READ_ONLY_OWNER,
      LinkedProjectCommandActions.preparePoolChange(f.manager,f.project,peer,source,target));
    assertTrue(sheet.isEditing());assertEquals("Pending name",editor.getText());
    assertEquals("Local engineer",local.getName());assertFalse(f.project.needsSaving());assertFalse(peer.needsSaving());
    assertEquals(1,source.getResourceList().size());assertEquals(1,target.getResourceList().size());
    assertSame(source,f.project.getResourcePool());assertSame(target,peer.getResourcePool());
    assertEquals(List.of("Read only engineer"),names(ref.get().getActiveSpreadSheet()));
    sheet.getCellEditor().cancelCellEditing();
   });
  }
 }

 @Test void targetEditedAfterSuccessfulPreflightMustNotBeMovedUntilSaved(@TempDir Path temp) throws Exception {
  try(var f=new HeadlessDocumentFixture("Task")){
   var undo=new DataFactoryUndoController();var peer=Project.createProject(ResourcePool.createRourcePool("Pool owner",undo),undo);peer.initialize(false,false);peer.setName("Pool owner");
   var source=f.project.getResourcePool();var target=peer.getResourcePool();
   var local=source.createScriptedResource();local.setName("Local engineer");source.setResourceUniqueId(local,991L);
   var remote=target.createScriptedResource();remote.setName("Pool engineer");target.setResourceUniqueId(remote,992L);
   f.project.setFileName(temp.resolve("sharer.mpo").toString());peer.setFileName(temp.resolve("pool.mpo").toString());save(f.project);save(peer);clean(f.project);clean(peer);
   var ref=new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
   HeadlessDocumentFixture.onEdt(()->ref.set(f.manager.addProjectFrame(peer)));
   HeadlessDocumentFixture.onEdt(()->{ref.get().activateResourceView();f.manager.setCurrentFrame(f.frame);f.frame.activateResourceView();});
   HeadlessDocumentFixture.onEdt(()->assertEquals(LinkedProjectCommandActions.PoolChangeAdmission.READY,LinkedProjectCommandActions.preparePoolChange(f.manager,f.project,peer,source,target)));
   // Another real editor accepts an edit after the user command's preflight.
   HeadlessDocumentFixture.onEdt(()->{var sheet=ref.get().getActiveSpreadSheet();editName(sheet,remote).setText("Unsaved change");assertTrue(sheet.getCellEditor().stopCellEditing());assertTrue(peer.needsSaving());});
   byte[] sourceBytes=Files.readAllBytes(Path.of(f.project.getFileName())), targetBytes=Files.readAllBytes(Path.of(peer.getFileName()));
   HeadlessDocumentFixture.onEdt(()->{
    long sourceRevision=source.getCoordinationRevision(), targetRevision=target.getCoordinationRevision();
    var oldUndo=f.project.getUndoController().nextEdit(true);var peerUndo=peer.getUndoController().nextEdit(true);
    assertNotNull(peerUndo,"the concurrent accepted resource edit has history");
    var result=SharedResourcePoolService.getInstance().shareIfCurrent(f.project,peer,source,target,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
    assertEquals(SharedResourcePoolService.ShareAdmission.SAVE_REQUIRED,result);
    assertSame(source,f.project.getResourcePool());assertEquals(1,target.getResourceList().size());
    assertEquals("Unsaved change",remote.getName());assertTrue(peer.needsSaving());assertFalse(f.project.needsSaving());
    assertEquals(sourceRevision,source.getCoordinationRevision());assertEquals(targetRevision,target.getCoordinationRevision());
    assertSame(oldUndo,f.project.getUndoController().nextEdit(true));assertSame(peerUndo,peer.getUndoController().nextEdit(true));
    assertEquals(List.of("Local engineer"),names(f.frame.getActiveSpreadSheet()));
    assertEquals(List.of("Unsaved change"),names(ref.get().getActiveSpreadSheet()));
   });
   assertArrayEquals(sourceBytes,Files.readAllBytes(Path.of(f.project.getFileName())));
   assertArrayEquals(targetBytes,Files.readAllBytes(Path.of(peer.getFileName())));
  }
 }

 private static void clean(Project project){project.setDirty(false);project.setGroupDirty(false);}
 private static com.microproject.ui.view.spreadsheet.renderer.NameCellComponent editName(SpreadSheet sheet,Resource resource){
  int row=-1,col=-1;for(int r=0;r<sheet.getRowCount();r++){var n=sheet.getNodeAtViewRow(r);if(n!=null&&n.getImpl()==resource)row=r;}
  var model=(com.microproject.ui.view.spreadsheet.SpreadSheetModel)sheet.getModel();for(int c=0;c<sheet.getColumnCount();c++){var field=model.getFieldInColumn(sheet.convertColumnIndexToModel(c));if(field!=null&&"Field.name".equals(field.getId()))col=c;}
  assertTrue(row>=0&&col>=0);assertTrue(sheet.editCellAt(row,col));return assertInstanceOf(com.microproject.ui.view.spreadsheet.renderer.NameCellComponent.class,sheet.getEditorComponent());
 }
 private static void save(Project p)throws Exception{var out=new ByteArrayOutputStream();assertTrue(new MpoFileImporter().saveProject(p,out));Files.write(Path.of(p.getFileName()),out.toByteArray());}
 private static List<String> names(SpreadSheet s){var r=new ArrayList<String>();for(int i=0;i<s.getRowCount();i++){var n=s.getNodeAtViewRow(i);if(n!=null&&n.getImpl() instanceof Resource res)r.add(res.getName());}return r;}
 private static JTextField input(Component root){if(root instanceof JTextField f&&"informationPane.name".equals(f.getName()))return f;if(root instanceof Container c)for(var child:c.getComponents()){var found=input(child);if(found!=null)return found;}return null;}
}
