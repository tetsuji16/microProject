/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.application;

import static org.junit.jupiter.api.Assertions.*;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportOutputLifetimeTest {
    @TempDir Path directory;

    private Set<String> names() throws IOException {
        try (var files = Files.list(directory)) {
            return files.map(path -> path.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    @Test
    void partialWriteFailurePreservesExistingReportAndUnrelatedFiles() throws IOException {
        Path target = Files.writeString(directory.resolve("report.csv"), "existing,good\n");
        Path neighbor = Files.writeString(directory.resolve("report.csv.part"), "unrelated");
        var before = names();
        IOException failed = new IOException("serialization failed after writing");
        assertSame(failed, assertThrows(IOException.class, () -> ReportExportWorkflow.exportCsv(target, "value", (v, out) -> {
            out.write("partial".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            throw failed;
        })));
        assertEquals("existing,good\n", Files.readString(target));
        assertEquals("unrelated", Files.readString(neighbor));
        assertEquals(before, names());
    }

    @Test
    void failedNewReportLeavesNoTargetOrTemporaryArtifact() throws IOException {
        var before = names();
        Path target = directory.resolve("new.csv");
        IOException failed = new IOException("close failed");
        assertSame(failed, assertThrows(IOException.class, () -> ReportExportWorkflow.exportCsv(target, "value", (v, out) -> {
            try (var writer = new FilterOutputStream(out) {
                @Override public void close() throws IOException {
                    super.close();
                    throw failed;
                }
            }) { writer.write('X'); }
        })));
        assertFalse(Files.exists(target));
        assertEquals(before, names());
    }

    @Test
    void currentAndCapturedSnapshotExportRetainTheirDistinctMeaning() throws IOException {
        var workflow = new ReportWorkflow<String>((value, out) ->
            out.write(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        String captured = workflow.generate(() -> "captured");
        workflow.generate(() -> "current");
        Path current = Files.writeString(directory.resolve("current.csv"), "old");
        Path snapshot = directory.resolve("snapshot.csv");
        workflow.exportCurrent(current.toString());
        workflow.exportSnapshot(snapshot.toString(), captured);
        assertEquals("current", Files.readString(current));
        assertEquals("captured", Files.readString(snapshot));
        workflow.exportCurrent(null);
        workflow.clear();
        workflow.exportCurrent(current.toString());
        assertEquals("current", Files.readString(current));
        assertEquals(Set.of("current.csv", "snapshot.csv"), names());
    }

    @Test
    void existingAliasStillWritesToItsFileRatherThanReplacingTheLink() throws IOException {
        Path target = Files.writeString(directory.resolve("actual.csv"), "old");
        Path alias = directory.resolve("alias.csv");
        try {
            Files.createSymbolicLink(alias, target.getFileName());
        } catch (UnsupportedOperationException | IOException unavailable) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "Symbolic links unavailable: " + unavailable);
        }
        var before = names();
        ReportExportWorkflow.exportCsv(alias, "new", (v, out) -> out.write(v.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertTrue(Files.isSymbolicLink(alias));
        assertEquals("new", Files.readString(target));
        assertEquals(before, names());
    }

    @Test
    void directoryTargetIsNotReplaced() throws IOException {
        Path target = Files.createDirectory(directory.resolve("folder.csv"));
        var before = names();
        assertThrows(IOException.class, () -> ReportExportWorkflow.exportCsv(target, "x", (value, out) -> out.write('X')));
        assertTrue(Files.isDirectory(target));
        assertEquals(before, names());
    }
}
