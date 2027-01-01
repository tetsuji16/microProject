/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.*;
import com.microproject.model.resource.*;
import com.microproject.model.task.*;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.undo.DataFactoryUndoController;

@ResourceLock(Resources.LOCALE)
class PortfolioTest {
	private static final long START = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final long HOUR = 3_600_000L;

	@ParameterizedTest
	@CsvSource({"en-US,Portfolio overview,h", "ja-JP,ポートフォリオの概要,時間", "de-DE,Portfolioübersicht,h"})
	void distinctTaskIdentitiesSharedCapacityAndCyclesAreReadOnly(String language,String title,String h) throws Exception {
		Locale previous = Locale.getDefault(), display=Locale.getDefault(Locale.Category.DISPLAY), format=Locale.getDefault(Locale.Category.FORMAT);
		try {
			Locale.setDefault(Locale.forLanguageTag(language));
			SwingUtilities.invokeAndWait(() -> exercise(title,h));
		} finally {
			Locale.setDefault(previous);
			Locale.setDefault(Locale.Category.DISPLAY,display);
			Locale.setDefault(Locale.Category.FORMAT,format);
		}
	}
	private static void exercise(String title, String h) {
		assertEquals(title, PortfolioOverview.text("title"));
		Project a = project("A"), b = project("B"), c = project("C");
		try {
			ResourceImpl r1=resource(a), r2=resource(b), independent=resource(c);
			var t1 = task(a,r1,8); var t2 = task(b,r2,2); var t3 = task(c,independent,4);
			long deadline=START+2*86_400_000L; t1.setDeadline(deadline);
			SharedResourcePoolService.getInstance().share(b,a,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			a.recalculate(); b.recalculate(); c.recalculate();
			// Dependency with no schedule mutation: the projection must not trigger a reschedule.
			var d = Dependency.getInstance(t1,t3,DependencyType.Kind.FS,0L);
			d.updateDependencyLists();
			// Only the predecessor's local project is open: an external successor must still appear.
			var ghost=(NormalTask)a.createLocalTaskNode(null).getImpl();
			ghost.setName("Deferred handover"); ghost.setExternal(true); ghost.setExternalProjectFile("C:/private/Elsewhere.mpp");
			Dependency.getInstance(t1,ghost,DependencyType.Kind.FS,0L).updateDependencyLists();
			link(a,b); link(b,a);
			a.setName("Same"); b.setName("Same"); c.setName("Same");
			long first=t1.getStart(), second=t2.getStart(), third=t3.getStart();
			for (var p:List.of(a,b,c)) { p.getUndoController().clear(); p.setDirty(false); p.setGroupDirty(false); }
			var input=List.of(a,a,c);
			var snapshot=PortfolioOverview.Snapshot.capture(input,LocalDate.of(2030,6,3));
			var firstRow=snapshot.tasks.stream().filter(row -> row.contains("Task in A")).findFirst().orElseThrow();
			var secondRow=snapshot.tasks.stream().filter(row -> row.contains("Task in B")).findFirst().orElseThrow();
			assertNotEquals(firstRow.get(0),secondRow.get(0));
			assertEquals(com.microproject.ui.util.ScheduleDateDisplay.tableDate(t1.getEnd()),firstRow.get(3));
			assertEquals(com.microproject.ui.util.ScheduleDateDisplay.tableDate(deadline),firstRow.get(4));
			assertEquals("",secondRow.get(4));
			assertEquals(firstRow.get(1),secondRow.get(1),"same per-document task row ID");
			assertEquals(1,snapshot.tasks.stream().filter(row -> row.contains("Task in A")).count());
			assertEquals(2,snapshot.loads.size(),snapshot.loads.toString());
			assertTrue(snapshot.loads.stream().anyMatch(r -> r.get(0).contains(",") && r.get(2).equals("10"+h) && r.get(3).equals("8"+h)),snapshot.loads.toString());
			assertTrue(snapshot.loads.stream().anyMatch(r -> !r.get(0).contains(",") && r.get(2).equals("4"+h)),snapshot.loads.toString());
			assertEquals(2,snapshot.links.stream().filter(row -> row.contains(PortfolioOverview.text("subproject"))).count());
			assertTrue(snapshot.links.stream().anyMatch(row -> row.get(0).contains("Task in A") && row.get(2).contains("Task in C")),snapshot.links.toString());
			assertEquals(1,snapshot.links.stream().filter(row -> row.get(0).contains("Task in A") && row.get(2).contains("Task in C")).count());
			assertEquals(1,snapshot.links.stream().filter(row -> row.get(0).contains("Task in A") && row.get(2).startsWith("Elsewhere.mpp / #")).count());
			assertFalse(snapshot.links.toString().contains("C:/private"));
			assertTrue(PrivacyDisplayMode.toggle(a));
			try {
				var masked=PortfolioOverview.Snapshot.capture(input,LocalDate.of(2030,6,3));
				assertFalse(masked.tasks.toString().contains("Task in A"));
				assertFalse(masked.links.toString().contains("Task in A"));
				assertFalse(masked.links.toString().contains("Elsewhere.mpp"));
				assertFalse(masked.links.toString().contains("Deferred handover"));
				assertFalse(masked.loads.stream().filter(r->r.get(0).contains(",")).anyMatch(r->r.contains("Shared engineer")));
			} finally { PrivacyDisplayMode.toggle(a); }
			assertTrue(PrivacyDisplayMode.toggle(b));
			try {
				var masked=PortfolioOverview.Snapshot.capture(input,LocalDate.of(2030,6,3));
				assertFalse(masked.loads.stream().filter(r->r.get(0).contains(",")).anyMatch(r->r.contains("Shared engineer")));
			} finally { PrivacyDisplayMode.toggle(b); }
			assertEquals(List.of(first,second,third),List.of(t1.getStart(),t2.getStart(),t3.getStart()));
			for(var p:List.of(a,b,c)) { assertFalse(p.needsSaving()); assertFalse(p.getUndoController().canUndo()); }

		} finally { a.dispose(); b.dispose(); c.dispose(); }
	}
	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		var p = Project.createProject(ResourcePool.createRourcePool(name,undo),undo);
		p.initialize(false,false); p.setName(name); p.setFileName("portfolio-fixture-" + name + ".mpo"); p.setStart(START); p.setStartConstraint(START);
		return p;
	}
	private static ResourceImpl resource(Project p) {
		var r = p.getResourcePool().newResourceInstance(); r.setName("Shared engineer"); r.setUniqueId(4321L);
		return r;
	}
	private static NormalTask task(Project p, ResourceImpl r,int hours) {
		var task = (NormalTask)p.createLocalTaskNode(null).getImpl();
		task.setName("Task in "+p.getName()); task.getCurrentSchedule().setStart(START);
		task.setDuration(hours*HOUR);
		AssignmentService.getInstance().newAssignment(task,r,1D,0L,PortfolioTest.class);
		return task;
	}
	// A loaded reference supplies its actual child, not an ambiguous lookup by numeric UID.
	private static void link(Project a,Project b) {
		var ref = new DefaultSubProj(a,b.getUniqueId()) {
			@Override public Project getSubproject() { return b; }
		};
		ref.setName("link to "+b.getName()); a.connectTask(ref);
	}
}
