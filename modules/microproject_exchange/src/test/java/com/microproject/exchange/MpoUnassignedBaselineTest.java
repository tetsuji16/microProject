/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #3388: the baseline work of a task without an assignment must survive saving and opening. */
class MpoUnassignedBaselineTest {
	private static final long DAY = 8L * 3_600_000;

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;

	@Test void mpoKeepsTheBaselinesOfUnassignedTasksOverTwoRounds() throws Exception {
		Project project = build();
		List<String> expected = values(project);
		Project first = mpo(project, "first.mpo");
		assertEquals(expected, values(first));
		assertEquals(expected, values(mpo(first, "second.mpo")));
	}

	@Test void xmlKeepsTheBaselinesOfUnassignedTasksOverTwoRounds() throws Exception {
		Project project = build();
		List<String> expected = values(project);
		Project first = xml(project);
		assertEquals(expected, values(first));
		assertEquals(expected, values(xml(first)));
	}

	@Test void reopenedFilesStillStateTheBaselineWorkInTheirXml() throws Exception {
		Project first = mpo(build(), "first.mpo");
		mpo(first, "second.mpo");
		assertEquals(unassignedBaselineWork(content("first.mpo")), unassignedBaselineWork(content("second.mpo")));
		assertEquals(33, unassignedBaselineWork(content("second.mpo")));
		assertEquals(33, unassignedBaselineWork(saveXml(xml(build()))));
	}

	@Test void baselinesSetBeforeAssigningAResourceSurviveMpo() throws Exception {
		Project project = build();
		List<String> expected = assignAfterBaseline(project);
		Project first = mpo(project, "first.mpo");
		assertEquals(expected, baselines(first));
		assertEquals(expected, baselines(mpo(first, "second.mpo")));
	}

	@Test void baselinesSetBeforeAssigningAResourceSurviveXml() throws Exception {
		Project project = build();
		List<String> expected = assignAfterBaseline(project);
		Project first = xml(project);
		assertEquals(expected, baselines(first));
		assertEquals(expected, baselines(xml(first)));
	}

	@Test void subMinuteBaselineSharesSurviveStandaloneXmlAndMpo() throws Exception {
		Project project = build();
		NormalTask task = named(project, "Single");
		long[] work = {30_000L, 60_000L, 125L};
		for (int slot = 0; slot < work.length; slot++) {
			var baseline = task.getBaselineAssignment(
					com.microproject.model.resource.ResourceImpl.getUnassignedInstance(), Integer.valueOf(slot), false);
			assertNotNull(baseline);
			baseline.importBaselineValues(Long.valueOf(baseline.getStart()), Long.valueOf(baseline.getFinish()),
					Long.valueOf(work[slot]));
		}
		assign(project, "Child", "Single");
		// A mixed slot contains historical unassigned work AND a real baseline.
		for (Object value : task.getAssignments()) {
			var assignment = (com.microproject.model.assignment.Assignment) value;
			if (assignment.isDefault()) continue;
			var mixed = task.getBaselineAssignment(assignment.getResource(), Integer.valueOf(0), true);
			var historical = task.getBaselineAssignment(
					com.microproject.model.resource.ResourceImpl.getUnassignedInstance(), Integer.valueOf(0), false);
			mixed.importBaselineValues(Long.valueOf(historical.getStart()), Long.valueOf(historical.getFinish()),
					Long.valueOf(2L * 3_600_000));
		}
		// A separately assigned baseline is an ordinary control: it has no residual share.
		NormalTask child = named(project, "Child");
		for (int slot = 0; slot < work.length; slot++) child.saveCurrentToSnapshot(Integer.valueOf(slot));
		assertBaselineShares(project, work);
		Project xmlFirst = xml(project);
		assertBaselineShares(xmlFirst, work);
		assertBaselineShares(xml(xmlFirst), work);
		Project mpoFirst = mpo(project, "short-first.mpo");
		assertBaselineShares(mpoFirst, work);
		assertBaselineShares(mpo(mpoFirst, "short-second.mpo"), work);
	}

