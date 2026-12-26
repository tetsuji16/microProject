package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import com.microproject.configuration.Configuration;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.exchange.MpoFileImporter;

class ResourceInformationTextDraftsTest {
	private static Project project() {
		var undo=new DataFactoryUndoController();var p=Project.createProject(ResourcePool.createRourcePool("testing",undo),undo);p.initialize(false,false);return p;
	}
	@Test void conflictOrLostAdmissionPreservesBothPendingFieldsAndUnrelatedChanges() throws Exception {
		var p=project();var a=p.getResourcePool().createScriptedResource();a.setName("A");a.setNotes("old note");a.setInitials("old");
		p.setGroupDirty(false);p.getUndoController().discardAllEdits();
		var d=new ResourceInformationTextDrafts();
		assertTrue(d.stage(a,Configuration.getFieldFromId("Field.notes"),null,"old note","next note"));
		assertTrue(d.stage(a,Configuration.getFieldFromId("Field.initials"),null,"old","XX"));
		assertFalse(d.accept(a,this,()->false)); assertEquals("old note",a.getNotes());assertEquals("old",a.getInitials());
		a.setNotes("another editor"); // The second dialog wins first; switching admission cannot override it.
		assertFalse(d.accept(a,this,()->true));assertEquals("another editor",a.getNotes());assertEquals("old",a.getInitials());
		assertTrue(d.changed()); assertFalse(p.getUndoController().canUndo());d.clear();assertFalse(d.changed());
		assertEquals("another editor",a.getNotes());
		assertThrows(com.microproject.field.FieldParseException.class,() -> d.stage(a,Configuration.getFieldFromId("Field.notes"),null,"old note","stale buffer"));
		assertFalse(d.changed());assertEquals("another editor",a.getNotes());
	}
	@Test void multipleFieldsProduceOneUndoAndDoNotAcquireOrReleaseAnUnrelatedRealTaskLease(@TempDir Path dir) throws Exception {
		var p=project();var resource=p.getResourcePool().createScriptedResource();resource.setName("A");resource.setInitials("a");resource.setNotes("old");
		var task=p.createScriptedTask();task.setName("peer owned");
		var file=dir.resolve("leases.mpo");try(var os=Files.newOutputStream(file)){assertTrue(new MpoFileImporter().saveProject(p,os));}
		var local=new CollaborationSession(p,file.toString(),"normal");var peer=new CollaborationSession(null,file.toString(),"peer");
		try{
			local.start();peer.start();p.setCollaborationSession(local);assertTrue(peer.tryAcquireTaskLock(task));
			assertFalse(local.tryAcquireTaskLock(task));p.getUndoController().discardAllEdits();p.setGroupDirty(false);
			var d=new ResourceInformationTextDrafts();
			d.stage(resource,Configuration.getFieldFromId("Field.initials"),null,"a","z");d.stage(resource,Configuration.getFieldFromId("Field.notes"),null,"old","入力された日本語\nSecond line");
			assertFalse(p.needsSaving());assertFalse(p.getUndoController().canUndo());
			assertTrue(d.accept(resource,this,()->true));assertFalse(d.changed());assertTrue(p.getUndoController().canUndo());
			assertTrue(d.accept(resource,this,()->true),"redelivered acceptance with no pending state must be a no-op");
			assertEquals("z",resource.getInitials());assertEquals("入力された日本語\nSecond line",resource.getNotes());p.getUndoController().undo();
			assertEquals("old",resource.getNotes());assertEquals("a",resource.getInitials());assertFalse(p.getUndoController().canUndo());
			p.getUndoController().redo();assertEquals("z",resource.getInitials());assertEquals("入力された日本語\nSecond line",resource.getNotes());
			assertFalse(local.tryAcquireTaskLock(task));assertTrue(peer.tryAcquireTaskLock(task));assertEquals("peer owned",task.getName());
		}finally{p.setCollaborationSession(null);peer.stop();local.stop();}
	}
	@Test void aNameTypedOverBlankInitialsIsOneUndoWithTheInitialsItFills() throws Exception {
		// #2492: the name setter fills blank initials. Staged initials must not be refused because of it,
		// and one Undo must restore the blank initials with the name.
		var p=project();var a=p.getResourcePool().createScriptedResource();a.setName("Old");a.setInitials("");
		p.setGroupDirty(false);p.getUndoController().discardAllEdits();
		var name=Configuration.getFieldFromId("Field.name");var initials=Configuration.getFieldFromId("Field.initials");
		var both=new ResourceInformationTextDrafts();
		assertTrue(both.stage(a,name,null,"Old","Next"));assertTrue(both.stage(a,initials,null,"","NX"));
		assertTrue(both.accept(a,this,()->true),"staged name and initials are applied together");
		assertEquals("Next",a.getName());assertEquals("NX",a.getInitials());
		p.getUndoController().undo();assertEquals("Old",a.getName());assertEquals("",a.getInitials());
		assertFalse(p.getUndoController().canUndo(),"both fields are one Undo step");
		p.getUndoController().redo();assertEquals("Next",a.getName());assertEquals("NX",a.getInitials());
		p.getUndoController().undo();
		var nameOnly=new ResourceInformationTextDrafts();
		assertTrue(nameOnly.stage(a,name,null,"Old","Zeta"));
		assertTrue(nameOnly.accept(a,this,()->true));assertEquals("Zeta",a.getName());assertEquals("Z",a.getInitials());
		p.getUndoController().undo();assertEquals("Old",a.getName());assertEquals("",a.getInitials(),"Undo restores the blank initials");
		p.getUndoController().redo();assertEquals("Zeta",a.getName());assertEquals("Z",a.getInitials());
	}

