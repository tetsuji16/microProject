/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.List;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.*;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.view.views.DockableProjectToolView;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.collaboration.CollaborationSession;

class TimelineAppearanceCommandTest {
	@Test void styleAndHistoryBelongToViewNotTheTask(@TempDir Path temp) throws Exception {
		var p=project("A");var q=project("B");
		var a=task(p,"A first");var b=task(p,"A second");var another=task(q,"B first");
		a.setFontColor(0x101010);a.setFontBackground(0xF1E2D3);
		var oldA=TimelineTaskStyle.fromTask(a);var oldB=TimelineTaskStyle.fromTask(b);
		var state=new TimelineViewSettings();var unrelated=new TimelineViewSettings();
		var undo=p.getUndoController();p.markSaved();
		long start=a.getStart(), finish=a.getEnd();
		var updated=new TimelineTaskStyle("Å 字|A",18,0xFFFFFF,true,true,false,true,0x002211,true);
		assertTrue(TimelineAppearanceCommand.apply(p,state,List.of(a),style->updated,()->{}));
		assertEquals(updated,state.taskStyle(a));assertEquals(oldA,TimelineTaskStyle.fromTask(a));
		assertEquals(oldB,state.taskStyle(b));assertEquals(oldA,unrelated.taskStyle(a));
		assertEquals(start,a.getStart());assertEquals(finish,a.getEnd());assertTrue(p.needsSaving());
		var history=undo.getUndoNames(100);
		assertFalse(TimelineAppearanceCommand.apply(p,state,List.of(a,another),style->updated,()->{}));
		assertFalse(TimelineAppearanceCommand.apply(p,state,List.of(a),style->updated,()->{}));
		assertEquals(history,undo.getUndoNames(100));
		p.setReadOnly(true);undo.undo();assertEquals(updated,state.taskStyle(a));assertEquals(history,undo.getUndoNames(100));
		p.setReadOnly(false);undo.undo();assertEquals(oldA,state.taskStyle(a));assertNull(state.taskStyleOverride(a.getUniqueId()));
		undo.redo();assertEquals(updated,state.taskStyle(a));assertEquals(oldA,TimelineTaskStyle.fromTask(a));
		// Actual per-user native workspace goes through the existing DockableProjectToolView
		// and CollaborationSession codec, with the project archive read back independently.
		Path mpo=temp.resolve("styled.mpo");
		try(var stream=Files.newOutputStream(mpo)){assertTrue(new MpoFileImporter().saveProject(p,stream));}
		var dock=tool(p,state);
		assertTrue(new CollaborationSession(p,mpo.toString(),"timeline-test").saveWorkspace(dock.createWorkspace(0)));
		Project reopened;
		try(var stream=Files.newInputStream(mpo)){reopened=new MpoFileImporter().loadProject(stream);}
		var loaded= new CollaborationSession(reopened,mpo.toString(),"timeline-test").loadWorkspace();
		assertNotNull(loaded);
		var state2=new TimelineViewSettings();tool(reopened,state2).restoreWorkspace(loaded,0);
		var reopenedA=reopened.findByUniqueId(a.getUniqueId());
		assertEquals(updated,state2.taskStyle(reopenedA));assertEquals(oldA,TimelineTaskStyle.fromTask(reopenedA));
		assertEquals(oldB,state2.taskStyle(reopened.findByUniqueId(b.getUniqueId())));
		var previous=tool(reopened,new TimelineViewSettings()).createWorkspace(0);
		tool(reopened,state2).restoreWorkspace(previous,0);
		assertEquals(oldA,state2.taskStyle(reopenedA)); // explicit absent override resets old workspace
	}
	@Test void rebuildingTheTimelineKeepsItsDocumentOwnedHistoryAndAppearance() {
		var p=project("lifecycle");var task=task(p,"item");
		var store=p.getOrCreateTransientDocumentState(TimelineStyleStore.class,TimelineStyleStore::new);
		var original=new TimelineViewSettings(store);
		var initial=original.taskStyle(task);
		var style=new TimelineTaskStyle("Arial",19,0,true,false,false,false,0x00AA44,true);
		assertTrue(TimelineAppearanceCommand.apply(p,original,List.of(task),t->style,()->{}));
		String workspace=original.saveSettings();
		var recreated=new TimelineViewSettings(p.getOrCreateTransientDocumentState(TimelineStyleStore.class,TimelineStyleStore::new));
		recreated.restoreSettings(workspace);
		var counter=new java.util.concurrent.atomic.AtomicInteger();
		Runnable observer=counter::incrementAndGet;
		store.listen(observer);
		p.getUndoController().undo();
		assertEquals(initial,recreated.taskStyle(task));assertEquals(1,counter.get());
		p.getUndoController().redo();
		assertEquals(style,recreated.taskStyle(task));assertEquals(2,counter.get());
		java.lang.ref.Reference.reachabilityFence(observer);
	}

