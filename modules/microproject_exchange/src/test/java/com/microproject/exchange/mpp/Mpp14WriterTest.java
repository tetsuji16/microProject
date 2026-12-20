/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.ProjectFile;

import com.microproject.exchange.mpp.Mpp14CompoundFile.Stream;

class Mpp14WriterTest {
	@Test
	void incompleteEncoderLeavesAllDestinationsUntouched(@TempDir Path folder) throws IOException {
		Mpp14Writer writer = new Mpp14Writer();
		ProjectFile project = new ProjectFile();
		Path existing = folder.resolve("existing.mpp");
		Path absent = folder.resolve("new.mpp");
		byte[] original = { 7, 8, 9 };
		Files.write(existing, original);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		output.write(original);

		IOException failure = assertThrows(IOException.class, () -> writer.write(project, existing.toFile()));
		assertTrue(failure.getMessage().contains("MPP14"));
		assertThrows(IOException.class, () -> writer.write(project, absent.toString()));
		assertThrows(IOException.class, () -> writer.write(project, output));
		assertThrows(IOException.class, () -> writer.write(List.of(project), existing.toString()));
		assertThrows(IOException.class, () -> writer.write(List.of(project), absent.toFile()));
		assertThrows(IOException.class, () -> writer.write(List.of(project), output));
		assertArrayEquals(original, Files.readAllBytes(existing));
		assertFalse(Files.exists(absent));
		assertArrayEquals(original, output.toByteArray());
	}

	@Test
	void rejectsMissingStream() {
		IOException failure = assertThrows(IOException.class, () -> Mpp14CompoundFile.assemble(Map.of()));
		assertTrue(failure.getMessage().contains("ROOT_PROPERTIES"));
	}

	@Test
	void syntheticStreamsRoundTripAtProject2019FixturePaths() throws IOException {
		// Check only the observed storage hierarchy. No fixture bytes enter the writer.
		Map<Stream, byte[]> streams = new EnumMap<>(Stream.class);
		for (Stream stream : Stream.values()) {
			// Exercise both mini streams and a multi-sector regular stream.
			byte[] data = new byte[stream == Stream.TASK_FIXED_DATA ? 5001 : 3];
			data[data.length - 1] = (byte) (stream.ordinal() + 1);
			streams.put(stream, data);
		}
		byte[] bytes = Mpp14CompoundFile.assemble(streams);
		Path fixture = Path.of("testdata/mpxj/project2019/task-links-project2019-mpp14.mpp");
		try (POIFSFileSystem reference = new POIFSFileSystem(fixture.toFile(), true);
				POIFSFileSystem actual = new POIFSFileSystem(new ByteArrayInputStream(bytes))) {
			for (POIFSFileSystem file : List.of(reference, actual)) {
				DirectoryNode root = file.getRoot();
				DirectoryNode project = (DirectoryNode) root.getEntry("   114");
				DirectoryNode tasks = (DirectoryNode) project.getEntry("TBkndTask");
				Map<Stream, byte[]> contents = Map.of(
					Stream.ROOT_PROPERTIES, read(root, "Props14"),
					Stream.PROJECT_PROPERTIES, read(project, "Props"),
					Stream.TASK_FIXED_META, read(tasks, "FixedMeta"),
					Stream.TASK_FIXED_DATA, read(tasks, "FixedData"),
					Stream.TASK_VARIABLE_META, read(tasks, "VarMeta"),
					Stream.TASK_VARIABLE_DATA, read(tasks, "Var2Data"));
				if (file == actual) {
					streams.forEach((key, data) -> assertArrayEquals(data, contents.get(key), key.name()));
				}
			}
		}
	}

	private static byte[] read(DirectoryNode storage, String name) throws IOException {
		try (var input = storage.createDocumentInputStream(name)) {
			return input.readAllBytes();
		}
	}
}