	private static void assertBaselineShares(Project project, long[] work) {
		NormalTask task = named(project, "Single");
		NormalTask child = named(project, "Child");
		assertTrue(task.hasRealAssignments());
		for (int slot = 0; slot < work.length; slot++) {
			long assigned = slot == 0 ? 2L * 3_600_000 : 0L;
			assertEquals((double) (work[slot] + assigned), task.getBaselineWork(slot, 0L, Long.MAX_VALUE), "slot " + slot);
			var share = task.getBaselineAssignment(
					com.microproject.model.resource.ResourceImpl.getUnassignedInstance(), Integer.valueOf(slot), false);
			assertNotNull(share);
			assertEquals(work[slot], share.work(0L, Long.MAX_VALUE), "unassigned share " + slot);
			assertEquals((double) (3 * DAY), child.getBaselineWork(slot, 0L, Long.MAX_VALUE), "assigned control " + slot);
			var unassigned = child.getBaselineAssignment(
					com.microproject.model.resource.ResourceImpl.getUnassignedInstance(), Integer.valueOf(slot), false);
			assertTrue(unassigned == null || unassigned.work(0L, Long.MAX_VALUE) == 0L, "no invented share");
		}
	}

	@Test void materialBaselineQuantityIsNotUnassignedLabor() throws Exception {
		Project project = build();
		NormalTask task = named(project, "Single");
		assign(project, "Single");
		var material = project.getResourcePool().newResourceInstance();
		material.setName("Material control");
		material.setResourceType(com.microproject.model.resource.ResourceType.Kind.MATERIAL.code());
		com.microproject.model.assignment.AssignmentService.getInstance()
				.newAssignment(task, material, 3.5D, 0L, null);
		project.recalculate();
		task.saveCurrentToSnapshot(Integer.valueOf(0));
		long labor = (long) task.getBaselineWork(0, 0L, Long.MAX_VALUE);
		assertTrue(labor > 0L);
		var materialBaseline = task.getBaselineAssignment(material, Integer.valueOf(0), false);
		assertNotNull(materialBaseline);
		long quantity = materialBaseline.work(0L, Long.MAX_VALUE);
		assertTrue(quantity > 0L);
		var share = task.getBaselineAssignment(com.microproject.model.resource.ResourceImpl.getUnassignedInstance(),
				Integer.valueOf(0), true);
		var schedule = ((com.microproject.model.task.TaskSnapshot) task.getSnapshot(Integer.valueOf(0))).getCurrentSchedule();
		share.importBaselineValues(Long.valueOf(schedule.getStart()), Long.valueOf(schedule.getFinish()), Long.valueOf(30_000L));
		assertMixedMaterialBaseline(project, labor, quantity);
		Project first = xml(project);
		assertMixedMaterialBaseline(first, labor, quantity);
		assertMixedMaterialBaseline(xml(first), labor, quantity);
		Project nativeFirst = mpo(project, "material-first.mpo");
		assertMixedMaterialBaseline(nativeFirst, labor, quantity);
		assertMixedMaterialBaseline(mpo(nativeFirst, "material-second.mpo"), labor, quantity);
	}

	private static void assertMixedMaterialBaseline(Project project, long labor, long quantity) {
		NormalTask task = named(project, "Single");
		assertEquals((double) (labor + 30_000L), task.getBaselineWork(0, 0L, Long.MAX_VALUE));
		var share = task.getBaselineAssignment(com.microproject.model.resource.ResourceImpl.getUnassignedInstance(),
				Integer.valueOf(0), false);
		assertNotNull(share);
		assertEquals(30_000L, share.work(0L, Long.MAX_VALUE), "material work is not labor");
		var materialRows = new ArrayList<com.microproject.model.assignment.Assignment>();
		for (Object value : task.getAssignments()) {
			var assignment = (com.microproject.model.assignment.Assignment) value;
			if (assignment.getResource().isMaterial()) materialRows.add(assignment);
		}
		assertEquals(1, materialRows.size());
		var material = task.getBaselineAssignment(materialRows.getFirst().getResource(), Integer.valueOf(0), false);
		assertNotNull(material);
		assertEquals(quantity, material.work(0L, Long.MAX_VALUE), "material baseline retains its own quantity");
	}