	@Test void hiddenAndDetachedItemsCannotCorruptLiveSelectionHistory() {
		var p=project("stale");
		var a=task(p,"one");var b=task(p,"two");var state=new TimelineViewSettings();
		var expected=new TimelineTaskStyle(null,12,0x112233,true,false,false,false,null,false);
		b.setDisplayOnTimeline(false);
		assertFalse(TimelineAppearanceCommand.apply(p,state,List.of(a,b),t->expected,()->{}));
		b.setDisplayOnTimeline(true);
		assertTrue(TimelineAppearanceCommand.apply(p,state,List.of(a,b),t->expected,()->{}));
		var history=p.getUndoController().getUndoNames(100);
		p.getTaskList().remove(b);
		p.getUndoController().undo();
		assertEquals(history,p.getUndoController().getUndoNames(100));
		assertEquals(expected,state.taskStyle(a));assertEquals(expected,state.taskStyle(b));
		assertFalse(TimelineAppearanceCommand.apply(p,state,List.of(b),t->TimelineTaskStyle.fromTask(b),()->{}));
	}

	@Test void conflictingHistoryAndInvalidCodecCannotChangeAnUnrelatedItem() {
		var p=project("C");var a=task(p,"first");var b=task(p,"second");
		var state=new TimelineViewSettings();
		var red=new TimelineTaskStyle("Arial",10,0,false,false,false,false,0xFF0000,true);
		var blue=new TimelineTaskStyle("Arial",10,0,false,false,false,false,0x0000FF,true);
		assertTrue(TimelineAppearanceCommand.apply(p,state,List.of(a,b),t->red,()->{}));
		state.setTaskStyle(a.getUniqueId(),blue);
		var before=p.getUndoController().getUndoNames(100);
		p.getUndoController().undo();assertEquals(before,p.getUndoController().getUndoNames(100));
		assertEquals(blue,state.taskStyle(a));assertEquals(red,state.taskStyle(b));
		state.restoreSettings("taskStyle."+a.getUniqueId()+"=invalid|nan|x|99|x\n");
		assertEquals(TimelineTaskStyle.fromTask(a),state.taskStyle(a));
		assertEquals(TimelineTaskStyle.fromTask(b),state.taskStyle(b));
	}
	private static DockableProjectToolView tool(Project p,TimelineViewSettings state) {
		var panel=new JPanel();panel.putClientProperty(ViewSettingsState.PROPERTY,state);
		return new DockableProjectToolView(p,"Timeline",panel);
	}
	private static Project project(String name) {
		var u=new DataFactoryUndoController();var p=Project.createProject(ResourcePool.createRourcePool(name,u),u);
		p.initialize(false,false);return p;
	}
	private static Task task(Project p,String name) {
		var t=(Task)p.createLocalTaskNode(null).getImpl();t.setName(name);t.setDisplayOnTimeline(true);return t;
	}
}
