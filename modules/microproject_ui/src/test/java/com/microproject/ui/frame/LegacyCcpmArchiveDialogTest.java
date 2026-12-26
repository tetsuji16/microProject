// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.application.LegacySampleWorkflow;
import com.microproject.port.LegacySampleProvider.Snapshot;
import com.microproject.util.OpenProjectFileIdentity;

class LegacyCcpmArchiveDialogTest {
	@TempDir Path directory;

	@Test void archiveCompletionNeverSubmitsAnOpenTargetAndShowsReadOnlyRecordedValues() throws Exception {
		Path fixture = Path.of("..", "microproject_exchange", "src", "test", "resources", "legacy-aggregate-work", "Japanese.mpo");
		if (!Files.isRegularFile(fixture))
			fixture = Path.of("modules", "microproject_exchange", "src", "test", "resources", "legacy-aggregate-work", "Japanese.mpo");
		Path original = Files.copy(fixture, directory.resolve("renamed.mpo"));
		var expected = Files.readAllBytes(original);
		var mtime = Files.getLastModifiedTime(original);
		var archive = assertInstanceOf(LegacySampleWorkflow.Archive.class, LegacySampleWorkflow.inspect(original)).snapshot();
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

	@Test void inspectionFallbackAndArchiveContinueOnceButChangedIdentityStops() throws Exception {
		String path = Files.createFile(directory.resolve("original.mpo")).toString();
		var original = new LegacyCcpmDesktopRepair.Target(path, OpenProjectFileIdentity.capture(path));
		var archive = new LegacySampleWorkflow.Archive(new Snapshot("", "", java.util.List.of(), java.util.List.of()));
		var completed = new java.util.ArrayList<LegacyCcpmDesktopRepair.Target>();
		for (var inspection : java.util.List.of(new LegacySampleWorkflow.Ordinary(), archive)) {
			assertNull(LegacyCcpmDesktopRepair.resolveInspection(inspection, original, true,
					() -> fail("unchanged"), completed::add));
			assertEquals(java.util.List.of(original), completed);
			completed.clear();
		}
		var changed = new LegacyCcpmDesktopRepair.Target(Files.createFile(directory.resolve("changed.mpo")).toString(),
				original.identity());
		var warnings = new AtomicInteger();
		assertNull(LegacyCcpmDesktopRepair.resolveInspection(archive, changed, true,
				warnings::incrementAndGet, completed::add));
		assertEquals(1, warnings.get());
		assertEquals(1, completed.size());
		assertNull(completed.getFirst());
	}

	@Test void repairChoiceHasOneContinuation() {
		var original = new LegacyCcpmDesktopRepair.Target("sample.mpo", null);
		for (int option : new int[] { JOptionPane.YES_OPTION, JOptionPane.NO_OPTION,
				JOptionPane.CANCEL_OPTION, JOptionPane.CLOSED_OPTION }) {
			var continuations = new java.util.ArrayList<String>();
			LegacyCcpmDesktopRepair.completeChoice(option, original, () -> continuations.add("copy"),
					target -> continuations.add(target == original ? "original" : "stop"));
			String expected = switch (option) {
				case JOptionPane.YES_OPTION -> "copy";
				case JOptionPane.NO_OPTION -> "original";
				default -> "stop";
			};
			assertEquals(java.util.List.of(expected), continuations);
		}
	}

	@Test void repairPortUsesVerifiedSourceAndNeverReplacesExistingFiles() throws Exception {
		Path relative = Path.of("microproject_exchange", "src", "test", "resources", "old-ccpm-samples",
				"shifted-path-en-ef4cde38e.mpo");
		Path fixture = Path.of("..").resolve(relative);
		if (!Files.isRegularFile(fixture)) fixture = Path.of("modules").resolve(relative);
		Path source = Files.copy(fixture, directory.resolve("source.mpo"));
		byte[] before = Files.readAllBytes(source);
		var repair = assertInstanceOf(LegacySampleWorkflow.Repairable.class,
				LegacySampleWorkflow.inspect(source.toRealPath()));
		Path existing = Files.writeString(directory.resolve("existing.mpo"), "keep");
		assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> repair.saveNewCopy(source, existing));
		assertEquals("keep", Files.readString(existing));
		Path target = directory.resolve("new.mpo");
		assertThrows(java.io.IOException.class, () -> repair.saveNewCopy(existing, target));
		assertFalse(Files.exists(target));
		assertInstanceOf(LegacySampleWorkflow.Ordinary.class, LegacySampleWorkflow.inspect(existing));
		repair.saveNewCopy(source, target);
		assertArrayEquals(before, Files.readAllBytes(source));
		assertInstanceOf(LegacySampleWorkflow.Ordinary.class, LegacySampleWorkflow.inspect(target));
		Files.writeString(source, "changed");
		Path other = directory.resolve("other.mpo");
		assertThrows(java.io.IOException.class, () -> repair.saveNewCopy(source, other));
		assertFalse(Files.exists(other));
	}

	@Test void absentPreviewUsesPriorOpenDecisionAndExceptionCannotStrandQueue() {
		assertFalse(LegacyCcpmDesktopRepair.finishReadOnlyPreview(null,
			value -> fail("display without applicable preview"), target -> fail("normal route retains completion")));
		var value = new Snapshot("", "", java.util.List.of(), java.util.List.of());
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
