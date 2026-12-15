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
}
