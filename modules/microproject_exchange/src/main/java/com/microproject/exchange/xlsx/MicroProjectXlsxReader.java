/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.exchange.xlsx;

import static com.microproject.exchange.xlsx.XlsxFormatIdentifiers.*;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


import org.mpxj.MPXJException;
import org.mpxj.Duration;
import org.mpxj.RelationType;
import org.mpxj.TimeUnit;
import org.mpxj.ProjectFile;
import org.mpxj.reader.AbstractProjectReader;
import org.mpxj.mspdi.MSPDIReader;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.microproject.model.task.Project;
import com.microproject.persistence.data.DocumentData;
import com.microproject.exchange.serialize.Serializer;
import com.microproject.util.SafeObjectInput;

public class MicroProjectXlsxReader extends AbstractProjectReader {
	private static final Logger logger = Logger.getLogger(MicroProjectXlsxReader.class.getName());
	private static final String TASKS_SHEET = "Tasks";
	private static final String RESOURCES_SHEET = "Resources";
	private static final String ASSIGNMENTS_SHEET = "Assignments";
	private static final String DEPENDENCIES_SHEET = "Dependencies";
	private byte[] embeddedMspdiXml;

	/** The result selected by a single workbook read. Unreadable formats are reported as MPXJException. */
	public sealed interface WorkbookImport permits NativeWorkbook, ConvertedWorkbook { }
	public record NativeWorkbook(Project project) implements WorkbookImport { }
	/** The selected embedded XML is null for a summary-only workbook. */
	public record ConvertedWorkbook(ProjectFile projectFile, byte[] embeddedMspdiXml) implements WorkbookImport { }

	private static final class WorkbookMetadata {
		private final String kind;
		private final boolean canonical;

		private WorkbookMetadata(String kind, boolean canonical) {
			this.kind = kind;
			this.canonical = canonical;
		}
	}

	public ProjectFile read(String fileName) throws MPXJException {
		return read(new File(fileName));
	}

	public List<ProjectFile> readAll(String fileName) throws MPXJException {
		return Collections.singletonList(read(fileName));
	}

	public ProjectFile read(File file) throws MPXJException {
		try (FileInputStream in = new FileInputStream(file)) {
			return read(in);
		} catch (Exception e) {
			throw new MPXJException("Failed to read microProject XLSX file", e);
		}
	}

	public List<ProjectFile> readAll(File file) throws MPXJException {
		return Collections.singletonList(read(file));
	}

	public ProjectFile read(InputStream in) throws MPXJException {
		embeddedMspdiXml = null;
		ConvertedWorkbook result;
		try (XSSFWorkbook workbook = new XSSFWorkbook(in)) {
			// The ProjectFile-only reader cannot return a native microProject model.
			result = readConvertedWorkbook(workbook, readWorkbookMetadata(workbook));
		} catch (IOException | RuntimeException failure) {
			throw new MPXJException("Failed to read microProject XLSX stream", failure);
		}
		embeddedMspdiXml = result.embeddedMspdiXml();
		return result.projectFile();
	}