	@Test void taskBaselineWorkBlankAbsentZeroAndRoundedLaborDoNotInventShares() throws Exception {
		Project project = build();
		NormalTask task = named(project, "Single");
		assign(project, "Single");
		task.saveCurrentToSnapshot(Integer.valueOf(0));
		String original = saveXml(project);
		int taskName = original.indexOf("<Name>Single</Name>");
		int taskStart = original.lastIndexOf("<Task>", taskName);
		int taskEnd = original.indexOf("</Task>", taskName);
		assertTrue(taskStart >= 0 && taskEnd > taskName);
		String taskBlock = original.substring(taskStart, taskEnd);
		String uid = taskBlock.replaceFirst("(?s).*?<UID>([^<]+)</UID>.*", "$1");
		assertTrue(uid.matches("[0-9]+"));
		// No task work field, blank field, or explicit zero: never synthesize a share.
		for (String field : new String[] { "", "<Work/>", "<Work>  </Work>", "<Work>PT0H0M0S</Work>" }) {
			String edited = original.substring(0, taskStart) + replaceFirstBaselineWork(taskBlock, field)
					+ original.substring(taskEnd);
			assertNoUnassignedBaseline(named(load(edited), "Single"));
		}
		// A scalar below the exact effective rate/duration precision still belongs
		// entirely to the stated assignment; its rounding is not historical work.
		String stated = "<Work>PT0H0M0.001S</Work>";
		String edited = original.substring(0, taskStart) + replaceFirstBaselineWork(taskBlock, stated)
				+ original.substring(taskEnd);
		var assignments = java.util.regex.Pattern.compile("<Assignment>.*?</Assignment>",
				java.util.regex.Pattern.DOTALL).matcher(edited);
		String assignmentBlock = null;
		int start = -1, end = -1;
		while (assignments.find()) {
			if (assignments.group().contains("<TaskUID>" + uid + "</TaskUID>")) {
				assertNull(assignmentBlock, "fixture has exactly one assignment for Single");
				assignmentBlock = assignments.group();
				start = assignments.start();
				end = assignments.end();
			}
		}
		assertNotNull(assignmentBlock);
		edited = edited.substring(0, start) + replaceFirstBaselineWork(assignmentBlock, stated) + edited.substring(end);
		NormalTask reopened = named(load(edited), "Single");
		assertNoUnassignedBaseline(reopened);
		int count = 0;
		for (Object value : reopened.getAssignments()) {
			var assignment = (com.microproject.model.assignment.Assignment) value;
			if (assignment.isDefault()) continue;
			assertEquals(Long.valueOf(1L), assignment.getBaselineValues(0).work());
			count++;
		}
		assertEquals(1, count);
	}

	private static String replaceFirstBaselineWork(String block, String field) {
		int start = block.indexOf("<Baseline>");
		int end = block.indexOf("</Baseline>", start);
		assertTrue(start >= 0 && end > start);
		String baseline = block.substring(start, end).replaceAll("<Work(?:\\s*/>|>[^<]*</Work>)", "");
		assertTrue(baseline.contains("<Number>0</Number>"));
		baseline = baseline.replaceFirst("</Number>", "</Number>" + field);
		return block.substring(0, start) + baseline + block.substring(end);
	}

	private static void assertNoUnassignedBaseline(NormalTask task) {
		var share = task.getBaselineAssignment(com.microproject.model.resource.ResourceImpl.getUnassignedInstance(),
				Integer.valueOf(0), false);
		assertTrue(share == null || share.work(0L, Long.MAX_VALUE) == 0L, "no phantom unassigned work");
	}

	@Test void positiveOneMillisecondResidualSurvivesEightHourBaseline() throws Exception {
		Project project = build();
		NormalTask task = named(project, "Single");
		task.setDuration(DAY);
		assign(project, "Single");
		task.saveCurrentToSnapshot(Integer.valueOf(0));
		assertEquals((double) DAY, task.getBaselineWork(0, 0L, Long.MAX_VALUE));
		String original = saveXml(project);
		int name = original.indexOf("<Name>Single</Name>");
		int start = original.lastIndexOf("<Task>", name);
		int end = original.indexOf("</Task>", name);
		assertTrue(start >= 0 && end > name);
		String edited = original.substring(0, start) + replaceFirstBaselineWork(original.substring(start, end),
				"<Work>PT8H0M0.001S</Work>") + original.substring(end);
		Project imported = load(edited);
		assertOneMillisecondShare(imported);
		Project xmlFirst = xml(imported);
		assertOneMillisecondShare(xmlFirst);
		assertOneMillisecondShare(xml(xmlFirst));
		Project mpoFirst = mpo(imported, "millisecond-first.mpo");
		assertOneMillisecondShare(mpoFirst);
		assertOneMillisecondShare(mpo(mpoFirst, "millisecond-second.mpo"));
	}

