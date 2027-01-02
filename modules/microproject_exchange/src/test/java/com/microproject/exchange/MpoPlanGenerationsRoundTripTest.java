/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.datatype.Duration;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainBufferHistoryService;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.PlanGenerations;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** MPO round-trip coverage for frozen CCPM generations and their archived evidence. */
class MpoPlanGenerationsRoundTripTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path directory;

	@Test
	void generationsSurviveSaveReloadResaveAndArchivedOnlyState() throws Exception {
		Project source = generationProject();
		var ccpm = new CriticalChainService();
		var actualTask = named(source, "Stable task");
		var generatedTask = named(source, "Generated task");
		ccpm.settings(source).setEnabled(true);
		ccpm.apply(source, null);
		UUID firstGeneration = PlanGenerations.read(source).active().id();
		var firstObservation = observation(Instant.parse("2030-06-03T17:00:00Z"), 12, firstGeneration.toString());
		var history = new CriticalChainBufferHistoryService();
		assertTrue(history.record(source, firstObservation).changed());
		actualTask.setActualStart(MONDAY);
		actualTask.setActualFinish(Instant.parse("2030-06-04T17:00:00Z").toEpochMilli());
		generatedTask.setActualStart(Instant.parse("2030-06-04T08:00:00Z").toEpochMilli());
		generatedTask.setActualFinish(Instant.parse("2030-06-05T17:00:00Z").toEpochMilli());
		ccpm.apply(source, null);
		UUID secondGeneration = PlanGenerations.read(source).active().id();
		var retractedObservation = observation(Instant.parse("2030-06-05T17:00:00Z"), 24, secondGeneration.toString());
		assertTrue(history.record(source, retractedObservation).changed());
		assertTrue(history.retract(source, retractedObservation.observationId(), "duplicate entry", "planner-1", "Planner").changed());
		ccpm.apply(source, null);
		var expected = PlanGenerations.read(source);
		assertEquals(2, expected.archived().size());
		assertNotNull(expected.active());
		assertEquals(Map.of(actualTask.getUniqueId(), new PlanGenerations.Actual(actualTask.getActualStart(), actualTask.getActualFinish()),
			generatedTask.getUniqueId(), new PlanGenerations.Actual(generatedTask.getActualStart(), generatedTask.getActualFinish())),
			expected.archived().getFirst().actuals());
		assertEquals(List.of(firstObservation), expected.archived().getFirst().observations());
		assertTrue(expected.archived().get(1).observations().isEmpty(), "retracted observation is omitted from active points");
		assertEquals(retractedObservation.observationId(), expected.archived().get(1).retractions().getFirst().observationId());
		assertEquals("duplicate entry", expected.archived().get(1).retractions().getFirst().reason());

		Path firstFile = directory.resolve("generations.mpo");
		save(source, firstFile);
		byte[] original = Files.readAllBytes(firstFile);
		assertGenerationSidecar(firstFile);
		Project loaded = open(firstFile);
		assertGenerations(expected, loaded);
		assertActiveTaskIdentitiesFollowReloadedTasks(loaded);
		assertFalse(PlanGenerations.read(loaded).archived().getFirst().plan().activities()
			.containsKey(named(loaded, "Generated task").getUniqueId()),
			"archived generation keeps the old generated task identity");

		Path secondFile = directory.resolve("resaved.mpo");
		save(loaded, secondFile);
		Project reloaded = open(secondFile);
		assertGenerations(PlanGenerations.read(loaded), reloaded);
		assertArrayEquals(original, Files.readAllBytes(firstFile), "opening and re-saving leaves the source archive unchanged");

		new CriticalChainService().clear(reloaded);
		PlanGenerations archivedOnly = PlanGenerations.read(reloaded);
		assertNull(archivedOnly.active());
		Path clearedFile = directory.resolve("archived-only.mpo");
		save(reloaded, clearedFile);
		Project cleared = open(clearedFile);
		assertNull(PlanGenerations.read(cleared).active());
		assertEquals(archivedOnly.archived().size(), PlanGenerations.read(cleared).archived().size());
		assertEquals(archivedOnly.archived().stream().map(value -> value.plan().id()).toList(),
			PlanGenerations.read(cleared).archived().stream().map(value -> value.plan().id()).toList());
	}

	@Test
	void theAppliedChainAndItsResourceEdgeAreTheSameAfterSaveAndReload() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("applied-chain-round-trip", undo);
		Project source = Project.createProject(pool, undo);
		source.initialize(false, false);
		source.setLocal(true);
		source.setStart(MONDAY);
		source.setStartConstraint(MONDAY);
		var engineer = pool.newResourceInstance();
		engineer.setName("Engineer");
		NormalTask[] tasks = new NormalTask[3];
		for (int i = 0; i < tasks.length; i++) {
			tasks[i] = (NormalTask) source.createLocalTaskNode(null).getImpl();
			tasks[i].setName(List.of("First", "Second", "Third").get(i));
			tasks[i].setDuration(Duration.millis((i == 0 ? 32L : 8L) * HOUR));
		}
		tasks[0].setPriority(900);
		AssignmentService.getInstance().newAssignment(tasks[0], engineer, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(tasks[1], engineer, 1D, 0L, this);
		DependencyService.getInstance().newDependency(tasks[1], tasks[2], DependencyType.FS, 0L, this);
		source.recalculate();
		source = opened.open(source);
		var ccpm = new CriticalChainService();
		ccpm.settings(source).setEnabled(true);
		ccpm.apply(source, null);

		NormalTask done = named(source, "First");
		long actualStart = done.getStart();
		long actualFinish = done.getEnd();
		done.setActualStart(actualStart);
		done.setActualFinish(actualFinish);
		source.recalculate();
		assertEquals(actualStart, done.getActualStart());
		assertEquals(actualFinish, done.getActualFinish());
		var beforeSave = ccpm.analysis(source);
		assertEquals(List.of(done.getUniqueId(), named(source, "Second").getUniqueId(), named(source, "Third").getUniqueId()), beforeSave.criticalTaskIds());
		assertEquals(Map.of(named(source, "Second").getUniqueId(), List.of(done.getUniqueId())), beforeSave.resourcePredecessors());
		assertEquals(24L * HOUR, beforeSave.projectBuffer().plannedMillis());
		assertEquals(0L, beforeSave.projectBuffer().consumedMillis());
		Path file = directory.resolve("applied-chain.mpo");
		save(source, file);
		Project loaded = open(file);
		var analysis = new CriticalChainService().analysis(loaded);
		assertEquals(actualStart, named(loaded, "First").getActualStart(), "actual start after reopening");
		assertEquals(actualFinish, named(loaded, "First").getActualFinish(), "actual finish after reopening");
		long first = named(loaded, "First").getUniqueId();
		long second = named(loaded, "Second").getUniqueId();
		assertEquals(List.of(first, second, named(loaded, "Third").getUniqueId()), analysis.criticalTaskIds());
		assertEquals(Map.of(second, List.of(first)), analysis.resourcePredecessors());
		assertEquals(24L * HOUR, analysis.projectBuffer().plannedMillis());
		assertEquals(0L, analysis.projectBuffer().consumedMillis());
	}

	@ParameterizedTest(name = "legacy CCPM fixture opens without invented plan history: {0}")
	@MethodSource("legacyCcpmFixtures")
	void supportedPreGenerationFixturesRemainReadable(Path fixture) throws Exception {
		byte[] original = Files.readAllBytes(fixture);
		Project source = open(fixture);
		var baseline = new CriticalChainService().findBaseline(source);
		var settings = new CriticalChainService().findSettings(source);
		var history = source.findTransientDocumentState(CriticalChainBufferHistory.class);
		assertNull(PlanGenerations.read(source).active(), fixture.toString());
		assertTrue(PlanGenerations.read(source).archived().isEmpty(), fixture.toString());
		Path copy = directory.resolve(fixture.getFileName());
		save(source, copy);
		Project reopened = open(copy);
		assertEquals(baseline, new CriticalChainService().findBaseline(reopened), fixture.toString());
		assertEquals(settings == null ? null : settings.isEnabled(),
			new CriticalChainService().findSettings(reopened) == null ? null : new CriticalChainService().findSettings(reopened).isEnabled(),
			fixture.toString());
		assertNull(PlanGenerations.read(reopened).active(), fixture.toString());
		assertTrue(PlanGenerations.read(reopened).archived().isEmpty(), fixture.toString());
		var reopenedHistory = reopened.findTransientDocumentState(CriticalChainBufferHistory.class);
		assertEquals(history == null ? List.of() : history.points(), reopenedHistory == null ? List.of() : reopenedHistory.points(),
			fixture.toString());
		assertArrayEquals(original, Files.readAllBytes(fixture), fixture.toString());
	}

	@Test
	void unsupportedAndDanglingGenerationArchivesFailWithoutChangingTheFiles() throws Exception {
		Project source = generationProject();
		var service = new CriticalChainService();
		service.settings(source).setEnabled(true);
		service.apply(source, null);
		Path valid = directory.resolve("valid-v5.mpo");
		save(source, valid);
		byte[] sourceBytes = Files.readAllBytes(valid);
		assertGenerationSidecar(valid);

		String unsupported = fixtureText("ccpm-generations-unsupported-version.fixture");
		Path unsupportedArchive = directory.resolve("unsupported-generation-v5.mpo");
		writeArchiveWithGenerations(valid, unsupportedArchive, unsupported.getBytes(StandardCharsets.UTF_8));
		assertInvalidArchiveUnchanged(unsupportedArchive, sourceBytes);

		byte[] sidecar = archiveEntry(valid, MpoFileImporter.CCPM_GENERATIONS_ENTRY);
		ObjectNode root = (ObjectNode) new ObjectMapper().readTree(sidecar);
		ObjectNode active = (ObjectNode) root.get("active");
		ArrayNode activities = (ArrayNode) active.get("activities");
		boolean linked = false;
		for (JsonNode value : activities) {
			ArrayNode dependencies = (ArrayNode) value.get("dependencies");
			if (dependencies != null && !dependencies.isEmpty()) {
				((ObjectNode) dependencies.get(0)).put("predecessor", Long.MAX_VALUE);
				linked = true;
				break;
			}
		}
		assertTrue(linked, "fixture plan includes a dependency to corrupt");
		Path danglingArchive = directory.resolve("dangling-generation-v5.mpo");
		writeArchiveWithGenerations(valid, danglingArchive, new ObjectMapper().writeValueAsBytes(root));
		assertInvalidArchiveUnchanged(danglingArchive, sourceBytes);
		assertArrayEquals(sourceBytes, Files.readAllBytes(valid), "the source archive remains unchanged");
	}

	private static Stream<Path> legacyCcpmFixtures() throws IOException {
		try (var fixtures = Files.list(Path.of("src/test/resources/old-ccpm-samples"))) {
			return fixtures.filter(path -> path.toString().endsWith(".mpo")).sorted().toList().stream();
		}
	}

	private static String fixtureText(String name) throws IOException {
		try (var input = MpoPlanGenerationsRoundTripTest.class.getResourceAsStream(name)) {
			assertNotNull(input, name);
			return new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1)
				.collect(java.util.stream.Collectors.joining("\n"));
		}
	}

	private void assertInvalidArchiveUnchanged(Path archive, byte[] expected) throws Exception {
		byte[] before = Files.readAllBytes(archive);
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(archive.toString());
		assertThrows(IOException.class, reader::importFile);
		assertArrayEquals(before, Files.readAllBytes(archive), "failed archive validation must not rewrite its source");
		assertArrayEquals(expected, Files.readAllBytes(directory.resolve("valid-v5.mpo")));
	}

	private static byte[] archiveEntry(Path file, String name) throws IOException {
		try (ZipFile archive = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
			var entry = archive.getEntry(name);
			assertNotNull(entry, name);
			try (var input = archive.getInputStream(entry)) { return input.readAllBytes(); }
		}
	}

	private static void writeArchiveWithGenerations(Path source, Path target, byte[] generations) throws Exception {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (ZipFile archive = new ZipFile(source.toFile(), StandardCharsets.UTF_8)) {
			var names = archive.entries();
			while (names.hasMoreElements()) {
				var entry = names.nextElement();
				try (var input = archive.getInputStream(entry)) { entries.put(entry.getName(), input.readAllBytes()); }
			}
		}
		entries.put(MpoFileImporter.CCPM_GENERATIONS_ENTRY, generations);
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		java.util.regex.Pattern checksum = java.util.regex.Pattern.compile(
			"(<entry\\s+path=\\\"ccpm/generations\\.json\\\"\\s+sha256=\\\")[0-9a-f]+(\\\"\\s*/>)");
		java.util.regex.Matcher match = checksum.matcher(manifest);
		assertTrue(match.find(), "format 5 manifest contains the CCPM generation checksum");
		String updated = match.replaceFirst("$1" + MpoFileImporter.sha256(generations) + "$2");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, updated.getBytes(StandardCharsets.UTF_8));
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target), StandardCharsets.UTF_8)) {
			for (var entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
	}

	private Project generationProject() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("generation-round-trip", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		NormalTask stable = (NormalTask) project.createLocalTaskNode(null).getImpl();
		stable.setName("Stable task");
		stable.setUniqueId(731001L);
		stable.getCurrentSchedule().setStart(MONDAY);
		stable.setDuration(Duration.millis(8L * HOUR));
		NormalTask generated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		generated.setName("Generated task");
		generated.setUniqueId(-999958053L);
		generated.getCurrentSchedule().setStart(MONDAY + 8L * HOUR);
		generated.setDuration(Duration.millis(8L * HOUR));
		DependencyService.getInstance().newDependency(stable, generated, DependencyType.FS, 0L, this);
		project.recalculate();
		return opened.open(project);
	}

	private static CriticalChainBufferHistory.Point observation(Instant observedAt, double consumption, String baselineId) {
		return new CriticalChainBufferHistory.Point(UUID.randomUUID(), observedAt, "planner-1", "Planner",
			50, consumption, "AMBER", baselineId);
	}

	private static NormalTask named(Project project, String name) {
		return project.getTaskList().stream().map(NormalTask.class::cast).filter(task -> name.equals(task.getName()))
			.findFirst().orElseThrow();
	}

	private static void assertActiveTaskIdentitiesFollowReloadedTasks(Project project) {
		var active = PlanGenerations.read(project).active();
		assertNotNull(active);
		for (var task : project.getTaskList()) {
			var activity = active.activities().get(task.getUniqueId());
			assertNotNull(activity, "active generation must use the reloaded task identity for " + task.getName());
			assertEquals(task.getName(), activity.name());
		}
	}

	private static void assertGenerations(PlanGenerations expected, Project actualProject) {
		PlanGenerations actual = PlanGenerations.read(actualProject);
		assertEquals(expected.active().id(), actual.active().id());
		var saved = expected.active().baseline();
		var reopened = actual.active().baseline();
		assertEquals(saved.id(), reopened.id());
		assertEquals(saved.projectFinishMillis(), reopened.projectFinishMillis());
		assertEquals(saved.projectBufferMillis(), reopened.projectBufferMillis());
		assertEquals(saved.criticalTaskIds().stream()
			.map(id -> named(actualProject, expected.active().activities().get(id).name()).getUniqueId()).toList(),
			reopened.criticalTaskIds());
		assertEquals(expected.active().activities().size(), actual.active().activities().size());
		for (var entry : expected.active().activities().entrySet()) {
			var found = actual.active().activities().get(entry.getKey());
			if (found == null) found = actual.active().activities().values().stream()
				.filter(value -> value.name().equals(entry.getValue().name())).findFirst().orElse(null);
			assertNotNull(found, entry.getValue().name());
			assertEquals(entry.getValue().name(), found.name());
			assertEquals(entry.getValue().start(), found.start());
			assertEquals(entry.getValue().finish(), found.finish());
			assertEquals(entry.getValue().durationMillis(), found.durationMillis());
			assertEquals(entry.getValue().dependencies(), found.dependencies());
			assertEquals(entry.getValue().resourcePredecessors(), found.resourcePredecessors());
			long from = MONDAY;
			long to = MONDAY + 3L * 24L * HOUR;
			assertEquals(entry.getValue().calendar().workingMillis(from, to), found.calendar().workingMillis(from, to),
				entry.getValue().name() + " frozen calendar");
		}
		assertEquals(expected.archived().size(), actual.archived().size());
		for (int i = 0; i < expected.archived().size(); i++) {
			var before = expected.archived().get(i);
			var after = actual.archived().get(i);
			assertEquals(before.plan().id(), after.plan().id());
			assertEquals(before.plan().baseline(), after.plan().baseline());
			assertEquals(before.actuals(), after.actuals());
			assertEquals(before.observations(), after.observations());
			assertEquals(before.retractions(), after.retractions());
			assertEquals(before.plan().activities().values().stream().map(PlanGenerations.Activity::name).sorted().toList(),
				after.plan().activities().values().stream().map(PlanGenerations.Activity::name).sorted().toList());
			for (var activity : before.plan().activities().values()) {
				var found = after.plan().activities().get(activity.id());
				assertNotNull(found, "archived activity identity is frozen");
				assertEquals(activity.start(), found.start());
				assertEquals(activity.finish(), found.finish());
				assertEquals(activity.calendar().workingMillis(MONDAY, MONDAY + 3L * 24L * HOUR),
					found.calendar().workingMillis(MONDAY, MONDAY + 3L * 24L * HOUR));
			}
		}
	}

	private static void assertGenerationSidecar(Path file) throws Exception {
		try (ZipFile archive = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
			var sidecar = archive.getEntry(MpoFileImporter.CCPM_GENERATIONS_ENTRY);
			assertNotNull(sidecar);
			var manifest = archive.getEntry(MpoFileImporter.MANIFEST_ENTRY);
			assertNotNull(manifest);
			try (var input = archive.getInputStream(manifest)) {
				String xml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
				assertTrue(xml.contains("formatVersion=\"5.0\""), xml);
				assertTrue(xml.contains("path=\"ccpm/generations.json\""), xml);
			}
		}
	}

	private static void save(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		assertNotNull(writer.getCommittedNativeArchive());
		assertTrue(writer.markSavedAfterConfirmation(project));
	}

	private Project open(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}
}
