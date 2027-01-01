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
			var p = new CcpmDailyWorkPanel(snap);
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