	private static void assertOneMillisecondShare(Project project) {
		NormalTask task = named(project, "Single");
		assertEquals((double) (DAY + 1L), task.getBaselineWork(0, 0L, Long.MAX_VALUE));
		var share = task.getBaselineAssignment(com.microproject.model.resource.ResourceImpl.getUnassignedInstance(),
				Integer.valueOf(0), false);
		assertNotNull(share);
		assertEquals(1L, share.work(0L, Long.MAX_VALUE));
		int count = 0;
		for (Object value : task.getAssignments()) {
			var assignment = (com.microproject.model.assignment.Assignment) value;
			if (assignment.isDefault()) continue;
			var baseline = task.getBaselineAssignment(assignment.getResource(), Integer.valueOf(0), false);
			assertNotNull(baseline);
			assertEquals(DAY, baseline.work(0L, Long.MAX_VALUE));
			count++;
		}
		assertEquals(1, count);
	}

	@Test void anMpoWithoutTheUnassignedEntryOpensAsBefore() throws Exception {
		Project project = build();
		assignAfterBaseline(project);
		mpo(project, "new.mpo");
		Path old = dir.resolve("old.mpo");
		var root = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(
				MpoArchives.entries(dir.resolve("new.mpo")).get(MpoFileImporter.BASELINE_PROFILES_ENTRY));
		int removed = 0;
		for (var task : root.path("tasks"))
			if (((tools.jackson.databind.node.ObjectNode) task).remove("unassigned") != null) removed++;
		MpoArchives.rewrite(dir.resolve("new.mpo"), old, MpoFileImporter.BASELINE_PROFILES_ENTRY,
				MpoFileImporter.jsonBytes(root));
		assertEquals(22, removed, "only the two assigned leaf tasks need the entry, once per slot");
		Project reopened = read("old.mpo");
		NormalTask single = named(reopened, "Single");
		assertEquals(0d, single.getBaselineWork(0, 0L, Long.MAX_VALUE));
		assertEquals(2 * DAY, com.microproject.datatype.Duration.millis(single.getBaselineDuration(0)));
	}

	@Test void unassignedAndSummaryTasksNeedNoEntry() throws Exception {
		mpo(build(), "plain.mpo");
		try (var zip = new ZipFile(dir.resolve("plain.mpo").toFile())) {
			var root = MpoFileImporter.readTree(zip.getInputStream(
					zip.getEntry(MpoFileImporter.BASELINE_PROFILES_ENTRY)).readAllBytes());
			for (var task : root.path("tasks")) assertTrue(task.path("unassigned").isMissingNode());
		}
	}

	@Test void aSummaryBaselineWorkIsNeverReadAsAnUnassignedShare() throws Exception {
		Project project = build();
		assignAfterBaseline(project);
		String text = saveXml(project);
		// A file from Microsoft Project states the summary's roll-up, which no assignment of its own carries.
		int summary = text.indexOf("<Name>Summary</Name>");
		int work = text.indexOf("<Baseline>", summary);
		assertTrue(work > 0 && work < text.indexOf("</Task>", summary), "summary baseline");
		int end = text.indexOf("</Baseline>", work);
		String baseline = text.substring(work, end).replaceAll("\\s*<Work>[^<]*</Work>", "");
		String edited = text.substring(0, work) + baseline.replaceFirst("(</Number>)", "$1<Work>PT800H0M0S</Work>")
				+ text.substring(end);
		assertTrue(named(load(edited), "Summary").getBaselineWork(0, 0L, Long.MAX_VALUE) < 800d * 3_600_000);
	}

	/** Puts one resource on each leaf task; returns the baselines set before that. */
	private static List<String> assignAfterBaseline(Project project) {
		List<String> expected = baselines(project);
		assign(project, "Child", "Single");
		assertTrue(named(project, "Single").hasRealAssignments());
		assertEquals(expected, baselines(project));
		return expected;
	}

