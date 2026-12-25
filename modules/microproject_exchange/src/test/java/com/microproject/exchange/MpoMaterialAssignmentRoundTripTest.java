/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static com.microproject.exchange.MpoAssignmentValuesRoundTripTest.schedule;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Duration;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** A material assignment saves and reopens with its quantity, dates, cost and baselines, however it was edited (#3247). */
class MpoMaterialAssignmentRoundTripTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void keepsABaseline(@TempDir Path directory) throws Exception {
		Project project = project();
		for (int percent : new int[] { 0, 50, 100 }) {
			NormalTask task = task(project, "T" + percent);
			assign(project, task, material(project, "M" + percent), 3.5D);
			project.recalculate();
			if (percent > 0) task.setPercentComplete(percent / 100.0D);
			task.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		}
		NormalTask shaped = task(project, "Shaped");
		assign(project, shaped, material(project, "Shaped"), 3.5D).setWorkContourType(ContourTypes.BELL);
		NormalTask timed = task(project, "Timed");
		assign(project, timed, material(project, "Timed"), 1.0D)
			.setRate(new Rate(5.0D / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
		project.recalculate();
		shaped.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		timed.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		check(project, directory);
	}

	@Test
	void keepsAWorkResourceThatBecameMaterial(@TempDir Path directory) throws Exception {
		Project project = project();
		for (int percent : new int[] { 0, 50, 100 }) {
			NormalTask task = task(project, "T" + percent);
			ResourceImpl resource = resource(project, "M" + percent);
			assign(project, task, resource, 1.0D);
			project.recalculate();
			if (percent > 0) task.setPercentComplete(percent / 100.0D);
			resource.setResourceType(ResourceType.Kind.MATERIAL.code());
		}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsAConsumptionPerTime(@TempDir Path directory) throws Exception {
		Project project = project();
		int index = 0;
		for (int unit : new int[] { TimeUnit.MINUTES, TimeUnit.HOURS, TimeUnit.DAYS, TimeUnit.WEEKS, TimeUnit.MONTHS }) {
			NormalTask task = task(project, "T" + index);
			assign(project, task, material(project, "M" + index++), 1.0D)
				.setRate(new Rate(5.0D / 3.0D / Duration.timeUnitFactor(unit), unit));
		}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsTheContourThatEditingTheConsumptionAfterProgressLeaves(@TempDir Path directory) throws Exception {
		Project project = project();
		double day = Duration.timeUnitFactor(TimeUnit.DAYS);
		for (int percent : new int[] { 33, 50 }) {
			NormalTask task = task(project, "T" + percent);
			Assignment assignment = assign(project, task, material(project, "M" + percent), 1.0D);
			assignment.setRate(new Rate(5.0D / day, TimeUnit.DAYS));
			project.recalculate();
			task.setPercentComplete(percent / 100.0D);
			assignment.setRate(new Rate(7.0D / day, TimeUnit.DAYS));
			assertTrue(assignment.getWorkContour().isPersonal(), "the edit leaves a personal contour");
		}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsALevelingDelay(@TempDir Path directory) throws Exception {
		Project project = project();
		NormalTask task = task(project, "Leveled");
		assign(project, task, material(project, "M"), 2.0D)
			.setLevelingDelay(Duration.getInstance(1.0D, TimeUnit.DAYS));
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsAContour(@TempDir Path directory) throws Exception {
		Project project = project();
		for (int contour : new int[] { ContourTypes.BACK_LOADED, ContourTypes.BELL, ContourTypes.PLATEAU }) {
			NormalTask task = task(project, "T" + contour);
			assign(project, task, material(project, "M" + contour), 3.5D).setWorkContourType(contour);
		}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsEveryCombination(@TempDir Path directory) throws Exception {
		Project project = project();
		ResourceImpl material = material(project, "M");
		int index = 0;
		for (int contour : new int[] { ContourTypes.FLAT, ContourTypes.BACK_LOADED, ContourTypes.BELL })
			for (double quantity : new double[] { 1.0D, 1.0D / 3.0D })
				for (int percent : new int[] { 0, 33, 100 })
					for (int delay = 0; delay < 4; delay++)
						for (boolean perDay : new boolean[] { false, true }) {
							NormalTask task = task(project, "T" + index++);
							Assignment assignment = assign(project, task, material, quantity);
							if (perDay)
								assignment.setRate(new Rate(quantity / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
							if (contour != ContourTypes.FLAT) assignment.setWorkContourType(contour);
							if (delay == 1) assignment.setDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS));
							if (delay == 2) assignment.setLevelingDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS));
							project.recalculate();
							if (delay == 3) {
								project.recalculate();
								task.split(this, task.getStart() + 2 * HOUR, task.getStart() + 26 * HOUR);
								project.recalculate();
							}
							if (percent > 0) task.setPercentComplete(percent == 33 ? 1.0D / 3.0D : percent / 100.0D);
						}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void anAssignmentWithoutTheseEditsIsWrittenWithFixedUnitsAsBefore(@TempDir Path directory) throws Exception {
		Project project = project();
		assign(project, task(project, "Plain"), material(project, "M"), 3.5D);
		project.recalculate();
		Path file = directory.resolve("plain.mpo");
		List<String> expected = state(project);

		Project reopened = roundTrip(project, file);

		String xml = new String(MpoArchives.entries(file).get(MpoFileImporter.PROJECT_ENTRY),
			java.nio.charset.StandardCharsets.UTF_8);
		assertFalse(xml.contains("<RateScale>"), "no consumption per time");
		assertFalse(xml.contains("<Baseline>"), "no baseline");
		assertEquals(expected, state(reopened));
		// A file from before the assignment values carried material assignments.
		Path older = directory.resolve("older.mpo");
		MpoArchives.rewrite(file, older, MpoAssignmentExactValues.ENTRY, null);
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(older.toString());
		reader.importFile();
		opened.open(reader.getProject());
		assertEquals(expected, state(reader.getProject()));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void externalMaterialRateScaleWinsOverExactValues(boolean fixed, @TempDir Path directory) throws Exception {
		Project p = project();
		NormalTask t = task(p, "Rate edit");
		// Both totals round to zero in MSPDI: changing only rate metadata is a valid independent edit.
		double quantity = 0.0000001D;
		Assignment a = assign(p, t, material(p, "Material"), 1D);
		a.setRate(new Rate(quantity / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
		p.recalculate();
		Path original = directory.resolve("original-" + fixed + ".mpo");
		roundTrip(p, original);
		String xml = projectXml(original);
		assertTrue(MpoArchives.entries(original).containsKey(MpoAssignmentExactValues.ENTRY));
		String modified;
		int expectedUnit = fixed ? TimeUnit.NON_TEMPORAL : TimeUnit.HOURS;
		if (fixed) {
			modified = xml.replaceFirst("<HasFixedRateUnits>0</HasFixedRateUnits>", "<HasFixedRateUnits>1</HasFixedRateUnits>");
		} else {
			// Obtain the hour-scale value from the real writer, not a guessed schema number.
			a.setRate(new Rate(quantity / Duration.timeUnitFactor(TimeUnit.HOURS), TimeUnit.HOURS));
			Path hour = directory.resolve("hour.mpo");
			roundTrip(p, hour);
			String hourXml = projectXml(hour);
			var pattern = java.util.regex.Pattern.compile("<RateScale>[^<]+</RateScale>");
			var matcher = pattern.matcher(hourXml);
			assertTrue(matcher.find());
			modified = pattern.matcher(xml).replaceFirst(matcher.group());
		}
		assertFalse(xml.equals(modified), "fixture must change native rate metadata");
		Path edited = directory.resolve("edited-" + fixed + ".mpo");
		MpoArchives.rewrite(original, edited, MpoFileImporter.PROJECT_ENTRY, modified.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Path control = directory.resolve("without-sidecar-" + fixed + ".mpo");
		MpoArchives.rewrite(edited, control, MpoAssignmentExactValues.ENTRY, null);
		Assignment nativeOnly = firstAssignment(openFile(control));
		assertEquals(expectedUnit, nativeOnly.getRate().getTimeUnit());
		assertEquals(fixed ? quantity : quantity / Duration.timeUnitFactor(expectedUnit), nativeOnly.getUnits());
		Assignment reopened = firstAssignment(openFile(edited));
		assertEquals(expectedUnit, reopened.getRate().getTimeUnit());
		assertEquals(nativeOnly.getUnits(), reopened.getUnits(), "externally edited rate must not mix with old exact units");
		assertEquals(nativeOnly.getCost(null), reopened.getCost(null), "external rate edit must keep the XML cost");
		assertEquals(nativeOnly.getActualCost(null), reopened.getActualCost(null));
		assertEquals(nativeOnly.getRemainingCost(null), reopened.getRemainingCost(null));
		assertEquals(nativeOnly.getWork(null), reopened.getWork(null));
		assertEquals(nativeOnly.getActualWork(null), reopened.getActualWork(null));
		assertEquals(nativeOnly.getRemainingWork(null), reopened.getRemainingWork(null));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void rejectsInconsistentMaterialTotals(boolean both, @TempDir Path directory) throws Exception {
		Project p = project();
		NormalTask t = task(p, "Rate edit");
		Assignment a = assign(p, t, material(p, "Material"), 1D);
		a.setRate(new Rate(5D / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
		p.recalculate();
		Path original = directory.resolve("original.mpo");
		roundTrip(p, original);
		String xml = projectXml(original);
		int start = xml.indexOf("<Assignments>");
		assertTrue(start >= 0);
		String assignmentXml = xml.substring(start);
		String modified = assignmentXml.replaceFirst("<Work>[^<]+</Work>", "<Work>PT999H0M0S</Work>");
		if (both) modified = modified.replaceFirst("<RemainingWork>[^<]+</RemainingWork>", "<RemainingWork>PT999H0M0S</RemainingWork>");
		assertFalse(assignmentXml.equals(modified));
		Path edited = directory.resolve("edited.mpo");
		MpoArchives.rewrite(original, edited, MpoFileImporter.PROJECT_ENTRY, (xml.substring(0, start) + modified).getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Exception failure = org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> openFile(edited));
		while (failure.getCause() instanceof Exception cause) failure = cause;
		assertTrue(failure.getMessage().contains("material") && failure.getMessage().contains("quantit"), failure.toString());
	}

	@Test
	void personalContourCannotFollowAnEditedRateBasis(@TempDir Path directory) throws Exception {
		Project p = project();
		NormalTask t = task(p, "Contour edit");
		Assignment a = assign(p, t, material(p, "Material"), 1D);
		double day = Duration.timeUnitFactor(TimeUnit.DAYS);
		a.setRate(new Rate(0.0000001D / day, TimeUnit.DAYS));
		p.recalculate();
		t.setPercentComplete(0.5D);
		a.setRate(new Rate(0.0000002D / day, TimeUnit.DAYS));
		assertTrue(a.getWorkContour().isPersonal());
		p.recalculate();
		Path original = directory.resolve("original.mpo");
		Assignment unchanged = firstAssignment(roundTrip(p, original));
		assertEquals(a.storedWorkContour(), unchanged.storedWorkContour());
		String xml = projectXml(original);
		// Change only the RateScale. Obtain the hour scale from a regular independently saved project.
		Project hourProject = project();
		Assignment hourAssignment = assign(hourProject, task(hourProject, "Control"), material(hourProject, "Material"), 1D);
		hourAssignment.setRate(new Rate(0.0000002D / Duration.timeUnitFactor(TimeUnit.HOURS), TimeUnit.HOURS));
		hourProject.recalculate();
		Path hour = directory.resolve("hour.mpo");
		roundTrip(hourProject, hour);
		var pattern = java.util.regex.Pattern.compile("<RateScale>[^<]+</RateScale>");
		var matcher = pattern.matcher(projectXml(hour));
		assertTrue(matcher.find());
		String modified = pattern.matcher(xml).replaceFirst(matcher.group());
		assertFalse(xml.equals(modified));
		Path edited = directory.resolve("edited.mpo");
		MpoArchives.rewrite(original, edited, MpoFileImporter.PROJECT_ENTRY, modified.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Path control = directory.resolve("control.mpo");
		MpoArchives.rewrite(edited, control, MpoAssignmentExactValues.ENTRY, null);
		Assignment nativeOnly = firstAssignment(openFile(control));
		Assignment reopened = firstAssignment(openFile(edited));
		assertEquals(TimeUnit.HOURS, reopened.getRate().getTimeUnit());
		assertFalse(reopened.getWorkContour().isPersonal(), "a personal contour saved for another rate basis must not override the XML");
		assertEquals(nativeOnly.storedWorkContour(), reopened.storedWorkContour());
		assertEquals(nativeOnly.getUnits(), reopened.getUnits());
		assertEquals(nativeOnly.getCost(null), reopened.getCost(null));
		assertEquals(nativeOnly.getActualCost(null), reopened.getActualCost(null));
		assertEquals(nativeOnly.getRemainingCost(null), reopened.getRemainingCost(null));
	}

	@Test
	void oldDemandOnlyMaterialRecordStillLoads(@TempDir Path directory) throws Exception {
		Project p = project();
		Assignment a = assign(p, task(p, "Old quantity"), material(p, "Material"), 3.5D);
		a.setRequestDemandType(2);
		p.recalculate();
		Path original = directory.resolve("original.mpo");
		roundTrip(p, original);
		byte[] exact = MpoArchives.entries(original).get(MpoAssignmentExactValues.ENTRY);
		var record = MpoFileImporter.readTree(exact).path("assignments").get(0);
		var legacy = MpoFileImporter.JSON.createObjectNode();
		legacy.put("version", 1);
		var oldRecord = legacy.putArray("assignments").addObject();
		oldRecord.put("assignmentUid", record.path("assignmentUid").longValue());
		oldRecord.put("requestDemandType", 2);
		Path older = directory.resolve("older.mpo");
		MpoArchives.rewrite(original, older, MpoAssignmentExactValues.ENTRY, MpoFileImporter.jsonBytes(legacy));
		Assignment reopened = firstAssignment(openFile(older));
		assertEquals(2, reopened.getRequestDemandType());
		assertEquals(3.5D, reopened.getUnits());
		assertEquals(350D, reopened.getCost(null), 1E-8D);
	}

	@Test
	void externalPracticalRateAndTotalsRemainAuthoritative(@TempDir Path directory) throws Exception {
		Project p = project();
		Assignment a = assign(p, task(p, "Rate edit"), material(p, "Material"), 1D);
		a.setRate(new Rate(5D / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
		p.recalculate();
		Path original = directory.resolve("original.mpo");
		roundTrip(p, original);
		String xml = projectXml(original);
		int start = xml.indexOf("<Assignments>");
		assertTrue(start >= 0);
		String changed = xml.substring(start).replaceFirst("<HasFixedRateUnits>0</HasFixedRateUnits>", "<HasFixedRateUnits>1</HasFixedRateUnits>")
			.replaceFirst("<Work>[^<]+</Work>", "<Work>PT5H0M0S</Work>")
			.replaceFirst("<RemainingWork>[^<]+</RemainingWork>", "<RemainingWork>PT5H0M0S</RemainingWork>");
		assertFalse(xml.substring(start).equals(changed));
		Path edited = directory.resolve("fixed.mpo");
		MpoArchives.rewrite(original, edited, MpoFileImporter.PROJECT_ENTRY, (xml.substring(0, start) + changed).getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Project reopenedProject = openFile(edited);
		Assignment reopened = firstAssignment(reopenedProject);
		assertEquals(TimeUnit.NON_TEMPORAL, reopened.getRate().getTimeUnit());
		assertEquals(5D, reopened.getUnits());
		assertEquals(500D, reopened.getCost(null), 1E-8D);
		reopenedProject.recalculate();
		Assignment second = firstAssignment(roundTrip(reopenedProject, directory.resolve("resaved.mpo")));
		assertEquals(5D, second.getUnits());
		assertEquals(500D, second.getCost(null), 1E-8D);
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {TimeUnit.DAYS, TimeUnit.WEEKS, TimeUnit.MONTHS})
	void materialRateUsesFileDefaultsAcrossDesktopOptions(int unit, @TempDir Path directory) throws Exception {
		var options = com.microproject.options.CalendarOption.getInstance();
		double oldDay = options.getHoursPerDay(), oldWeek = options.getHoursPerWeek(), oldMonth = options.getDaysPerMonth();
		long oldDefault = options.getDefaultDuration();
		try {
			options.setHoursPerDay(8D);
			options.setHoursPerWeek(40D);
			options.setDaysPerMonth(20D);
			Project p = project();
			var defaults = new com.microproject.datatype.DurationDefaults(480D, 2400D, 20D);
			p.restoreImportedDurationDefaults(defaults);
			Assignment a = assign(p, task(p, "Portable rate"), material(p, "Material"), 1D);
			double expected = 5D / Duration.timeUnitFactor(unit, defaults);
			a.setRate(new Rate(expected, unit));
			p.recalculate();
			double cost = a.getCost(null);
			Path original = directory.resolve("portable.mpo");
			var writer = new MpoFileImporter();
			writer.setProject(p);
			writer.setFileName(original.toString());
			writer.exportFile();
			options.setHoursPerDay(10D);
			options.setHoursPerWeek(50D);
			options.setDaysPerMonth(25D);
			Assignment reopened = firstAssignment(openFile(original));
			assertEquals(defaults, reopened.getProject().getDurationDefaults());
			assertEquals(unit, reopened.getRate().getTimeUnit());
			assertEquals(expected, reopened.getUnits());
			assertEquals(cost, reopened.getCost(null), 1E-8D);
		} finally {
			options.setHoursPerDay(oldDay);
			options.setHoursPerWeek(oldWeek);
			options.setDaysPerMonth(oldMonth);
			options.setDefaultDuration(oldDefault);
		}
	}

	@Test
	void materialExportUsesProjectNotDesktopDayLength(@TempDir Path directory) throws Exception {
		var options = com.microproject.options.CalendarOption.getInstance();
		double oldDay = options.getHoursPerDay(), oldWeek = options.getHoursPerWeek(), oldMonth = options.getDaysPerMonth();
		long oldDefault = options.getDefaultDuration();
		try {
			options.setHoursPerDay(8D);
			options.setHoursPerWeek(40D);
			options.setDaysPerMonth(20D);
			Project p = project();
			var defaults = new com.microproject.datatype.DurationDefaults(360D, 1800D, 18D);
			p.restoreImportedDurationDefaults(defaults);
			Assignment a = assign(p, task(p, "Project rate"), material(p, "Material"), 1D);
			a.setRate(new Rate(5D / Duration.timeUnitFactor(TimeUnit.DAYS, defaults), TimeUnit.DAYS));
			p.recalculate();
			Path original = directory.resolve("project.mpo");
			var writer = new MpoFileImporter();
			writer.setProject(p);
			writer.setFileName(original.toString());
			writer.exportFile();
			String xml = projectXml(original);
			int start = xml.indexOf("<Assignments>");
			assertTrue(start >= 0);
			var matcher = java.util.regex.Pattern.compile("<Units>([^<]+)</Units>").matcher(xml.substring(start));
			assertTrue(matcher.find());
			assertEquals(5D, Double.parseDouble(matcher.group(1)), 1E-12D, "MSPDI rate is expressed in the document's own day");
			Assignment reopened = firstAssignment(openFile(original));
			assertEquals(defaults, reopened.getProject().getDurationDefaults());
			assertEquals(a.getUnits(), reopened.getUnits());
			assertEquals(a.getCost(null), reopened.getCost(null), 1E-8D);
		} finally {
			options.setHoursPerDay(oldDay);
			options.setHoursPerWeek(oldWeek);
			options.setDaysPerMonth(oldMonth);
			options.setDefaultDuration(oldDefault);
		}
	}

	@Test
	void externallyEditedHeaderLengthOwnsMaterialRate(@TempDir Path directory) throws Exception {
		Project p = project();
		var originalDefaults = new com.microproject.datatype.DurationDefaults(480D, 2400D, 20D);
		p.restoreImportedDurationDefaults(originalDefaults);
		double quantity = 0.0000001D;
		Assignment a = assign(p, task(p, "Header edit"), material(p, "Material"), 1D);
		a.setRate(new Rate(quantity / Duration.timeUnitFactor(TimeUnit.DAYS, originalDefaults), TimeUnit.DAYS));
		p.recalculate();
		Path original = directory.resolve("original.mpo");
		roundTrip(p, original);
		String xml = projectXml(original);
		String modified = xml.replaceFirst("<MinutesPerDay>480</MinutesPerDay>", "<MinutesPerDay>600</MinutesPerDay>");
		assertFalse(xml.equals(modified));
		Path edited = directory.resolve("edited.mpo");
		MpoArchives.rewrite(original, edited, MpoFileImporter.PROJECT_ENTRY, modified.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Assignment reopened = firstAssignment(openFile(edited));
		assertEquals(600D, reopened.getProject().getDurationDefaults().minutesPerDay());
		assertEquals(quantity / (600D * 60_000D), reopened.getUnits());
	}

	@Test
	void legacyDurationDefaultsWithoutOwnershipMarkerAreStillRespected(@TempDir Path directory) throws Exception {
		Project p = project();
		var defaults = new com.microproject.datatype.DurationDefaults(480D, 2400D, 20D);
		p.restoreImportedDurationDefaults(defaults);
		assign(p, task(p, "Old defaults"), material(p, "Material"), 3.5D);
		p.recalculate();
		Path original = directory.resolve("original.mpo");
		roundTrip(p, original);
		var sidecar = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(
			MpoArchives.entries(original).get(MpoFileImporter.DURATION_DEFAULTS_ENTRY));
		assertTrue(sidecar.path("headerOwnsLengths").booleanValue());
		sidecar.remove("headerOwnsLengths");
		Path older = directory.resolve("older.mpo");
		MpoArchives.rewrite(original, older, MpoFileImporter.DURATION_DEFAULTS_ENTRY, MpoFileImporter.jsonBytes(sidecar));
		String xml = projectXml(older);
		String modified = xml.replaceFirst("<MinutesPerDay>480</MinutesPerDay>", "<MinutesPerDay>600</MinutesPerDay>");
		assertFalse(xml.equals(modified));
		Path edited = directory.resolve("old-header-conflict.mpo");
		MpoArchives.rewrite(older, edited, MpoFileImporter.PROJECT_ENTRY, modified.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		assertEquals(defaults, openFile(edited).getDurationDefaults());
		// A malformed new marker must not opt the document into a new precedence rule.
		sidecar.put("headerOwnsLengths", "true");
		Path malformed = directory.resolve("bad-ownership.mpo");
		MpoArchives.rewrite(original, malformed, MpoFileImporter.DURATION_DEFAULTS_ENTRY, MpoFileImporter.jsonBytes(sidecar));
		Exception failure = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> openFile(malformed));
		assertTrue(failure.getMessage().contains("duration defaults header ownership"));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {TimeUnit.HOURS, TimeUnit.DAYS})
	void unrelatedCalendarLengthEditKeepsPersonalContour(int unit, @TempDir Path directory) throws Exception {
		Project p = project();
		var defaults = new com.microproject.datatype.DurationDefaults(480D, 2400D, 20D);
		p.restoreImportedDurationDefaults(defaults);
		NormalTask t = task(p, "Unrelated header edit");
		Assignment a = assign(p, t, material(p, "Material"), 1D);
		double factor = Duration.timeUnitFactor(unit, defaults);
		a.setRate(new Rate(5D / factor, unit));
		p.recalculate();
		t.setPercentComplete(0.5D);
		a.setRate(new Rate(7D / factor, unit));
		assertTrue(a.getWorkContour().isPersonal());
		p.recalculate();
		Path original = directory.resolve("original.mpo");
		Assignment unchanged = firstAssignment(roundTrip(p, original));
		assertEquals(a.storedWorkContour(), unchanged.storedWorkContour());
		String xml = projectXml(original);
		String modified = xml.replaceFirst("<DaysPerMonth>20</DaysPerMonth>", "<DaysPerMonth>25</DaysPerMonth>");
		assertFalse(xml.equals(modified));
		Path edited = directory.resolve("edited.mpo");
		MpoArchives.rewrite(original, edited, MpoFileImporter.PROJECT_ENTRY, modified.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Assignment reopened = firstAssignment(openFile(edited));
		assertEquals(25D, reopened.getProject().getDurationDefaults().daysPerMonth());
		assertEquals(unit, reopened.getRate().getTimeUnit());
		assertEquals(a.getUnits(), reopened.getUnits());
		assertEquals(a.storedWorkContour(), reopened.storedWorkContour(), "an unrelated month length must not erase a personal contour");
		assertEquals(a.getCost(null), reopened.getCost(null), 1E-8D);
		assertEquals(a.getActualCost(null), reopened.getActualCost(null), 1E-8D);
		assertEquals(a.getRemainingCost(null), reopened.getRemainingCost(null), 1E-8D);
	}

	private static String projectXml(Path f) throws Exception {
		return new String(MpoArchives.entries(f).get(MpoFileImporter.PROJECT_ENTRY), java.nio.charset.StandardCharsets.UTF_8);
	}

	private Project openFile(Path f) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(f.toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}

	private static Assignment firstAssignment(Project p) {
		return (Assignment) ((NormalTask) p.getTaskList().getFirst()).getAssignments().getFirst();
	}

	private void check(Project project, Path directory) throws Exception {
		// The hours a former work resource leaves behind are not a quantity; a reopened assignment holds its units.
		List<String> expected = state(project);
		Project reopened = roundTrip(project, directory.resolve("first.mpo"));
		assertEquals(String.join("\n", expected), String.join("\n", state(reopened)));
		reopened.recalculate();
		assertEquals(String.join("\n", expected), String.join("\n", state(reopened)), "after recalculation");
		assertEquals(String.join("\n", expected),
			String.join("\n", state(roundTrip(reopened, directory.resolve("second.mpo")))));
	}

	private static List<String> state(Project project) {
		List<String> lines = new ArrayList<>(schedule(project).stream()
			.map(line -> line.replaceFirst(" work=\\d+", "")).toList());
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			NormalTask task = (NormalTask) tasks.next();
			for (Object value : task.getAssignments()) {
				Assignment assignment = (Assignment) value;
				if (assignment.isDefault()) continue;
				StringBuilder line = new StringBuilder(assignment.getResource().getName() + " per="
					// The percentage a former work resource leaves behind says nothing about a quantity.
					+ (assignment.getRate().getTimeUnit() == TimeUnit.PERCENT ? TimeUnit.NON_TEMPORAL
						: assignment.getRate().getTimeUnit()) + " quantity=" + assignment.getUnits());
				line.append(" contour=" + assignment.storedWorkContour());
				Assignment baseline = assignment.getBaselineAssignment(Integer.valueOf(0), false);
				if (baseline != null)
					line.append(" baseline=" + baseline.getStart() + ".." + baseline.getEnd() + " units=" + baseline.getUnits()
						+ " work=" + baseline.getWork(null) + " cost=" + baseline.getCost(null));
				lines.add(line.toString());
			}
		}
		return lines;
	}

	private Assignment assign(Project project, NormalTask task, ResourceImpl resource, double units) {
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), units, 0L, this, true);
		return (Assignment) task.getAssignments().getFirst();
	}

	private Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("material", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(5L * 8 * HOUR);
		return task;
	}

	private static ResourceImpl resource(Project project, String name) {
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName(name);
		return resource;
	}

	private static ResourceImpl material(Project project, String name) {
		ResourceImpl resource = resource(project, name);
		resource.setResourceType(ResourceType.Kind.MATERIAL.code());
		resource.setStandardRate(new Rate(100.0D, TimeUnit.NON_TEMPORAL));
		return resource;
	}

	private Project roundTrip(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}
}
