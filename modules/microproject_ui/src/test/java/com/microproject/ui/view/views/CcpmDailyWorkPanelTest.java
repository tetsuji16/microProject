/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Component;
import java.awt.Container;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.*;

class CcpmDailyWorkPanelTest {
	@Test void screenshotModeMasksEveryTableAndFilterOnlyInTheViewedDocument() throws Exception {
		var undo = new com.microproject.undo.DataFactoryUndoController();
		var pool = com.microproject.model.resource.ResourcePool.createRourcePool("test",undo);
		var viewed = com.microproject.model.task.Project.createProject(pool,undo);
		viewed.initialize(false,false);
		var secondUndo = new com.microproject.undo.DataFactoryUndoController();
		var other = com.microproject.model.task.Project.createProject(
			com.microproject.model.resource.ResourcePool.createRourcePool("other",secondUndo), secondUndo);
		other.initialize(false,false);
		var ra = pool.newResourceInstance();
		var rb = pool.newResourceInstance();
		ra.setName("Private assignee");
		rb.setName(ra.getName());
		var a = new Assignee(ra.getUniqueId(), ra.getName());
		var b = new Assignee(rb.getUniqueId(), rb.getName());
		var rows = new java.util.ArrayList<Row>();
		for (var state : List.of(State.READY,State.ADJUST,State.DONE)) {
			var t = (com.microproject.model.task.NormalTask) viewed.createLocalTaskNode(null).getImpl();
			t.setName("Private " + state);
			rows.add(new Row(t.getUniqueId(), t.getName(), List.of(a,b), state, Tier.ORDINARY, List.of(), 1, null));
		}
		var snap = new Snapshot(LocalDate.of(2030,6,3),rows);
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(com.microproject.ui.privacy.PrivacyDisplayMode.toggle(viewed));
			try {
				var p = CcpmDailyWorkPanel.forDocument(viewed, snap);
				var filter = named(p, "ccpm.daily.owner", JComboBox.class);
				assertEquals(3, filter.getItemCount());
				assertNotEquals(filter.getItemAt(1).toString(), filter.getItemAt(2).toString());
				for (int i = 1; i < 3; i++) {
					assertFalse(filter.getItemAt(i).toString().contains("Private"));
					filter.setSelectedIndex(i);
					for (String tab : List.of("today","adjust","done")) {
						var table = named(p, "ccpm.daily."+tab,JTable.class);
						assertEquals(1,table.getRowCount());
						for (int col=0; col<table.getColumnCount(); col++)
							assertFalse(table.getValueAt(0,col).toString().contains("Private"));
					}
				}
				assertTrue(named(CcpmDailyWorkPanel.forDocument(other,snap),"ccpm.daily.today",JTable.class)
					.getValueAt(0,1).toString().contains("Private READY"));
			} finally { assertFalse(com.microproject.ui.privacy.PrivacyDisplayMode.toggle(viewed)); }
			var restored = named(CcpmDailyWorkPanel.forDocument(viewed,snap),"ccpm.daily.today",JTable.class);
			assertTrue(restored.getValueAt(0,1).toString().contains("Private READY"));
			assertTrue(restored.getValueAt(0,2).toString().contains("Private assignee"));
		});
	}

	private static Stream<Component> children(Component c) {
		return c instanceof Container con
			? Stream.concat(Stream.of(c), java.util.Arrays.stream(con.getComponents()).flatMap(CcpmDailyWorkPanelTest::children))
			: Stream.of(c);
	}
	private static <T> T named(Container p, String name, Class<T> type) {
		return children(p).filter(c -> name.equals(c.getName())).map(type::cast).findFirst().orElseThrow();
	}
	@Test void filterSeparatesSameNamesAndShowsUnknownsWithoutEditingTheModel() throws Exception {
		var a = new Assignee(81, "Kim");
		var b = new Assignee(82, "Kim");
		var snap = new Snapshot(LocalDate.of(2030, 6, 3), List.of(
			new Row(1, "Design", List.of(a), State.ACTIVE, Tier.ACTIVE_CHAIN, List.of(), 400, null),
			new Row(2, "Test", List.of(b), State.ADJUST, Tier.ORDINARY, List.of(Reason.PREDECESSOR), 300, null),
			new Row(3, "Archive", List.of(a,b), State.DONE, Tier.ORDINARY, List.of(), 300, null),
			new Row(4, "Review", List.of(), State.READY, Tier.ORDINARY, List.of(Reason.UNASSIGNED), 100, null)));
		SwingUtilities.invokeAndWait(() -> {
			var p = CcpmDailyWorkPanel.forDocument(null, snap);
			var filter = named(p, "ccpm.daily.owner", JComboBox.class);
			var ready = named(p, "ccpm.daily.today", JTable.class);
			var blocked = named(p, "ccpm.daily.adjust", JTable.class);
			var done = named(p, "ccpm.daily.done", JTable.class);
			assertEquals(4, filter.getItemCount());
			assertEquals(2, ready.getRowCount());
			assertFalse(ready.isCellEditable(0,1));
			filter.setSelectedIndex(1);
			assertEquals("Review [4]", ready.getValueAt(0,1));
			assertEquals("1", ready.getValueAt(0,0));
			assertTrue(ready.getValueAt(0,4).toString().contains(CcpmManagementPanel.label("daily.reason.UNASSIGNED")));
			filter.setSelectedIndex(2);
			assertEquals("Design [1]", ready.getValueAt(0,1));
			assertEquals(0, blocked.getRowCount());
			assertEquals(1, done.getRowCount());
			filter.setSelectedIndex(3);
			assertEquals(0, ready.getRowCount());
			assertEquals("Test [2]", blocked.getValueAt(0,1));
			assertEquals("—", blocked.getValueAt(0,0));
			assertEquals(1, done.getRowCount());
		});
		assertEquals(4, snap.rows().size());
	}
}
