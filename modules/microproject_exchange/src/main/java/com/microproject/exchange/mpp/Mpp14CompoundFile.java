/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

import org.apache.poi.poifs.filesystem.DirectoryEntry;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;

/**
 * Assembles encoded streams into a fresh compound file. This subset of the
 * Project 2019 fixture layout is insufficient for a readable MPP project.
 */
final class Mpp14CompoundFile {
	enum Stream {
		ROOT_PROPERTIES("Props14"),
		PROJECT_PROPERTIES("Props"),
		TASK_FIXED_META("FixedMeta"),
		TASK_FIXED_DATA("FixedData"),
		TASK_VARIABLE_META("VarMeta"),
		TASK_VARIABLE_DATA("Var2Data");

		private final String name;

		Stream(String name) {
			this.name = name;
		}
	}

	private Mpp14CompoundFile() {
	}

	static byte[] assemble(Map<Stream, byte[]> streams) throws IOException {
		try (POIFSFileSystem file = new POIFSFileSystem()) {
			DirectoryEntry root = file.getRoot();
			DirectoryEntry project = root.createDirectory("   114");
			DirectoryEntry tasks = project.createDirectory("TBkndTask");
			for (Stream stream : Stream.values()) {
				byte[] data = streams.get(stream);
				if (data == null) {
					throw new IOException("Missing MPP14 stream: " + stream);
				}
				DirectoryEntry storage = switch (stream) {
					case ROOT_PROPERTIES -> root;
					case PROJECT_PROPERTIES -> project;
					case TASK_FIXED_META, TASK_FIXED_DATA, TASK_VARIABLE_META, TASK_VARIABLE_DATA -> tasks;
				};
				storage.createDocument(stream.name, new ByteArrayInputStream(data));
			}
			ByteArrayOutputStream result = new ByteArrayOutputStream();
			file.writeFilesystem(result);
			return result.toByteArray();
		}
	}
}
