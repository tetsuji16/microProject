// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JTabbedPane;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.LegacyCcpmAggregatePreview;

class LegacyCcpmArchiveDialogTest {
	@TempDir Path directory;

	@Test void archiveCompletionNeverSubmitsAnOpenTargetAndShowsReadOnlyRecordedValues() throws Exception {
		Path fixture = Path.of("..", "microproject_exchange", "src", "test", "resources", "legacy-aggregate-work", "Japanese.mpo");
		if (!Files.isRegularFile(fixture))
			fixture = Path.of("modules", "microproject_exchange", "src", "test", "resources", "legacy-aggregate-work", "Japanese.mpo");
		Path original = Files.copy(fixture, directory.resolve("renamed.mpo"));
		var expected = Files.readAllBytes(original);
		var mtime = Files.getLastModifiedTime(original);
		var archive = LegacyCcpmAggregatePreview.inspect(original).orElseThrow();
		var completed = new AtomicInteger();
		var displayed = new AtomicInteger();
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(LegacyCcpmDesktopRepair.finishReadOnlyPreview(archive, value -> {
				var panel = LegacyCcpmArchiveDialog.content(value);
				var tabs = component(panel, JTabbedPane.class);
				JTable assignments = component((JScrollPane)tabs.getComponentAt(0), JTable.class);
				var calendars = component((JScrollPane)tabs.getComponentAt(1), JTable.class);
				assertEquals(11, assignments.getRowCount());
				assertEquals("4", assignments.getValueAt(3, 0));
				assertEquals("-65535", assignments.getValueAt(3, 2));
				assertEquals("0", assignments.getValueAt(3, 3));
				assertEquals("648:00:00", assignments.getValueAt(3, 5));
				assertEquals("486:00:00", assignments.getValueAt(3, 6));
				assertEquals("162:00:00", assignments.getValueAt(3, 7));
				assertFalse(assignments.isCellEditable(3, 6));
				assertTrue(calendars.getRowCount() > 0);
				assertFalse(calendars.isCellEditable(0, 0));
				assertNotEquals("0:00:00", assignments.getValueAt(0, 6), "missing actual is not numeric 0");
				assertEquals(0, completed.get());
				displayed.incrementAndGet();
			}, next -> {
				assertNull(next, "cannot install a Project, register a session or save a copy");
				completed.incrementAndGet();
			}));
		});
		assertEquals(1, displayed.get());
		assertEquals(1, completed.get());
		assertArrayEquals(expected, Files.readAllBytes(original));
		assertEquals(mtime, Files.getLastModifiedTime(original));
		try (var entries = Files.list(directory)) { assertEquals(java.util.List.of(original), entries.toList()); }
	}

	@Test void absentPreviewUsesPriorOpenDecisionAndExceptionCannotStrandQueue() {
		assertFalse(LegacyCcpmDesktopRepair.finishReadOnlyPreview(null,
			value -> fail("display without applicable preview"), target -> fail("normal route retains completion")));
		var value = new LegacyCcpmAggregatePreview.Snapshot("", "", java.util.List.of(), java.util.List.of());
		var completed = new AtomicInteger();
		assertThrows(IllegalStateException.class, () -> LegacyCcpmDesktopRepair.finishReadOnlyPreview(value, data -> {
			throw new IllegalStateException("display lost");
		}, target -> {
			assertNull(target);
			completed.incrementAndGet();
		}));
		assertEquals(1, completed.get());
	}

	private static <T extends java.awt.Component> T component(Container root, Class<T> type) {
		if (type.isInstance(root)) return type.cast(root);
		for (var child : root.getComponents()) {
			if (type.isInstance(child)) return type.cast(child);
			if (child instanceof Container nested) {
				T result = component(nested, type);
				if (result != null) return result;
			}
		}
		return null;
	}
}
