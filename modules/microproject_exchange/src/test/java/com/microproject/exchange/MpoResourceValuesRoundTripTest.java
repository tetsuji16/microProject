/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.CustomFieldsImpl;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.availability.Availability;
import com.microproject.model.costing.CostRate;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Resource and assignment values a user can change read back unchanged from MPO (#3216, #3224).  An empty
 * custom text reads as unset.  Phonetics is read-only, and user account, inactive and a resource scheduling
 * type have no field, column or dialog, so nothing in the application sets them.
 */
class MpoResourceValuesRoundTripTest {
	private static final String RESOURCE = "Values resource";
	private static final long DATE = Instant.parse("2026-11-23T08:17:00Z").toEpochMilli();
	private static final long DAY = 86_400_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	private record Field<T>(String name, Consumer<T> set, Function<T, Object> get) {
		@Override
		public String toString() {
			return name;
		}
	}

	private static <T> Field<T> field(String name, Consumer<T> set, Function<T, Object> get) {
		return new Field<>(name, set, get);
	}

	private interface SlotSetter {
		void set(ResourceImpl resource, int index);
	}

	private static Field<ResourceImpl> custom(String name, int slots, SlotSetter set,
			java.util.function.BiFunction<ResourceImpl, Integer, Object> get) {
		return field(name, resource -> {
			for (int i = 0; i < slots; i++) set.set(resource, i);
		}, resource -> {
			List<Object> values = new ArrayList<>();
			for (int i = 0; i < slots; i++) values.add(get.apply(resource, i));
			return values;
		});
	}

	static List<Field<ResourceImpl>> resourceFields() {
		int[] units = { TimeUnit.MINUTES, TimeUnit.HOURS, TimeUnit.DAYS, TimeUnit.WEEKS, TimeUnit.MONTHS,
			TimeUnit.ELAPSED_DAYS };
		double[] costs = { 0.125D, 1.005D, -0.125D, 1234567.891D, 1.0D / 3.0D };
		double[] numbers = { 0.125D, 2.5D, -1.0D / 3.0D, 1.0E-7D, 123456789.123456D };
		String[] texts = { "plain", "  padded  ", "two\nlines", "日本語 & <tag>", "tab\there" };
		return List.of(
			custom("customCost", CustomFieldsImpl.NUM_COST, (r, i) -> r.setCustomCost(i, costs[i % costs.length] + i),
				ResourceImpl::getCustomCost),
			custom("customNumber", CustomFieldsImpl.NUM_NUMBER,
				(r, i) -> r.setCustomNumber(i, numbers[i % numbers.length]), ResourceImpl::getCustomNumber),
			custom("customDuration", CustomFieldsImpl.NUM_DURATION,
				(r, i) -> r.setCustomDuration(i, Duration.getInstance(1.0D / 7.0D + i, units[i % units.length])),
				ResourceImpl::getCustomDuration),
			custom("customDurationSubSecond", CustomFieldsImpl.NUM_DURATION,
				(r, i) -> r.setCustomDuration(i, 3_600_420L + i), ResourceImpl::getCustomDuration),
			custom("customDate", CustomFieldsImpl.NUM_DATE, (r, i) -> r.setCustomDate(i, DATE + i * DAY),
				ResourceImpl::getCustomDate),
			custom("customStart", CustomFieldsImpl.NUM_START, (r, i) -> r.setCustomStart(i, DATE + i * DAY),
				ResourceImpl::getCustomStart),
			custom("customFinish", CustomFieldsImpl.NUM_FINISH, (r, i) -> r.setCustomFinish(i, DATE + i * DAY),
				ResourceImpl::getCustomFinish),
			custom("customFlag", CustomFieldsImpl.NUM_FLAG, (r, i) -> r.setCustomFlag(i, i % 2 == 0),
				ResourceImpl::getCustomFlag),
			custom("customText", CustomFieldsImpl.NUM_TEXT, (r, i) -> r.setCustomText(i, texts[i % texts.length]),
				ResourceImpl::getCustomText),
			field("standardRate", r -> r.setStandardRate(new Rate(12.3456789D / 3_600_000D, TimeUnit.HOURS)),
				r -> rate(r.getStandardRate())),
			field("standardRatePerDay", r -> r.setStandardRate(new Rate(1000.0D / 3.0D / 28_800_000D, TimeUnit.DAYS)),
				r -> rate(r.getStandardRate())),
			field("overtimeRate", r -> r.setOvertimeRate(new Rate(98.7654321D / 3_600_000D, TimeUnit.HOURS)),
				r -> rate(r.getOvertimeRate())),
			field("costPerUse", r -> r.setCostPerUse(0.125D), ResourceImpl::getCostPerUse),
			field("maximumUnits", r -> r.setMaximumUnits(1.0D / 3.0D), ResourceImpl::getMaximumUnits),
			field("availabilityRows", r -> {
				r.setMaximumUnits(1.0D / 3.0D);
				try {
					((Availability) r.getAvailabilityTable().newValueObject(DATE + 30L * DAY)).setMaximumUnits(2.0D / 7.0D);
				} catch (com.microproject.interval.InvalidValueObjectForIntervalException e) {
					throw new AssertionError(e);
				}
			}, r -> r.getAvailabilityTable().getList().stream()
				.map(row -> ((Availability) row).getMaximumUnits()).toList()),
			field("accrueAt", r -> r.setAccrueAt(1), ResourceImpl::getAccrueAt),
			field("group", r -> r.setGroup("Group A"), ResourceImpl::getGroup),
			field("initials", r -> r.setInitials("VR"), ResourceImpl::getInitials),
			field("notes", r -> r.setNotes("first\nsecond"), ResourceImpl::getNotes),
			field("emailAddress", r -> r.setEmailAddress("resource@example.com"), ResourceImpl::getEmailAddress),
			field("rbsCode", r -> r.setRbsCode("R.1"), ResourceImpl::getRbsCode),
			field("externalId", r -> r.setExternalId(4321L), ResourceImpl::getExternalId),
			field("name", r -> r.setName(RESOURCE), ResourceImpl::getName),
			field("costRateTables", r -> {
				for (int table = 0; table < 5; table++) {
					CostRate row = (CostRate) r.getCostRateTable(table).getList().getFirst();
					row.setStandardRate(new Rate((table + 1) * 12.3456789D / 3_600_000D, TimeUnit.HOURS));
					row.setOvertimeRate(new Rate((table + 1) * 23.4567891D / 3_600_000D, TimeUnit.HOURS));
					row.setCostPerUse(table + 0.125D);
				}
			}, r -> java.util.stream.IntStream.range(0, 5).mapToObj(table -> {
				CostRate row = (CostRate) r.getCostRateTable(table).getList().getFirst();
				return List.of(rate(row.getStandardRate()), rate(row.getOvertimeRate()), row.getCostPerUse());
			}).toList()),
			field("generic", r -> r.setGeneric(true), ResourceImpl::isGeneric),
			field("bookingType", r -> r.setBookingType(1), ResourceImpl::getBookingType),
			field("effortDriven", r -> r.setEffortDriven(false), ResourceImpl::isEffortDriven),
			field("material", r -> {
				r.setResourceType(com.microproject.model.resource.ResourceType.MATERIAL);
				r.setMaterialLabel("box");
				r.setStandardRate(new Rate(12.3456789D, TimeUnit.NON_TEMPORAL));
			}, r -> List.of(r.getResourceType(), String.valueOf(r.getMaterialLabel()), rate(r.getStandardRate()))));
	}

	static List<Field<Assignment>> assignmentFields() {
		return List.of(
			field("units", a -> a.adjustRemainingUnits(1.0D / 3.0D, a.getUnits(), true, false), Assignment::getUnits),
			field("work", a -> a.setWork(36_123_456L, null), a -> a.getWork(null)),
			field("remainingWork", a -> a.setRemainingWork(36_123_456L, null), a -> a.getRemainingWork(null)),
			field("actualStart", a -> a.setActualStart(a.getStart()), Assignment::getActualStart),
			field("percentComplete", a -> a.setPercentComplete(1.0D / 3.0D), Assignment::getPercentComplete),
			field("levelingDelay", a -> a.setLevelingDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS)),
				a -> Duration.millis(a.getLevelingDelay())),
			field("costRateTable1", a -> a.setCostRateIndex(1), Assignment::getCostRateIndex),
			field("costRateTable4", a -> a.setCostRateIndex(4), Assignment::getCostRateIndex),
			field("requestDemandType1", a -> a.setRequestDemandType(1), Assignment::getRequestDemandType),
			field("requestDemandType2", a -> a.setRequestDemandType(2), Assignment::getRequestDemandType),
			field("rate", a -> a.setRate(new Rate(1.0D / 3.0D, TimeUnit.PERCENT)), a -> rate(a.getRate())),
			field("actualWork", a -> a.setActualWork(3_600_420L, null), a -> a.getActualWork(null)),
			field("delay", a -> a.setDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS)),
				a -> Duration.millis(a.getDelay())),
			field("workContour", a -> a.setWorkContourType(ContourTypes.BACK_LOADED), Assignment::getWorkContourType),
			field("notes", a -> a.setNotes("first\nsecond"), Assignment::getNotes));
	}

	private static List<Object> rate(Rate rate) {
		return List.of(rate.getValue(), rate.getTimeUnit());
	}

	@ParameterizedTest
	@MethodSource("resourceFields")
	void resourceValueSurvivesTwoSaves(Field<ResourceImpl> field, @TempDir Path directory) throws Exception {
		// A material assignment cannot take over an existing work assignment.
		Project project = newProject(!"material".equals(field.name()));
		field.set().accept(resource(project));
		Object expected = field.get().apply(resource(project));
		Project reopened = roundTrip(project, directory.resolve("first.mpo"));
		assertEquals(expected, field.get().apply(resource(reopened)));
		assertEquals(expected, field.get().apply(resource(roundTrip(reopened, directory.resolve("second.mpo")))));
	}

	@ParameterizedTest
	@MethodSource("assignmentFields")
	void assignmentValueSurvivesTwoSaves(Field<Assignment> field, @TempDir Path directory) throws Exception {
		Project project = newProject(true);
		field.set().accept(assignment(project));
		project.recalculate();
		Object expected = field.get().apply(assignment(project));
		Project reopened = roundTrip(project, directory.resolve("first.mpo"));
		assertEquals(expected, field.get().apply(assignment(reopened)));
		assertEquals(expected, field.get().apply(assignment(roundTrip(reopened, directory.resolve("second.mpo")))));
	}

	@Test
	void entryIsWrittenOnlyForRoundedValuesAndFilesWithoutItStillOpen(@TempDir Path directory) throws Exception {
		Project project = newProject(true);
		resource(project).setCustomNumber(0, 0.125D);
		Path file = directory.resolve("values.mpo");
		Project reopened = roundTrip(project, file);
		assertTrue(entries(file).containsKey(MpoFileImporter.RESOURCE_EXACT_VALUES_ENTRY));
		// An older file has no entry and opens with the value content.xml holds.
		Path older = directory.resolve("older.mpo");
		rewrite(file, older, MpoFileImporter.RESOURCE_EXACT_VALUES_ENTRY, null);
		assertEquals(0.12D, resource(open(older)).getCustomNumber(0), 0.0051D);
		resource(reopened).setCustomNumber(0, 0.0D);
		Path cleared = directory.resolve("cleared.mpo");
		assertEquals(0.0D, resource(roundTrip(reopened, cleared)).getCustomNumber(0));
		assertFalse(entries(cleared).containsKey(MpoFileImporter.RESOURCE_EXACT_VALUES_ENTRY));
	}

	@Test
	void editedSnapshotWinsAndRecordsOfMissingResourcesAreIgnored(@TempDir Path directory) throws Exception {
		Project project = newProject(true);
		resource(project).setCustomNumber(0, 0.125D);
		Path file = directory.resolve("values.mpo");
		roundTrip(project, file);
		String entry = new String(entries(file).get(MpoFileImporter.RESOURCE_EXACT_VALUES_ENTRY),
			StandardCharsets.UTF_8);
		Path stale = directory.resolve("stale.mpo");
		rewrite(file, stale, MpoFileImporter.RESOURCE_EXACT_VALUES_ENTRY,
			entry.replace("0.125", "7.125").getBytes(StandardCharsets.UTF_8));
		assertEquals(0.12D, resource(open(stale)).getCustomNumber(0), 0.0051D);
		Path unknown = directory.resolve("unknown.mpo");
		rewrite(file, unknown, MpoFileImporter.RESOURCE_EXACT_VALUES_ENTRY,
			"{\"version\":1,\"resources\":[{\"resourceUid\":999999,\"numbers\":{\"0\":1.5}}]}"
				.getBytes(StandardCharsets.UTF_8));
		assertEquals(0.12D, resource(open(unknown)).getCustomNumber(0), 0.0051D);
	}

	private static Map<String, byte[]> entries(Path file) throws Exception {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (var zip = new ZipInputStream(Files.newInputStream(file))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), zip.readAllBytes());
		}
		return entries;
	}

	/** Copies an archive with one extension entry replaced, or removed when {@code content} is null. */
	private static void rewrite(Path source, Path target, String name, byte[] content) throws Exception {
		Map<String, byte[]> entries = entries(source);
		if (content == null) entries.remove(name);
		else entries.put(name, content);
		// The manifest checksum has to follow, as it would in a file an application wrote.
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String listed = "<[^<>]*path=\"" + Pattern.quote(name) + "\" sha256=\"[^\"]*\"[^<>]*/>";
		String updated = content == null ? "" : "$0";
		manifest = manifest.replaceFirst(listed, updated);
		if (content != null) manifest = manifest.replaceFirst("(path=\"" + Pattern.quote(name) + "\" sha256=\")[^\"]*",
			"$1" + MpoFileImporter.sha256(content));
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
		try (var zip = new ZipOutputStream(Files.newOutputStream(target))) {
			for (var entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
	}

	private Project newProject(boolean assign) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("values", undo), undo);
		project.initialize(false, false);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Values task");
		task.setDuration(10L * 8 * 3_600_000L);
		task.setUniqueId(321601L);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName(RESOURCE);
		resource.setUniqueId(321602L);
		if (assign) AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		project.recalculate();
		return project;
	}

	private static ResourceImpl resource(Project project) {
		for (Object value : project.getResourcePool().getResourceList()) {
			ResourceImpl resource = (ResourceImpl) value;
			if (RESOURCE.equals(resource.getName())) return resource;
		}
		throw new AssertionError("resource not found");
	}

	private static Assignment assignment(Project project) {
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			if (!(tasks.next() instanceof NormalTask task)) continue;
			for (Object value : task.getAssignments()) {
				Assignment assignment = (Assignment) value;
				if (RESOURCE.equals(assignment.getResource().getName())) return assignment;
			}
		}
		throw new AssertionError("assignment not found");
	}

	private Project roundTrip(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		return open(path);
	}

	private Project open(Path path) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		Project reopened = reader.getProject();
		opened.open(reopened);
		return reopened;
	}
}
