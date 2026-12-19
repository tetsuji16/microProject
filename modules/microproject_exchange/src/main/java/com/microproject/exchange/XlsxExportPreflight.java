/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

/** Checks the generated workbook's readable XML envelope, not the native project roundtrip. */
final class XlsxExportPreflight {
	private XlsxExportPreflight() { }

	static void validate(Path stagedFile) throws Exception {
		BoundedInput.checkStagedXlsxSize(Files.size(stagedFile));
		try (var packageFile = OPCPackage.open(stagedFile.toFile(), PackageAccess.READ)) {
			var workbook = new XSSFReader(packageFile);
			checkXml(workbook.getSharedStringsData());
			for (var worksheets = workbook.getSheetsData(); worksheets.hasNext();) {
				checkXml(worksheets.next());
			}
		}
	}

	private static void checkXml(InputStream input) throws Exception {
		if (input == null) return; // A valid workbook using inline strings has no shared strings part.
		try (input) {
			// Follow POI's normal restrictive limits without allocating cells or native project objects.
			var parser = XMLHelper.newXMLReader();
			parser.setContentHandler(new DefaultHandler());
			parser.parse(new InputSource(input));
		}
	}
}