	private static void assign(Project project, String... names) {
		var resource = project.getResourcePool().newResourceInstance();
		resource.setName("Worker");
		for (String name : names)
			com.microproject.model.assignment.AssignmentService.getInstance()
					.newAssignment(named(project, name), resource, 1.0d, 0L, null);
		project.recalculate();
	}

	private static NormalTask named(Project project, String name) {
		for (Task task : project.getTaskList())
			if (name.equals(task.getName())) return (NormalTask) task;
		throw new AssertionError(name);
	}

	private static List<String> baselines(Project project) {
		var result = new ArrayList<String>();
		for (String line : values(project))
			if (!line.contains("fixed=")) result.add(line);
		return result;
	}

	private String content(String name) throws Exception {
		try (var zip = new ZipFile(dir.resolve(name).toFile())) {
			return new String(zip.getInputStream(zip.getEntry("content.xml")).readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/** Non-zero Baseline/Work values of the unassigned assignment rows. */
	private static int unassignedBaselineWork(String xml) {
		int count = 0;
		var rows = java.util.regex.Pattern.compile("<Assignment>.*?</Assignment>", java.util.regex.Pattern.DOTALL).matcher(xml);
		while (rows.find()) {
			if (!rows.group().contains("<ResourceUID>-65535</ResourceUID>")) continue;
			var work = java.util.regex.Pattern.compile("<Baseline>.*?</Baseline>", java.util.regex.Pattern.DOTALL)
					.matcher(rows.group());
			while (work.find())
				if (work.group().contains("<Work>") && !work.group().contains("<Work>PT0H0M0S</Work>")) count++;
		}
		return count;
	}

	private String saveXml(Project project) throws Exception {
		var output = new ByteArrayOutputStream();
		assertTrue(new MicrosoftImporter().saveProject(project, output));
		return output.toString(StandardCharsets.UTF_8);
	}

	private Project load(String xml) throws Exception {
		var importer = new MicrosoftImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName("unassigned.xml");
		return opened.open(importer.loadProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))));
	}

	/** A summary with one child and a task of its own, baselined in all slots, then changed. */
	private Project build() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("p", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setName("p");
		opened.open(project);
		project.setStart(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		NormalTask summary = task(project, "Summary", DAY);
		NormalTask child = task(project, "Child", 3 * DAY);
		var model = project.getTaskModel();
		var summaryNode = model.search(summary);
		assertTrue(model.relocate(List.of(model.search(child)), summaryNode, 0,
				com.microproject.node.model.NodeModel.SILENT));
		summary.setWbsChildrenNodes(model.getHierarchy().getChildren(summaryNode));
		child.setWbsParent(summary);
		NormalTask single = task(project, "Single", 2 * DAY);
		single.setFixedCost(100d);
		project.recalculate();
		for (Task task : project.getTaskList())
			for (int slot = 0; slot <= 10; slot++) ((NormalTask) task).saveCurrentToSnapshot(Integer.valueOf(slot));
		return project;
	}

	private static NormalTask task(Project project, String name, long duration) {
		NormalTask task = (NormalTask) project.createScriptedTask();
		task.setName(name);
		task.setDuration(duration);
		return task;
	}

	private static List<String> values(Project project) {
		var result = new ArrayList<String>();
		for (Task value : project.getTaskList()) {
			NormalTask task = (NormalTask) value;
			result.add(task.getName() + " work=" + task.getWork(null) + " fixed=" + task.getFixedCost());
			for (int slot = 0; slot <= 10; slot++)
				result.add(task.getName() + " " + slot + " work=" + task.getBaselineWork(slot, 0L, Long.MAX_VALUE)
						+ " cost=" + task.getBaselineCost(slot, 0L, Long.MAX_VALUE) + " duration="
						+ com.microproject.datatype.Duration.millis(task.getBaselineDuration(slot)));
		}
		java.util.Collections.sort(result);
		assertTrue(result.size() >= 36, result.toString());
		return result;
	}

	private Project mpo(Project project, String name) throws Exception {
		Path file = dir.resolve(name);
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		return read(name);
	}

	private Project read(String name) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(dir.resolve(name).toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}

	private Project xml(Project project) throws Exception {
		return load(saveXml(project));
	}
}
