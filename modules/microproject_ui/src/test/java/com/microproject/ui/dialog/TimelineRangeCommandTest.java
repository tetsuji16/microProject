/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.*;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.*;
import com.microproject.undo.DataFactoryUndoController;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class TimelineRangeCommandTest {
	private static final long HOUR=3_600_000L, START=Instant.parse("2027-01-04T08:00:00Z").toEpochMilli();
	@Test void localAxesRetainIndependentStateAndRestoreThroughHistoryAndRebuild() {
		var p=project();var a=task(p,START,START+8*HOUR);var b=task(p,START+48*HOUR,START+56*HOUR);
		var shown=List.of(a,b);
		var store=p.getOrCreateTransientDocumentState(TimelineStyleStore.class,TimelineStyleStore::new);
		var settings=new TimelineViewSettings(store);
		settings.setDateRange(START,START+96*HOUR);
		assertEquals(1,settings.addBar());settings.setBarOf(b.getUniqueId(),1);
		var original=new TimelineAxisProjection.Axis(START,START+96*HOUR);
		assertEquals(original,TimelineAxisProjection.axis(settings,0,shown,START,START+96*HOUR));
		assertEquals(original,TimelineAxisProjection.axis(settings,1,shown,START,START+96*HOUR));
		var local=new TimelineViewSettings.BarRange(START+24*HOUR,START+72*HOUR);
		p.markSaved();var history=p.getUndoController();
		assertTrue(TimelineRangeCommand.change(p,settings,1,local));
		assertTrue(p.needsSaving());assertEquals(original,TimelineAxisProjection.axis(settings,0,shown,START,START+96*HOUR));
		var axis=TimelineAxisProjection.axis(settings,1,shown,START,START+96*HOUR);
		assertEquals(new TimelineAxisProjection.Axis(local.start(),local.finish()),axis);
		assertEquals(50,axis.position(START+48*HOUR,0,100));
		assertEquals(50,original.position(START+48*HOUR,0,100)); // shared midpoint can agree
		assertEquals(17,axis.position(START+32*HOUR,0,100)); // independent start
		assertEquals(33,original.position(START+32*HOUR,0,100));
		assertEquals(START+48*HOUR,b.getStart());assertEquals(START+56*HOUR,b.getEnd());
		var before=history.getUndoNames(100);
		assertFalse(TimelineRangeCommand.change(p,settings,1,local));assertFalse(TimelineRangeCommand.change(p,settings,2,local));
		assertEquals(before,history.getUndoNames(100));
		String persisted=settings.saveSettings();var recreated=new TimelineViewSettings(store);recreated.restoreSettings(persisted);
		assertEquals(local,recreated.barRangeOverride(1));
		p.setReadOnly(true);history.undo();assertEquals(before,history.getUndoNames(100));
		assertEquals(local,recreated.barRangeOverride(1));p.setReadOnly(false);history.undo();
		assertNull(recreated.barRangeOverride(1));
		history.redo();assertEquals(local,recreated.barRangeOverride(1));
		assertTrue(TimelineRangeCommand.change(p,recreated,1,TimelineViewSettings.BarRange.AUTO));
		assertEquals(new TimelineAxisProjection.Axis(b.getStart(),b.getEnd()),
			TimelineAxisProjection.axis(recreated,1,shown,START,START+96*HOUR));
		assertEquals(original,TimelineAxisProjection.axis(recreated,0,shown,START,START+96*HOUR));
		var independent=new TimelineViewSettings();independent.restoreSettings(recreated.saveSettings());
		assertEquals(TimelineViewSettings.BarRange.AUTO,independent.barRangeOverride(1));
		assertNull(independent.barRangeOverride(0));
		independent.restoreSettings("barCount=2\nbarRange.1=4:3\nbarRange.99=1:5\nbarRange.bad=1:2\n");
		assertNull(independent.barRangeOverride(1));assertNull(independent.barRangeOverride(99));
	}
	@Test void workspaceSurvivesActualMpoReopen(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) throws Exception {
		var p=project();
		var a=(Task)p.createLocalTaskNode(null).getImpl();a.setName("one");
		var b=(Task)p.createLocalTaskNode(null).getImpl();b.setName("two");
		a.setManualDates(START,START+8*HOUR);b.setManualDates(START+48*HOUR,START+56*HOUR);
		a.setDisplayOnTimeline(true);b.setDisplayOnTimeline(true);
		var settings=new TimelineViewSettings();
		settings.setDateRange(START,START+96*HOUR);settings.addBar();settings.setBarOf(b.getUniqueId(),1);
		var local=new TimelineViewSettings.BarRange(START+40*HOUR,START+80*HOUR);
		assertTrue(TimelineRangeCommand.change(p,settings,1,local));
		var path=folder.resolve("axes.mpo");var importer=new com.microproject.exchange.MpoFileImporter();
		try(var output=java.nio.file.Files.newOutputStream(path)){assertTrue(importer.saveProject(p,output));}
		var panel=new javax.swing.JPanel();panel.putClientProperty(ViewSettingsState.PROPERTY,settings);
		var dock=new com.microproject.ui.view.views.DockableProjectToolView(p,"Timeline",panel);
		assertTrue(new com.microproject.collaboration.CollaborationSession(p,path.toString(),"axis-test").saveWorkspace(dock.createWorkspace(0)));
		Project reopened;
		try(var input=java.nio.file.Files.newInputStream(path)){reopened=importer.loadProject(input);}
		var saved=new com.microproject.collaboration.CollaborationSession(reopened,path.toString(),"axis-test").loadWorkspace();
		var restored=new TimelineViewSettings();var panel2=new javax.swing.JPanel();panel2.putClientProperty(ViewSettingsState.PROPERTY,restored);
		new com.microproject.ui.view.views.DockableProjectToolView(reopened,"Timeline",panel2).restoreWorkspace(saved,0);
		assertEquals(local,restored.barRangeOverride(1));assertNull(restored.barRangeOverride(0));
		assertEquals(1,restored.barOf(b.getUniqueId()));assertEquals(START+48*HOUR,reopened.findByUniqueId(b.getUniqueId()).getStart());
	}

	@Test void clippedDurationAndMilestoneShareTheirActualAxisGeometry() {
		var p=project();var bar=task(p,START,START+8*HOUR);
		bar.setPercentComplete(0.5);
		var axis=new TimelineAxisProjection.Axis(START+2*HOUR,START+6*HOUR);
		assertTrue(axis.intersects(bar));int a=axis.leftOf(bar,20,100),b=axis.rightOf(bar,a,20,100);
		assertEquals(20,a);assertEquals(100,b);
		assertEquals(40,axis.progressWidth(bar,a,b,20,100));
		var late=new TimelineAxisProjection.Axis(START+5*HOUR,START+7*HOUR);
		assertEquals(0,late.progressWidth(bar,20,100,20,100));
		var touches=new TimelineAxisProjection.Axis(START+8*HOUR,START+9*HOUR);
		assertFalse(touches.intersects(bar));
		var milestone=task(p,START+6*HOUR,START+6*HOUR);milestone.setDuration(0L);
		assertTrue(axis.intersects(milestone));
		assertEquals(100,axis.leftOf(milestone,20,100));
		assertThrows(IllegalArgumentException.class,()->new TimelineViewSettings.BarRange(8,4));
	}
	private static Project project(){var u=new DataFactoryUndoController();var p=Project.createProject(ResourcePool.createRourcePool("test",u),u);p.initialize(false,false);return p;}
	private static Task task(Project p,long start,long finish){var t=p.createScriptedTask();t.setManualDates(start,finish);t.setDisplayOnTimeline(true);return t;}
}