	/** Reads an already bounded XLSX input once, preferring its native payload when present. */
	public WorkbookImport readForImport(byte[] data) throws MPXJException {
		embeddedMspdiXml = null;
		try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(data))) {
			WorkbookMetadata metadata = readWorkbookMetadata(workbook);
			Project nativeProject = readNativeWorkbook(workbook, metadata);
			if (nativeProject != null)
				return new NativeWorkbook(nativeProject);
			return readConvertedWorkbook(workbook, metadata);
		} catch (IOException | RuntimeException failure) {
			throw new MPXJException("Failed to read microProject XLSX stream", failure);
		}
	}

	private ConvertedWorkbook readConvertedWorkbook(XSSFWorkbook workbook, WorkbookMetadata metadata) throws MPXJException {
		ConvertedWorkbook result = readPayload(workbook, metadata);
		if (result == null)
			result = readEmbeddedMspdi(workbook, metadata);
		if (result == null)
			result = new ConvertedWorkbook(readSummaryProject(workbook), null);
		addListenersToProject(result.projectFile());
		return result;
	}

	/** Returns the MSPDI payload selected by this read, clearing it for reuse. */
	public byte[] consumeEmbeddedMspdiXml() {
		byte[] result = embeddedMspdiXml;
		embeddedMspdiXml = null;
		return result == null ? null : result.clone();
	}

	public List<ProjectFile> readAll(InputStream in) throws MPXJException {
		return Collections.singletonList(read(in));
	}

	private WorkbookMetadata readWorkbookMetadata(XSSFWorkbook workbook) throws MPXJException {
		Sheet sheet = workbook.getSheet(META_SHEET);
		boolean canonical = sheet != null;
		if (sheet == null) {
			sheet = workbook.getSheet(LEGACY_META_SHEET);
		}
		if (sheet == null) {
			return new WorkbookMetadata(null, false);
		}
		String kind = stringCell(sheet.getRow(0), 1);
		String version = stringCell(sheet.getRow(1), 1);
		String kindLabel = stringCell(sheet.getRow(0), 0);
		String versionLabel = stringCell(sheet.getRow(1), 0);
		boolean supported = canonical
			? (CURRENT_KIND.equals(kind) && NATIVE_VERSION.equals(version))
				|| (PROJECT_FILE_KIND.equals(kind) && PROJECT_FILE_VERSION.equals(version))
			: (LEGACY_KIND.equals(kind) && NATIVE_VERSION.equals(version))
				|| (PROJECT_FILE_KIND.equals(kind) && PROJECT_FILE_VERSION.equals(version));
		boolean validLabels = WORKBOOK_KIND_LABEL.equals(kindLabel) && SCHEMA_VERSION_LABEL.equals(versionLabel);
		boolean legacyWriterLabelsMissing = !canonical && kindLabel.isEmpty() && versionLabel.isEmpty();
		if ((!validLabels && !legacyWriterLabelsMissing) || !supported) {
			throw new MPXJException("Invalid " + (canonical ? "canonical" : "legacy") + " XLSX metadata");
		}
		return new WorkbookMetadata(kind, canonical);
	}

	public static Project readMicroProjectProject(File file) throws Exception {
		try (FileInputStream in = new FileInputStream(file)) {
			return readMicroProjectProject(in);
		}
	}

	public static Project readMicroProjectProject(InputStream in) throws Exception {
		try (XSSFWorkbook workbook = new XSSFWorkbook(in)) {
			MicroProjectXlsxReader reader = new MicroProjectXlsxReader();
			return reader.readNativeWorkbook(workbook, reader.readWorkbookMetadata(workbook));
		}
	}

	private Project readNativeWorkbook(XSSFWorkbook workbook, WorkbookMetadata metadata) throws MPXJException {
		Sheet sheet = workbook.getSheet(NATIVE_DATA_SHEET);
		boolean canonicalPayload = sheet != null;
		if (sheet == null && !metadata.canonical) {
			sheet = workbook.getSheet(LEGACY_NATIVE_DATA_SHEET);
		}
		if (sheet == null) {
			return null;
		}
		if (canonicalPayload && metadata.canonical && !CURRENT_KIND.equals(metadata.kind)) {
			throw new MPXJException("Canonical native XLSX payload conflicts with workbook metadata");
		}
		try {
			String expectedMarker = canonicalPayload ? CURRENT_NATIVE_MARKER : LEGACY_NATIVE_MARKER;
			if (!expectedMarker.equals(stringCell(sheet.getRow(0), 0))) {
				throw new MPXJException("Invalid native XLSX payload marker");
			}
			StringBuilder encoded = new StringBuilder();
			for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
				Row row = sheet.getRow(rowIndex);
				if (row != null && row.getCell(0) != null) {
					encoded.append(stringCell(row, 0));
				}
			}
			if (encoded.length() == 0) {
				throw new MPXJException("Empty native XLSX payload");
			}
			byte[] serialized = Base64.getDecoder().decode(encoded.toString());
			try (var objectIn = SafeObjectInput.create(new ByteArrayInputStream(serialized))) {
				Object value = objectIn.readObject();
				if (!(value instanceof DocumentData)) {
					throw new MPXJException("Invalid native XLSX payload");
				}
				Project project = new Serializer().deserializeLocalDocument((DocumentData) value);
				if (project == null)
					throw new MPXJException("Invalid native XLSX payload");
				return project;
			}
		} catch (Exception e) {
			if (canonicalPayload) {
				throw new MPXJException("Failed to read canonical MicroProject XLSX payload", e);
			}
			logger.log(Level.WARNING, "Ignoring unusable legacy native XLSX payload", e);
			return null;
		} catch (LinkageError e) {
			if (canonicalPayload) {
				throw new MPXJException("Failed to read canonical MicroProject XLSX payload", new Exception(e));
			}
			logger.log(Level.WARNING, "Ignoring unusable legacy native XLSX payload", e);
			return null;
		}
	}

	private ConvertedWorkbook readPayload(XSSFWorkbook workbook, WorkbookMetadata metadata) throws MPXJException {
		Sheet sheet = workbook.getSheet(DATA_SHEET);
		boolean canonicalPayload = sheet != null;
		if (sheet == null && !metadata.canonical) {
			sheet = workbook.getSheet(LEGACY_DATA_SHEET);
		}
		if (sheet == null) {
			return null;
		}
		if (canonicalPayload) {
			String payloadKind = stringCell(sheet.getRow(0), 1);
			boolean validKind = CURRENT_KIND.equals(payloadKind) || PROJECT_FILE_KIND.equals(payloadKind);
			if (!PAYLOAD_KIND_LABEL.equals(stringCell(sheet.getRow(0), 0))
					|| !PAYLOAD_LABEL.equals(stringCell(sheet.getRow(1), 0)) || !validKind
					|| (metadata.canonical && !payloadKind.equals(metadata.kind))) {
				throw new MPXJException("Invalid canonical MSPDI XLSX payload metadata");
			}
		}
		StringBuilder xml = new StringBuilder();
		for (int rowIndex = 2; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
			Row row = sheet.getRow(rowIndex);
			if (row == null || row.getCell(0) == null) {
				continue;
			}
			xml.append(row.getCell(0).getStringCellValue());
		}
		if (xml.length() == 0) {
			if (canonicalPayload) {
				throw new MPXJException("Empty canonical MSPDI XLSX payload");
			}
			return null;
		}
		return convertMspdi(xml.toString());
	}

	private ConvertedWorkbook readEmbeddedMspdi(XSSFWorkbook workbook, WorkbookMetadata metadata) throws MPXJException {
		if (metadata.canonical) {
			return null;
		}
		Sheet sheet = workbook.getSheet(LEGACY_EMBEDDED_MSPDI_SHEET);
		if (sheet == null) {
			return null;
		}
		StringBuilder xml = new StringBuilder();
		for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
			Row row = sheet.getRow(rowIndex);
			if (row == null) {
				continue;
			}
			xml.append(stringCell(row, 0));
		}
		String source = xml.toString();
		if (source.length() == 0) {
			return null;
		}
		return convertMspdi(source);
	}

	private static ConvertedWorkbook convertMspdi(String source) throws MPXJException {
		byte[] xml = source.getBytes(StandardCharsets.UTF_8);
		return new ConvertedWorkbook(new MSPDIReader().read(new ByteArrayInputStream(xml)), xml);
	}

	private ProjectFile readSummaryProject(XSSFWorkbook workbook) {
		ProjectFile project = new ProjectFile();
		project.addDefaultBaseCalendar();
		Map<Integer, org.mpxj.Task> tasks = readTasks(project, workbook.getSheet(TASKS_SHEET));
		Map<Integer, org.mpxj.Resource> resources = readResources(project, workbook.getSheet(RESOURCES_SHEET));
		readAssignments(workbook.getSheet(ASSIGNMENTS_SHEET), tasks, resources);
		readDependencies(workbook.getSheet(DEPENDENCIES_SHEET), tasks);
		return project;
	}

	private Map<Integer, org.mpxj.Task> readTasks(ProjectFile project, Sheet sheet) {
		Map<Integer, org.mpxj.Task> tasks = new LinkedHashMap<Integer, org.mpxj.Task>();
		Map<Integer, Integer> parentUniqueIds = new LinkedHashMap<Integer, Integer>();
		if (sheet == null) {
			return tasks;
		}
		for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
			Row row = sheet.getRow(rowIndex);
			if (row == null || isBlank(row)) {
				continue;
			}
			org.mpxj.Task task = project.addTask();
			Integer uid = integerCell(row, 0);
			Integer id = integerCell(row, 1);
			if (uid != null) {
				task.setUniqueID(uid);
				tasks.put(uid, task);
				Integer parentUniqueId = integerCell(row, 2);
				if (parentUniqueId != null) {
					parentUniqueIds.put(uid, parentUniqueId);
				}
			}
			if (id != null) {
				task.setID(id);
			}
			task.setName(stringCell(row, 3));
			task.setNotes(stringCell(row, 4));
			if (dateCell(row, 5) != null) {
				task.setStart(com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(dateCell(row, 5)));
			}
			if (dateCell(row, 6) != null) {
				task.setFinish(com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(dateCell(row, 6)));
			}
			Double percent = doubleCell(row, 7);
			if (percent != null) {
				task.setPercentageComplete(percent);
			}
			String wbs = stringCell(row, 8);
			if (wbs.length() > 0) {
				task.setWBS(wbs);
			}
		}
		validateParentUniqueIds(tasks, parentUniqueIds);
		// Resolve parent references after the UID index is complete.
		for (Map.Entry<Integer, Integer> entry : parentUniqueIds.entrySet()) {
			org.mpxj.Task task = tasks.get(entry.getKey());
			org.mpxj.Task parent = tasks.get(entry.getValue());
			parent.addChildTask(task);
			project.getChildTasks().remove(task);
		}
		return tasks;
	}

	private void validateParentUniqueIds(Map<Integer, org.mpxj.Task> tasks, Map<Integer, Integer> parentUniqueIds) {
		for (Map.Entry<Integer, Integer> entry : parentUniqueIds.entrySet()) {
			Integer taskUniqueId = entry.getKey();
			Integer parentUniqueId = entry.getValue();
			if (taskUniqueId.equals(parentUniqueId)) {
				throw new IllegalArgumentException("Task UID " + taskUniqueId + " cannot be its own parent");
			}
			if (!tasks.containsKey(parentUniqueId)) {
				throw new IllegalArgumentException("ParentUniqueID " + parentUniqueId + " references no task");
			}
		}

		Map<Integer, Boolean> visited = new HashMap<Integer, Boolean>();
		for (Integer start : parentUniqueIds.keySet()) {
			if (Boolean.TRUE.equals(visited.get(start))) {
				continue;
			}
			List<Integer> path = new ArrayList<Integer>();
			Integer current = start;
			while (current != null && !Boolean.TRUE.equals(visited.get(current))) {
				if (Boolean.FALSE.equals(visited.get(current))) {
					throw new IllegalArgumentException("ParentUniqueID relationships contain a cycle at task UID " + current);
				}
				visited.put(current, Boolean.FALSE);
				path.add(current);
				current = parentUniqueIds.get(current);
			}
			for (Integer taskUniqueId : path) {
				visited.put(taskUniqueId, Boolean.TRUE);
			}
		}
	}

	private Map<Integer, org.mpxj.Resource> readResources(ProjectFile project, Sheet sheet) {
		Map<Integer, org.mpxj.Resource> resources = new LinkedHashMap<Integer, org.mpxj.Resource>();
		if (sheet == null) {
			return resources;
		}
		for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
			Row row = sheet.getRow(rowIndex);
			if (row == null || isBlank(row)) {
				continue;
			}
			org.mpxj.Resource resource = project.addResource();
			Integer uid = integerCell(row, 0);
			Integer id = integerCell(row, 1);
			if (uid != null) {
				resource.setUniqueID(uid);
				resources.put(uid, resource);
			}
			if (id != null) {
				resource.setID(id);
			}
			resource.setName(stringCell(row, 2));
			resource.setNotes(stringCell(row, 3));
			resource.setGroup(stringCell(row, 4));
			resource.setEmailAddress(stringCell(row, 5));
			Double maxUnits = doubleCell(row, 6);
			if (maxUnits != null) {
				resource.getAvailability().add(new org.mpxj.Availability(
					org.mpxj.common.LocalDateTimeHelper.START_DATE_NA, org.mpxj.AvailabilityTable.END_DATE_NA, maxUnits));
			}
		}
		return resources;
	}

	private void readAssignments(Sheet sheet, Map<Integer, org.mpxj.Task> tasks, Map<Integer, org.mpxj.Resource> resources) {
		if (sheet == null) {
			return;
		}
		for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
			Row row = sheet.getRow(rowIndex);
			if (row == null || isBlank(row)) {
				continue;
			}
			Integer taskUid = integerCell(row, 0);
			Integer resourceUid = integerCell(row, 1);
			org.mpxj.Task task = tasks.get(taskUid);
			org.mpxj.Resource resource = resources.get(resourceUid);
			if (task == null || resource == null) {
				continue;
			}
			org.mpxj.ResourceAssignment assignment = task.addResourceAssignment(resource);
			Double units = doubleCell(row, 2);
			if (units != null) {
				assignment.setUnits(units);
			}
		}
	}

	private void readDependencies(Sheet sheet, Map<Integer, org.mpxj.Task> tasks) {
		if (sheet == null) {
			return;
		}
		for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
			Row row = sheet.getRow(rowIndex);
			if (row == null || isBlank(row)) {
				continue;
			}
			Integer successorUid = integerCell(row, 0);
			Integer predecessorUid = integerCell(row, 1);
			org.mpxj.Task successor = tasks.get(successorUid);
			org.mpxj.Task predecessor = tasks.get(predecessorUid);
			if (successor == null || predecessor == null) {
				continue;
			}
			int relationType = integerCell(row, 2) == null ? RelationType.FINISH_START.getValue() : integerCell(row, 2).intValue();
			Duration lag = durationCell(row, 3);
			successor.addPredecessor(new org.mpxj.Relation.Builder().predecessorTask(predecessor)
					.type(RelationType.getInstance(relationType))
					.lag(lag == null ? Duration.getInstance(0, TimeUnit.DAYS) : lag));
		}
	}

	private static final long ENCODED_LAG_THRESHOLD = 1L << 57; // unit flags occupy bits 57+, plain millis never reach this

	/**
	 * Reads the Dependencies sheet Lag cell (issue #162). Supported forms:
	 * <ul>
	 * <li>plain milliseconds (current MicroProjectXlsxWriter format)</li>
	 * <li>the old encoded long (unit flags in bits 57+) for backward compatibility</li>
	 * <li>{@code %<fraction>} / {@code e%<fraction>} percent lags</li>
	 * <li>MPXJ {@code Duration#toString()} form (e.g. {@code 2.0d}, {@code -1.0h}, {@code 90.0m})</li>
	 * </ul>
	 * Returns null when the cell is empty or unparseable (caller falls back to zero).
	 */
	private Duration durationCell(Row row, int column) {
		Cell cell = row.getCell(column);
		if (cell == null) {
			return null;
		}
		if (cell.getCellType() == CellType.NUMERIC) {
			long value = (long) cell.getNumericCellValue();
			if (Math.abs(value) >= ENCODED_LAG_THRESHOLD) {
				return decodeEncodedLag(value); // old writer format
			}
			return Duration.getInstance(value / 60000.0, TimeUnit.MINUTES); // plain millis
		}
		String text = stringCell(row, column).trim();
		if (text.length() == 0) {
			return null;
		}
		if (text.startsWith("%") || text.startsWith("e%")) {
			boolean elapsed = text.startsWith("e");
			try {
				double fraction = Double.parseDouble(text.substring(elapsed ? 2 : 1));
				return Duration.getInstance(fraction * 100.0,
						elapsed ? TimeUnit.ELAPSED_PERCENT : TimeUnit.PERCENT);
			} catch (NumberFormatException e) {
				return null;
			}
		}
		Matcher matcher = MPXJ_DURATION_PATTERN.matcher(text);
		if (matcher.matches()) {
			double value = Double.parseDouble(matcher.group(2));
			if (matcher.group(1) != null) {
				value = -value;
			}
			boolean elapsed = matcher.group(3) != null;
			TimeUnit unit = mpxjUnit(matcher.group(4), elapsed);
			return Duration.getInstance(value, unit);
		}
		return null;
	}

	private static final Pattern MPXJ_DURATION_PATTERN =
			Pattern.compile("^(-)?(\\d+(?:\\.\\d+)?)(e)?([mhdw]|mo|y|%)$");

	private static TimeUnit mpxjUnit(String unit, boolean elapsed) {
		switch (unit) {
		case "m": return elapsed ? TimeUnit.ELAPSED_MINUTES : TimeUnit.MINUTES;
		case "h": return elapsed ? TimeUnit.ELAPSED_HOURS : TimeUnit.HOURS;
		case "d": return elapsed ? TimeUnit.ELAPSED_DAYS : TimeUnit.DAYS;
		case "w": return elapsed ? TimeUnit.ELAPSED_WEEKS : TimeUnit.WEEKS;
		case "mo": return elapsed ? TimeUnit.ELAPSED_MONTHS : TimeUnit.MONTHS;
		case "y": return elapsed ? TimeUnit.ELAPSED_YEARS : TimeUnit.YEARS;
		case "%": return elapsed ? TimeUnit.ELAPSED_PERCENT : TimeUnit.PERCENT;
		default: return TimeUnit.MINUTES;
		}
	}

	/**
	 * Decodes the old MicroProjectXlsxWriter format: a datatype Duration encoded
	 * long (millis in the low bits, unit flags in bits 57+).
	 */
	private static Duration decodeEncodedLag(long encoded) {
		int type = com.microproject.datatype.Duration.getType(encoded);
		if (type == com.microproject.datatype.TimeUnit.PERCENT) {
			return Duration.getInstance(com.microproject.datatype.Duration.getPercentAsDecimal(encoded) * 100.0, TimeUnit.PERCENT);
		}
		if (type == com.microproject.datatype.TimeUnit.ELAPSED_PERCENT) {
			return Duration.getInstance(com.microproject.datatype.Duration.getPercentAsDecimal(encoded) * 100.0, TimeUnit.ELAPSED_PERCENT);
		}
		long millis = com.microproject.datatype.Duration.millis(encoded);
		TimeUnit unit = mpxjUnit(unitSuffix(type), com.microproject.datatype.Duration.isElapsed(encoded));
		return Duration.getInstance(millis / 60000.0, unit);
	}

	private static String unitSuffix(int type) {
		switch (type) {
		case com.microproject.datatype.TimeUnit.MINUTES: case com.microproject.datatype.TimeUnit.ELAPSED_MINUTES: return "m";
		case com.microproject.datatype.TimeUnit.HOURS: case com.microproject.datatype.TimeUnit.ELAPSED_HOURS: return "h";
		case com.microproject.datatype.TimeUnit.DAYS: case com.microproject.datatype.TimeUnit.ELAPSED_DAYS: return "d";
		case com.microproject.datatype.TimeUnit.WEEKS: case com.microproject.datatype.TimeUnit.ELAPSED_WEEKS: return "w";
		case com.microproject.datatype.TimeUnit.MONTHS: case com.microproject.datatype.TimeUnit.ELAPSED_MONTHS: return "mo";
		case com.microproject.datatype.TimeUnit.YEARS: case com.microproject.datatype.TimeUnit.ELAPSED_YEARS: return "y";
		default: return "m";
		}
	}

	private boolean isBlank(Row row) {
		for (int i = 0; i <= 8; i++) {
			if (stringCell(row, i).length() > 0) {
				return false;
			}
		}
		return true;
	}

	private String stringCell(Row row, int column) {
		if (row == null) {
			return "";
		}
		Cell cell = row.getCell(column);
		if (cell == null) {
			return "";
		}
		switch (cell.getCellType()) {
		case NUMERIC:
			double value = cell.getNumericCellValue();
			long asLong = (long) value;
			return Double.compare(value, asLong) == 0 ? String.valueOf(asLong) : String.valueOf(value);
		case STRING:
			return cell.getStringCellValue();
		case BOOLEAN:
			return String.valueOf(cell.getBooleanCellValue());
		default:
			return "";
		}
	}

	private Integer integerCell(Row row, int column) {
		Double value = doubleCell(row, column);
		return value == null ? null : Integer.valueOf(value.intValue());
	}

	private Double doubleCell(Row row, int column) {
		Cell cell = row.getCell(column);
		if (cell == null) {
			return null;
		}
		if (cell.getCellType() == CellType.NUMERIC) {
			return Double.valueOf(cell.getNumericCellValue());
		}
		String text = stringCell(row, column);
		if (text.length() == 0) {
			return null;
		}
		try {
			return Double.valueOf(text);
		} catch (NumberFormatException e) {
			// A non-numeric text cell in a numeric column degrades to null so one
			// bad cell is skipped instead of failing the whole import (issue #186).
			return null;
		}
	}

	private java.util.Date dateCell(Row row, int column) {
		Double value = doubleCell(row, column);
		return value == null || value.longValue() <= 0L ? null : new java.util.Date(value.longValue());
	}
}
