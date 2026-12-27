/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.costing.CostRate;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class MaterialMpoRoundTripTest {
	private static final long START = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
	private static final long TWO_HOURS = 7_200_000L;
	private static final String TASK = "Mixed resource task";
	private static final String WORKER = "Labor";
	private static final String MATERIAL = "Consumable";

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@ValueSource(doubles = { 0D, 12.34D })
	void fixedMaterialAndWorkSurviveTwoTransactionalSavesAndOpens(double unitPrice, @TempDir Path dir) throws Exception {
		Project source = laborProject();
		Path original = dir.resolve("original.mpo");
		save(source, original);
		addMaterial(source, unitPrice);
		State expected = state(source);
		assertEquals(ResourceType.Kind.MATERIAL, expected.material().type());
		assertEquals("kg", expected.material().label());
		assertEquals(TimeUnit.NON_TEMPORAL, expected.material().rateUnit());
		assertEquals(unitPrice, expected.material().rateValue());
		assertEquals(2.5D, expected.material().units());
		assertEquals(unitPrice * 2.5D, expected.material().cost(), 1e-9);
		assertEquals(START, expected.material().start());
		assertEquals(START + TWO_HOURS, expected.material().end());
		assertFalse(expected.material().temporal());
		assertTrue(expected.labor().temporal());
		assertEquals(TWO_HOURS, expected.labor().work());

		save(source, original);
		byte[] saved = Files.readAllBytes(original);
		assertNativeXml(original, unitPrice);
		Project first = open(original);
		assertEquals(expected, state(first), "file-backed native reopen");
		assertArrayEquals(saved, Files.readAllBytes(original), "open alone must not rewrite the archive");

		Path second = dir.resolve("save-as.mpo");
		save(first, second);
		byte[] savedAs = Files.readAllBytes(second);
		assertEquals(expected, state(open(second)), "second native save/open");
		if (unitPrice != 0D)
			assertOpenInNewProcess(second, expected, dir);
		assertArrayEquals(savedAs, Files.readAllBytes(second));
	}

	@ParameterizedTest
	@ValueSource(doubles = { 0.5D, 1D })
	void ordinaryTaskProgressPreservesExistingMaterialActualCostAndDates(double progress, @TempDir Path dir) throws Exception {
		Project source = laborProject();
		addMaterial(source, 12.34D);
		task(source).setPercentComplete(progress);
		source.recalculate();
		State expected = state(source);
		assertEquals(START, expected.material().actualStart());
		assertEquals(START + Math.round(TWO_HOURS * progress), expected.material().stop());
		assertEquals(30.85D, expected.material().actualCost(), 1e-9);
		assertEquals(0L, expected.material().actual(), "the existing fixed material model has no actual work quantity");
		Path file = dir.resolve("progress.mpo");
		save(source, file);
		Project restored = open(file);
		assertEquals(expected, state(restored));
		Path savedAs = dir.resolve("progress-saved-as.mpo");
		save(restored, savedAs);
		assertEquals(expected, state(open(savedAs)));
	}

	@Test
	void anExplicitActualStartWithoutCompletedDurationSurvivesNativeMpo(@TempDir Path dir) throws Exception {
		Project source = laborProject();
		addMaterial(source, 12.34D);
		assignment(task(source), MATERIAL).setActualStart(START);
		State expected = state(source);
		assertEquals(START, expected.material().actualStart());
		assertEquals(0L, expected.material().stop());
		assertEquals(0L, expected.material().actualFinish());
		Path file = dir.resolve("initial-actual-start.mpo");
		save(source, file);
		Project reopened = open(file);
		assertEquals(expected, state(reopened));
		Path copy = dir.resolve("initial-actual-start-copy.mpo");
		save(reopened, copy);
		assertEquals(expected, state(open(copy)));
	}

	@Test
	void selectedMaterialCostRateTableRetainsItsNonzeroUnitlessRow(@TempDir Path dir) throws Exception {
		Project project = laborProject();
		addMaterial(project, 12.34D);
		Assignment assignment = assignment(task(project), MATERIAL);
		var otherRate = (CostRate) assignment.getResource().getCostRateTable(CostRateIndex.Kind.B).getList().getFirst();
		otherRate.setStandardRate(new Rate(9.755D, TimeUnit.NON_TEMPORAL));
		assignment.setCostRateIndex(CostRateIndex.Kind.B);
		assignment.setDelay(1_800_000L);
		assignment.adjustRemainingDuration(TWO_HOURS - 1_800_000L, false);
		project.recalculate();
		var expected = state(project);
		assertEquals(START + 1_800_000L, expected.material().start());
		assertEquals(24.3875D, assignment.getCost(null), 1e-9);

		Path archive = dir.resolve("alternate-rate.mpo");
		save(project, archive);
		assertRawMaterialRateRow(archive, 9.755D);
		Project reopened = open(archive);
		assertEquals(expected, state(reopened));
		Assignment restored = assignment(task(reopened), MATERIAL);
		assertEquals(CostRateIndex.Kind.B, restored.getCostRateIndexKind());
		var restoredOtherRate = (CostRate) restored.getResource().getCostRateTable(CostRateIndex.Kind.B).getList().getFirst();
		assertEquals(TimeUnit.NON_TEMPORAL, restoredOtherRate.getStandardRate().getTimeUnit());
		assertEquals(9.755D, restoredOtherRate.getStandardRate().getValue());
		assertEquals(24.3875D, restored.getCost(null), 1e-9);
	}

	@Test
	void enteredMaterialRatesKeepSubcentsAcrossDatedTables(@TempDir Path dir) throws Exception {
		Project source = laborProject();
		addMaterial(source, 12.34D);
		NormalTask task = task(source);
		Assignment material = assignment(task, MATERIAL);
		var owner = material.getResource();
		var field = Configuration.getFieldFromId("Field.standardRate");
		long change = START - 3_600_000L;
		long later = START + 86_400_000L;
		var materialB = owner.getCostRateTable(CostRateIndex.Kind.B);
		var materialC = owner.getCostRateTable(CostRateIndex.Kind.C);
		var initialB = (CostRate) materialB.getList().getFirst();
		var currentB = (CostRate) materialB.newValueObject(change);
		var futureB = (CostRate) materialB.newValueObject(later);
		var initialC = (CostRate) materialC.getList().getFirst();
		var currentC = (CostRate) materialC.newValueObject(change);
		field.setText(initialB, "9.755", null);
		field.setText(currentB, "17.255", null);
		field.setText(futureB, "23.135", null);
		field.setText(initialC, "3.145", null);
		field.setText(currentC, "13.165", null);
		currentB.setCostPerUse(1.125D);
		assertThrows(com.microproject.field.FieldParseException.class, () -> field.setText(currentB, "19/h", null));
		assertRate(currentB, 17.255D);
		Rate redisplayed = (Rate) field.getFormat(currentB).parseObject(field.getText(currentB, null));
		assertEquals(17.255D, redisplayed.getValue(), "the money editor must not round used input on redisplay");

		var labor = assignment(task, WORKER).getResource();
		var laborA = (CostRate) labor.getCostRateTable(CostRateIndex.Kind.A).getList().getFirst();
		field.setText(laborA, "56", null);
		assertEquals(TimeUnit.HOURS, laborA.getStandardRate().getTimeUnit());
		assertEquals(56D / 3_600_000D, laborA.getStandardRate().getValue(), 1e-15);
		assertRate(initialB, 9.755D);
		assertRate(currentB, 17.255D);
		assertRate(futureB, 23.135D);
		assertRate(initialC, 3.145D);
		assertRate(currentC, 13.165D);

		var other = source.getResourcePool().newResourceInstance();
		other.setName("Other material");
		other.setResourceTypeKind(ResourceType.Kind.MATERIAL);
		other.setMaterialLabel("m");
		var otherB = other.getCostRateTable(CostRateIndex.Kind.B);
		field.setText((CostRate) otherB.newValueObject(change), "101.075", null);
		material.setCostRateIndex(CostRateIndex.Kind.B);
		source.recalculate();
		State expected = state(source);
		// Cost per use of a material is charged once (#3385).
		assertEquals(44.2625D, expected.material().cost(), 1e-9);
		Path archive = dir.resolve("entered-rates.mpo");
		save(source, archive);
		Project reopened = open(archive);
		assertEquals(expected, state(reopened));
		assertEnteredRates(reopened, change, later);
		Path second = dir.resolve("entered-rates-save-as.mpo");
		save(reopened, second);
		Project again = open(second);
		assertEquals(expected, state(again));
		assertEnteredRates(again, change, later);
		assertOpenInNewProcess(second, expected, dir);
	}

	@Test
	void materialWriterRetainsScalarAndDatedRateDecimals(@TempDir Path dir) throws Exception {
		Project source = laborProject();
		addMaterial(source, 12.34D);
		var material = assignment(task(source), MATERIAL);
		var owner = material.getResource();
		var standardRate = Configuration.getFieldFromId("Field.standardRate");
		var initial = (CostRate) owner.getCostRateTable(CostRateIndex.Kind.A).getList().getFirst();
		standardRate.setText(initial, "12.34567890123456", null);
		initial.setCostPerUse(1.1234567891234D);
		long effective = START - 3_600_000L;
		var dated = (CostRate) owner.getCostRateTable(CostRateIndex.Kind.B).newValueObject(effective);
		standardRate.setText(dated, "0.00123456789", null);
		dated.setCostPerUse(0.0011259D);
		material.setCostRateIndex(CostRateIndex.Kind.B);
		source.recalculate();
		State expected = state(source);
		assertEquals(0.00123456789D * 2.5D + 0.0011259D, expected.material().cost(), 1e-15);

		Path first = dir.resolve("precise-rates.mpo");
		save(source, first);
		Project reopened = open(first);
		assertExactPriceAndPerUse(reopened, effective);
		assertEquals(expected, state(reopened));
		Path second = dir.resolve("precise-rates-copy.mpo");
		save(reopened, second);
		Project reopenedAgain = open(second);
		assertExactPriceAndPerUse(reopenedAgain, effective);
		assertEquals(expected, state(reopenedAgain));
	}

	private static void assertExactPriceAndPerUse(Project project, long effective) {
		var resource = assignment(task(project), MATERIAL).getResource();
		var scalar = (CostRate) resource.getCostRateTable(CostRateIndex.Kind.A).getList().getFirst();
		assertRate(scalar, 12.34567890123456D);
		assertEquals(1.1234567891234D, scalar.getCostPerUse());
		var dated = assertEffectiveRate(resource.getCostRateTable(CostRateIndex.Kind.B), effective);
		assertRate(dated, 0.00123456789D);
		assertEquals(0.0011259D, dated.getCostPerUse());
	}

	@Test
	void ordinaryMaterialQuantityEditRetainsSubsecondBoundsAndProratedCost(@TempDir Path dir) throws Exception {
		Project source = laborProject();
		addMaterial(source, 12.34D);
		var material = assignment(task(source), MATERIAL);
		var row = (CostRate) material.getResource().getCostRateTable(CostRateIndex.Kind.B).getList().getFirst();
		Configuration.getFieldFromId("Field.standardRate").setText(row, "9.755", null);
		row.setCostPerUse(1.125D);
		material.setCostRateIndex(CostRateIndex.Kind.B);
		material.setRate(new Rate(2.123456789D, TimeUnit.NON_TEMPORAL));
		source.recalculate();
		State expected = state(source);
		assertEquals(2.123456789D, expected.material().units());
		assertEquals(744L, Math.floorMod(expected.material().end(), 1000L));
		assertEquals(21.839320976695003D, expected.material().cost(), 1e-12);
		Path first = dir.resolve("quantity-edit.mpo");
		save(source, first);
		Project reopened = open(first);
		assertEquals(expected.material().end(), state(reopened).material().end(), "fractional seconds from the ordinary edit");
		assertEquals(expected, state(reopened));
		Path second = dir.resolve("quantity-edit-copy.mpo");
		save(reopened, second);
		assertEquals(expected, state(open(second)));
		assertOpenInNewProcess(second, expected, dir);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void zeroMaterialRowInSelectedAlternateTableStaysUnitlessAndCanBeReentered(boolean withDatedRow,
			@TempDir Path dir) throws Exception {
		Project source = laborProject();
		addMaterial(source, 12.34D);
		var material = assignment(task(source), MATERIAL);
		var owner = material.getResource();
		var standardRate = Configuration.getFieldFromId("Field.standardRate");
		var b = owner.getCostRateTable(CostRateIndex.Kind.B);
		var first = (CostRate) b.getList().getFirst();
		standardRate.setText(first, "0", null);
		long change = START - 3_600_000L;
		CostRate freshDated = withDatedRow ? (CostRate) b.newValueObject(change) : null;
		if (freshDated != null) standardRate.setText(freshDated, "0", null);
		material.setCostRateIndex(CostRateIndex.Kind.B);
		source.recalculate();

		Path file = dir.resolve("zero-table-b.mpo");
		save(source, file);
		Project reopened = open(file);
		assertZeroMaterialRows(reopened, withDatedRow, change);
		Path second = dir.resolve("zero-table-b-copy.mpo");
		save(reopened, second);
		assertZeroMaterialRows(open(second), withDatedRow, change);
		// Newly created rows must also start with per-unit zeros before any text edit.
		CostRate fresh = (CostRate) b.newValueObject(START + 86_400_000L);
		assertRate(fresh, 0D);
		assertEquals(TimeUnit.NON_TEMPORAL, fresh.getOvertimeRate().getTimeUnit());
	}

	private static void assertZeroMaterialRows(Project project, boolean dated, long change) throws Exception {
		Assignment material = assignment(task(project), MATERIAL);
		assertEquals(CostRateIndex.Kind.B, material.getCostRateIndexKind());
		assertEquals(0D, material.getCost(null));
		var b = material.getResource().getCostRateTable(CostRateIndex.Kind.B);
		assertEquals(dated ? 2 : 1, b.getList().size());
		for (var value : b.getList()) {
			var row = (CostRate) value;
			assertRate(row, 0D);
			assertEquals(TimeUnit.NON_TEMPORAL, row.getOvertimeRate().getTimeUnit());
			var standardRate = Configuration.getFieldFromId("Field.standardRate");
			standardRate.setText(row, standardRate.getText(row, null), null);
			assertRate(row, 0D);
		}
		if (dated) assertRate(assertEffectiveRate(b, change), 0D);
		var labor = assignment(task(project), WORKER).getResource();
		var workB = (CostRate) labor.getCostRateTable(CostRateIndex.Kind.B).getList().getFirst();
		assertEquals(TimeUnit.HOURS, workB.getStandardRate().getTimeUnit());
	}

	private static void assertEnteredRates(Project project, long change, long later) {
		var resource = assignment(task(project), MATERIAL).getResource();
		var b = resource.getCostRateTable(CostRateIndex.Kind.B);
		var c = resource.getCostRateTable(CostRateIndex.Kind.C);
		assertEquals(3, b.getList().size());
		assertEquals(2, c.getList().size());
		assertRate((CostRate) b.getList().getFirst(), 9.755D);
		assertRate(assertEffectiveRate(b, change), 17.255D);
		assertEquals(1.125D, assertEffectiveRate(b, change).getCostPerUse());
		assertRate(assertEffectiveRate(b, later), 23.135D);
		assertRate((CostRate) c.getList().getFirst(), 3.145D);
		assertRate(assertEffectiveRate(c, change), 13.165D);
		var other = project.getResourcePool().getResourceList().stream()
			.filter(r -> "Other material".equals(r.getName())).findFirst().orElseThrow();
		assertRate(assertEffectiveRate(other.getCostRateTable(CostRateIndex.Kind.B), change), 101.075D);
	}

	@ParameterizedTest
	@ValueSource(doubles = {0D, 2.123456789D, 0.00012345678D, 0.000001D})
	void exactNativeQuantitySurvivesMpxjDisplayPrecision(double quantity, @TempDir Path dir) throws Exception {
		Project source = laborProject();
		addMaterial(source, 12.34D);
		var material = assignment(task(source), MATERIAL);
		material.forceUnits(quantity);
		source.recalculate();
		State expected = state(source);
		assertEquals(quantity, expected.material().units());
		Path first = dir.resolve("fractional.mpo");
		save(source, first);
		Project reopened = open(first);
		assertEquals(expected, state(reopened));
		Path second = dir.resolve("fractional-copy.mpo");
		save(reopened, second);
		assertEquals(expected, state(open(second)));
	}

	private static void assertRate(CostRate row, double amount) {
		assertEquals(TimeUnit.NON_TEMPORAL, row.getStandardRate().getTimeUnit());
		assertEquals(amount, row.getStandardRate().getValue());
	}

	private static CostRate assertEffectiveRate(com.microproject.model.costing.CostRateTable table, long start) {
		var value = (CostRate) table.findActive(start);
		assertEquals(start, value.getStart());
		return value;
	}

	@Test
	void unsupportedMaterialNeverReplacesAnExistingArchiveOrCreatesAnother(@TempDir Path dir) throws Exception {
		Project project = laborProject();
		addMaterial(project, 12.34D);
		Path original = dir.resolve("fixed.mpo");
		save(project, original);
		byte[] verified = Files.readAllBytes(original);

		Assignment assignment = assignment(task(project), MATERIAL);
		// A material resource has no overtime, so a rate for it has nowhere to go.
		assertThrows(IllegalArgumentException.class,
			() -> assignment.getResource().setOvertimeRate(new Rate(5.0D, TimeUnit.NON_TEMPORAL)));
		// Simulate corrupt internal/legacy state by bypassing the validated edit boundary;
		// the writer must still fail closed and keep the previous bytes.
		assignment.getResource().getOvertimeRate().setValue(5.0D);
		Path fresh = dir.resolve("unsupported.mpo");
		for (Path destination : List.of(original, fresh)) {
			IOException failure = assertThrows(IOException.class, () -> save(project, destination));
			Throwable cause = failure;
			while (cause.getCause() != null) cause = cause.getCause();
			assertEquals("MPO cannot preserve this material cost rate", cause.getMessage());
		}
		assertArrayEquals(verified, Files.readAllBytes(original));
		assertFalse(Files.exists(fresh));
		try (var files = Files.list(dir)) {
			assertEquals(List.of(original), files.toList(), "no stage or lock remains");
		}
		assertFalse(assignment(task(open(original)), MATERIAL).isTemporal());
	}

	@ParameterizedTest
	@ValueSource(strings = {"OvertimeRate", "StandardRateFormat"})
	void invalidNativeMaterialRatesFailBeforeModelExposure(String field, @TempDir Path dir) throws Exception {
		Project project = laborProject();
		addMaterial(project, 12.34D);
		Path original = dir.resolve("valid.mpo");
		save(project, original);
		byte[] verified = Files.readAllBytes(original);
		var entries = new java.util.LinkedHashMap<String, byte[]>();
		try (ZipFile zip = new ZipFile(original.toFile())) {
			var all = zip.entries();
			while (all.hasMoreElements()) {
				var entry = all.nextElement();
				try (var input = zip.getInputStream(entry)) { entries.put(entry.getName(), input.readAllBytes()); }
			}
		}
		byte[] xml = entries.get("content.xml");
		var document = MspdiProjectBoundary.parseSecureDocument(xml);
		String ns = document.getDocumentElement().getNamespaceURI();
		Element material = null;
		var resources = document.getElementsByTagNameNS(ns, "Resource");
		for (int index = 0; index < resources.getLength(); index++) {
			var resource = (Element) resources.item(index);
			if (MATERIAL.equals(xmlValue(resource, ns, "Name"))) material = resource;
		}
		assertNotNull(material);
		var node = material.getElementsByTagNameNS(ns, field).item(0);
		if (node == null && field.equals("OvertimeRate")) {
			// A valid material snapshot omits its zero, so insert the invalid legacy field.
			node = document.createElementNS(ns, field);
			material.appendChild(node);
		}
		assertNotNull(node, field);
		node.setTextContent(field.equals("OvertimeRate") ? "5" : "2");
		var output = new java.io.ByteArrayOutputStream();
		javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(
			new javax.xml.transform.dom.DOMSource(document), new javax.xml.transform.stream.StreamResult(output));
		byte[] altered = output.toByteArray();
		String oldHash = MpoFileImporter.sha256(xml), newHash = MpoFileImporter.sha256(altered);
		String manifest = new String(entries.get("META-INF/manifest.xml"), java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(manifest.contains(oldHash));
		entries.put("content.xml", altered);
		entries.put("META-INF/manifest.xml", manifest.replace(oldHash, newHash).getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Path invalid = dir.resolve("invalid.mpo");
		try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(invalid))) {
			for (var entry : entries.entrySet()) {
				zip.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));
				zip.write(entry.getValue()); zip.closeEntry();
			}
		}
		byte[] bad = Files.readAllBytes(invalid);
		Exception failure = assertThrows(Exception.class, () -> open(invalid));
		Throwable cause = failure;
		while (cause.getCause() != null) cause = cause.getCause();
		assertEquals(field.equals("OvertimeRate") ? "MPO material overtime rates are not supported" : "MPO material rate must be per unit", cause.getMessage());
		assertArrayEquals(bad, Files.readAllBytes(invalid));
		assertArrayEquals(verified, Files.readAllBytes(original));
		assertEquals(12.34D, assignment(task(open(original)), MATERIAL).getResource().getStandardRate().getValue());
	}

	private static void assertNativeXml(Path archive, double unitPrice) throws Exception {
		byte[] xml;
		try (ZipFile zip = new ZipFile(archive.toFile());
			var input = zip.getInputStream(zip.getEntry("content.xml"))) {
			xml = input.readAllBytes();
			try (var manifest = zip.getInputStream(zip.getEntry("META-INF/manifest.xml"))) {
				assertEquals(MpoFileImporter.FORMAT_VERSION,
					MspdiProjectBoundary.parseSecureDocument(manifest.readAllBytes()).getDocumentElement().getAttribute("formatVersion"));
			}
		}

		var document = MspdiProjectBoundary.parseSecureDocument(xml);
		String ns = document.getDocumentElement().getNamespaceURI();
		var resources = document.getElementsByTagNameNS(ns, "Resource");
		Element material = null;
		for (int index = 0; index < resources.getLength(); index++) {
			Element resource = (Element) resources.item(index);
			if (MATERIAL.equals(xmlValue(resource, ns, "Name"))) material = resource;
		}
		assertNotNull(material);
		assertEquals("0", xmlValue(material, ns, "Type"));
		assertEquals("kg", xmlValue(material, ns, "MaterialLabel"));
		if (unitPrice != 0D) {
			assertEquals("8", xmlValue(material, ns, "StandardRateFormat"));
			assertEquals(unitPrice, Double.parseDouble(xmlValue(material, ns, "StandardRate")));

		}
		var mpx = new org.mpxj.mspdi.MSPDIReader().read(new java.io.ByteArrayInputStream(xml));
		var materialAssignment = mpx.getResourceAssignments().stream()
			.filter(a -> MATERIAL.equals(a.getResource().getName())).findFirst().orElseThrow();
		assertEquals(250D, materialAssignment.getUnits().doubleValue());
		assertEquals(2.5D, materialAssignment.getMaterial().doubleValue());
		Number cost = materialAssignment.getCost();
		assertEquals(unitPrice * 2.5D, cost == null ? 0D : cost.doubleValue(), 1e-9);
	}

	private static void assertRawMaterialRateRow(Path archive, double amount) throws Exception {
		byte[] xml;
		try (ZipFile zip = new ZipFile(archive.toFile());
			var input = zip.getInputStream(zip.getEntry("content.xml"))) {
			xml = input.readAllBytes();
		}
		var document = MspdiProjectBoundary.parseSecureDocument(xml);
		String ns = document.getDocumentElement().getNamespaceURI();
		var rows = document.getElementsByTagNameNS(ns, "Rate");
		for (int index = 0; index < rows.getLength(); index++) {
			Element row = (Element) rows.item(index);
			String value = xmlValue(row, ns, "StandardRate");
			if (value != null && Double.parseDouble(value) == amount) {
				assertEquals("8", xmlValue(row, ns, "StandardRateFormat"));
				return;
			}
		}
		org.junit.jupiter.api.Assertions.fail("missing unitless material rate row");
	}

	private static String xmlValue(Element parent, String namespace, String field) {
		var node = parent.getElementsByTagNameNS(namespace, field).item(0);
		return node == null ? null : node.getTextContent();
	}

	private static void assertOpenInNewProcess(Path file, State expected, Path dir) throws Exception {
		Path log = dir.resolve("worker.log");
		Path output = dir.resolve("worker-values.txt");
		boolean windows = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
		String javaExecutable = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString();
		Process worker = new ProcessBuilder(javaExecutable, "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8",
			"-Duser.timezone=Asia/Tokyo", "-Djava.util.prefs.userRoot=" + dir.resolve("worker-prefs"),
			"-cp", System.getProperty("java.class.path"), MaterialMpoRoundTripTest.class.getName(),
			file.toString(), output.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(worker.waitFor(60, java.util.concurrent.TimeUnit.SECONDS), "fresh process timed out");
			assertEquals(0, worker.exitValue(), () -> readLog(log));
			assertEquals(expected.toString(), Files.readString(output), "a fresh JVM must read the same state");
		} finally {
			if (worker.isAlive()) worker.destroyForcibly();
		}
	}

	/** Real file-backed second process, without project or importer state from the writer. */
	public static void main(String[] args) {
		try {
			Project project = load(Path.of(args[0]));
			Project.activateCalendarOption(project);
			Files.writeString(Path.of(args[1]), state(project).toString());
		} catch (Exception failure) {
			failure.printStackTrace();
			System.exit(1);
		}
	}

	private static String readLog(Path log) {
		try { return Files.readString(log); }
		catch (IOException failure) { return failure.toString(); }
	}

	private Project laborProject() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Mixed resources", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(START);
		project.setStartConstraint(START);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(TASK);
		task.getCurrentSchedule().setStart(START);
		task.setDuration(TWO_HOURS);
		var worker = pool.newResourceInstance();
		worker.setName(WORKER);
		worker.setStandardRate(new Rate(56D / 3_600_000L, TimeUnit.HOURS));
		var assignment = AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
		assignment.adjustRemainingDuration(TWO_HOURS, false);
		project.recalculate();
		return project;
	}

	private void addMaterial(Project project, double unitPrice) throws Exception {
		var material = project.getResourcePool().newResourceInstance();
		material.setName(MATERIAL);
		Configuration.getFieldFromId("Field.resourceType").setValue(
			material, this, Integer.valueOf(ResourceType.Kind.MATERIAL.code()), null);
		Configuration.getFieldFromId("Field.materialLabel").setText(material, "kg", null);
		if (unitPrice != 0D) material.setStandardRate(new Rate(unitPrice, TimeUnit.NON_TEMPORAL));
		AssignmentService.getInstance().newAssignments(List.of(task(project)), List.of(material), 2.5D, 0L, this, false);
		project.recalculate();
	}

	private static void save(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		assertNotNull(writer.getCommittedNativeArchive());
	}

	private Project open(Path path) throws Exception {
		return opened.open(load(path));
	}

	private static Project load(Path path) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		return reader.getProject();
	}

	private static NormalTask task(Project project) {
		return project.getTasks().stream().filter(t -> TASK.equals(t.getName())).map(NormalTask.class::cast)
			.findFirst().orElseThrow();
	}

	private static State state(Project project) {
		NormalTask task = task(project);
		return new State(task.getStart(), task.getEnd(), task.getCost(null),
			assignmentState(task, WORKER), assignmentState(task, MATERIAL));
	}

	private static Assignment assignment(NormalTask task, String name) {
		return task.getRealAssignments().stream().map(Assignment.class::cast)
			.filter(candidate -> name.equals(candidate.getResource().getName())).findFirst().orElseThrow();
	}

	private static AssignmentState assignmentState(NormalTask task, String name) {
		Assignment a = assignment(task, name);
		var resource = a.getResource();
		return new AssignmentState(resource.getResourceTypeKind(), resource.getMaterialLabel(),
			resource.getStandardRate().getTimeUnit(), resource.getStandardRate().getValue(),
			a.getUnits(), a.isTemporal(), a.getStart(), a.getEnd(), Duration.millis(a.getWork(null)),
			a.getActualWork(null), a.getRemainingWork(), a.getCost(null),
			a.getActualStart(), a.getStop(), a.getActualFinish(), a.getActualCost(null));
	}

	private record State(long taskStart, long taskEnd, double taskCost, AssignmentState labor,
			AssignmentState material) {}
	private record AssignmentState(ResourceType.Kind type, String label, int rateUnit, double rateValue, double units,
			boolean temporal, long start, long end, long work, long actual, long remaining, double cost,
			long actualStart, long stop, long actualFinish, double actualCost) {}
}
