/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

import org.apache.poi.hpsf.ClassID;
import org.apache.poi.hpsf.DocumentSummaryInformation;
import org.apache.poi.hpsf.PropertySet;
import org.apache.poi.hpsf.PropertySetFactory;
import org.apache.poi.hpsf.SummaryInformation;
import org.apache.poi.poifs.filesystem.DirectoryEntry;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.mpxj.ProjectProperties;

/** Creates an OLE compound document from independently encoded MPP14 tables. */
final class Mpp14CompoundFile {
	private static final String CLASS_ID = "{74B78F3A-C8C8-11D1-BE11-00C04FB6FAF1}";

	private Mpp14CompoundFile() {
	}

	static byte[] assemble(ProjectProperties properties, Map<String, byte[]> streams) throws IOException {
		try (POIFSFileSystem file = new POIFSFileSystem()) {
			DirectoryEntry root = file.getRoot();
			root.setStorageClsid(new ClassID(CLASS_ID));
			root.createDocument("\001CompObj", new ByteArrayInputStream(component()));
			SummaryInformation summary = PropertySetFactory.newSummaryInformation();
			summary.getFirstSection().setCodepage(1200);
			summary.setApplicationName("microProject");
			String title = properties.getProjectTitle() == null ? properties.getName() : properties.getProjectTitle();
			if (title != null) {
				summary.setTitle(title);
			}
			if (properties.getAuthor() != null) {
				summary.setAuthor(properties.getAuthor());
			}
			if (properties.getSubject() != null) {
				summary.setSubject(properties.getSubject());
			}
			if (properties.getComments() != null) {
				summary.setComments(properties.getComments());
			}
			if (properties.getKeywords() != null) summary.setKeywords(properties.getKeywords());
			if (properties.getTemplate() != null) summary.setTemplate(properties.getTemplate());
			DocumentSummaryInformation document = PropertySetFactory.newDocumentSummaryInformation();
			document.getFirstSection().setCodepage(1200);
			if (properties.getCompany() != null) {
				document.setCompany(properties.getCompany());
			}
			if (properties.getManager() != null) {
				document.setManager(properties.getManager());
			}
			if (properties.getCategory() != null) document.setCategory(properties.getCategory());
			if (properties.getPresentationFormat() != null) document.setPresentationFormat(properties.getPresentationFormat());
			if (properties.getLanguage() != null) document.setLanguage(properties.getLanguage());
			if (properties.getContentType() != null) document.setContentType(properties.getContentType());
			if (properties.getContentStatus() != null) document.setContentStatus(properties.getContentStatus());
			if (properties.getDocumentVersion() != null) document.setDocumentVersion(properties.getDocumentVersion());
			writeProperties(summary, root, SummaryInformation.DEFAULT_STREAM_NAME);
			writeProperties(document, root, DocumentSummaryInformation.DEFAULT_STREAM_NAME);
			for (var entry : new TreeMap<>(streams).entrySet()) {
				String[] parts = entry.getKey().split("/");
				DirectoryEntry parent = root;
				for (int i = 0; i < parts.length - 1; i++) {
					String name = parts[i];
					parent = parent.hasEntry(name) ? (DirectoryEntry) parent.getEntry(name) : parent.createDirectory(name);
				}
				parent.createDocument(parts[parts.length - 1], new ByteArrayInputStream(entry.getValue()));
			}
			ByteArrayOutputStream result = new ByteArrayOutputStream();
			file.writeFilesystem(result);
			return result.toByteArray();
		}
	}

	private static void writeProperties(PropertySet properties, DirectoryEntry root, String name) throws IOException {
		try {
			properties.write(root, name);
		} catch (org.apache.poi.hpsf.WritingNotSupportedException ex) {
			throw new IOException("Cannot write " + name, ex);
		}
	}

	private static byte[] component() {
		ByteBuffer data = Mpp14Binary.buffer(115);
		data.putInt(0xfffe0001).putInt(0x0a03).putInt(-1);
		new ClassID(CLASS_ID).write(data.array(), 12);
		data.position(28);
		for (String value : new String[] { "Microsoft Project 16.0", "MSProject.MPP14", "MSProject.Project.9" }) {
			byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
			data.putInt(bytes.length + 1).put(bytes).put((byte) 0);
		}
		data.putInt(0x71b239f4).putInt(0).putInt(0).putInt(0);
		return data.array();
	}
}