    @Test void checkboxDraftsPreserveUnrelatedHistoryAndApplyMultipleFieldsOnce() throws Exception {
        var p=project(); var task=p.createScriptedTask();var peer=p.createScriptedTask(); peer.setName("Other");
        var h=p.getUndoController();h.discardAllEdits();p.setDirty(false);p.setGroupDirty(false);
        var drafts=new ResourceInformationTextDrafts();
        var effort=Configuration.getFieldFromId("Field.effortDriven");
        var ignore=Configuration.getFieldFromId("Field.ignoreResourceCalendar");
        var ref=new com.microproject.ui.dialog.util.FieldComponentMap(task);
        var original=(Boolean)effort.getValue(ref,null);
        var calendar=(Boolean)ignore.getValue(ref,null);
        assertTrue(drafts.stage(task,effort,null,original,!original));
        assertFalse(p.needsSaving());assertFalse(h.canUndo());assertEquals(original,effort.getValue(ref,null));
        var outline=p.getTaskOutline();
        outline.setFieldValue(Configuration.getFieldFromId("Field.name"),outline.search(peer),this,"New peer",null,com.microproject.node.model.NodeModel.NORMAL);
        drafts.clear();
        assertEquals(original,effort.getValue(ref,null));assertEquals("New peer",peer.getName());
        h.undo();assertEquals("Other",peer.getName());assertFalse(h.canUndo());
        assertTrue(drafts.stage(task,effort,null,original,!original));assertTrue(drafts.stage(task,ignore,null,calendar,!calendar));
        assertFalse(drafts.accept(peer,this,()->true));assertFalse(drafts.accept(task,this,()->false));assertFalse(h.canUndo());
        assertTrue(drafts.accept(task,this,()->true));assertEquals(!original,effort.getValue(ref,null));assertEquals(!calendar,ignore.getValue(ref,null));
        h.undo();assertFalse(h.canUndo());assertEquals(original,effort.getValue(ref,null));assertEquals(calendar,ignore.getValue(ref,null));
        h.redo();assertEquals(!original,effort.getValue(ref,null));assertEquals(!calendar,ignore.getValue(ref,null));
    }
    @Test void genericAndResourceTextShareOneAcceptanceAndOneUndo() throws Exception {
        var p=project();var person=p.getResourcePool().createScriptedResource();person.setNotes("before");var h=p.getUndoController();
        var generic=Configuration.getFieldFromId("Field.generic");var notes=Configuration.getFieldFromId("Field.notes");
        var ref=new com.microproject.ui.dialog.util.FieldComponentMap(person);var original=(Boolean)generic.getValue(ref,null);
        var draft=new ResourceInformationTextDrafts();h.discardAllEdits();p.setDirty(false);p.setGroupDirty(false);
        assertTrue(draft.stage(person,generic,null,original,!original));assertTrue(draft.stage(person,notes,null,"before","after"));
        assertEquals(original,generic.getValue(ref,null));assertEquals("before",person.getNotes());assertFalse(p.needsSaving());
        assertTrue(draft.accept(person,this,()->true));assertEquals(!original,generic.getValue(ref,null));assertEquals("after",person.getNotes());
        h.undo();assertEquals(original,generic.getValue(ref,null));assertEquals("before",person.getNotes());assertFalse(h.canUndo());
    }

    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void mixedTaskHistoryDoesNotAbsorbAPeerOrSplitTheAcceptedFlagBatch(boolean interleave) throws Exception {
        var p=project();var task=p.createScriptedTask();task.setName("A");var peer=p.createScriptedTask();peer.setName("B");
        var outline=p.getTaskOutline();var h=p.getUndoController();h.discardAllEdits();
        Object owner=new Object();var outer=h.beginSession(owner);
        var name=Configuration.getFieldFromId("Field.name");var effort=Configuration.getFieldFromId("Field.effortDriven");
        var ignore=Configuration.getFieldFromId("Field.ignoreResourceCalendar");var ref=new com.microproject.ui.dialog.util.FieldComponentMap(task);
        boolean e=(Boolean)effort.getValue(ref,null), c=(Boolean)ignore.getValue(ref,null);
        com.microproject.undo.UndoController.enterDialogEditScope(owner);
        try { outline.setFieldValue(name,outline.search(task),this,"Live A",null,com.microproject.node.model.NodeModel.NORMAL); }
        finally {com.microproject.undo.UndoController.exitDialogEditScope();}
        if(interleave) outline.setFieldValue(name,outline.search(peer),this,"Peer B",null,com.microproject.node.model.NodeModel.NORMAL);
        var drafts=new ResourceInformationTextDrafts();
        drafts.stage(task,effort,null,e,!e);drafts.stage(task,ignore,null,c,!c);
        assertTrue(drafts.accept(task,owner,()->true,outer));outer.commit();
        h.undo();assertEquals(e,effort.getValue(ref,null));assertEquals(c,ignore.getValue(ref,null));
        assertEquals(interleave?"Peer B":"B",peer.getName());
        assertEquals(interleave?"Live A":"A",task.getName());
        if(interleave){h.undo();assertEquals("B",peer.getName());h.undo();assertEquals("A",task.getName());}
        assertFalse(h.canUndo());
    }
}
