/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

import org.mpxj.MPXJException;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;
import org.mpxj.TimephasedWork;
import org.mpxj.mpp.MPPReader;

import com.microproject.model.resource.EnterpriseResource;

/** Reject structural and identity loss before publishing experimental output. */
final class Mpp14ReadBack {
	private Mpp14ReadBack() {
	}

	static void verify(ProjectFile source, byte[] bytes) throws IOException {
		var audit = Mpp14Audit.inspect(bytes);
		check("binary task count", source.getTasks().size(), audit.tasks().size());
		var links = new HashMap<Mpp14Audit.Link, Integer>();
		for (var task : source.getTasks()) {
			var start = task.getScheduledStart() == null ? task.getStart() : task.getScheduledStart();
			var finish = task.getScheduledFinish() == null ? task.getFinish() : task.getScheduledFinish();
			int progress = task.getPercentageComplete() == null ? 0 : task.getPercentageComplete().intValue();
			check("binary schedule " + task.getUniqueID(), new Mpp14Audit.Schedule(Mpp14Binary.tick(start), Mpp14Binary.tick(finish), progress),
				audit.tasks().get(task.getUniqueID()));
			for (var edge : task.getPredecessors()) {
				double minutes = edge.getLag() == null ? 0 : edge.getLag()
					.convertUnits(org.mpxj.TimeUnit.MINUTES, source.getProjectProperties()).getDuration();
				links.merge(new Mpp14Audit.Link(edge.getPredecessorTask().getUniqueID(), task.getUniqueID(),
					edge.getType().getValue(), Math.toIntExact(Math.round(minutes * 10))), 1, Integer::sum);
			}
		}
		check("binary dependencies", links, audit.links());
		var expectedContours = new HashMap<Integer, Integer>();
		for (var assignment : source.getResourceAssignments()) {
			int code = Mpp14Timephased.contourCode(assignment);
			var raw = Mpp14SourceData.assignmentFields(assignment);
			boolean header = raw.isEmpty() ? code != 0 || !assignment.getRawTimephasedRemainingRegularWork().isEmpty()
				: raw.containsKey(49);
			if (header) expectedContours.put(assignment.getUniqueID(), code);
			else if (code != 0) throw new IOException("Missing MPP14 work contour header for assignment " + assignment.getUniqueID());
		}
		check("binary assignment work contours", expectedContours, audit.workContours());
		ProjectFile read;
		try {
			read = new MPPReader().read(new ByteArrayInputStream(bytes));
		} catch (MPXJException ex) {
			throw new IOException("MPP14 read-back failed", ex);
		}
		if (!read.getIgnoredErrors().isEmpty()) {
			throw new IOException("MPP14 reader reported an error", read.getIgnoredErrors().getFirst());
		}
		check("task count", source.getTasks().size(), read.getTasks().size());
		var resourceIds = Mpp14ResourceIds.of(source);
		var taskCalendars = new Mpp14TaskCalendarReadBack(source, read, resourceIds);
		for (var task : source.getTasks()) {
			var actual = read.getTaskByUniqueID(task.getUniqueID());
			String key = "task " + task.getUniqueID();
			if (actual == null) {
				throw new IOException("Missing MPP14 " + key);
			}
			checkCustom(key, task::getText, actual::getText, task::getFlag, actual::getFlag,
				task::getNumber, actual::getNumber);
			check(key + " name", task.getName(), actual.getName());
			check(key + " start", task.getStart(), actual.getStart());
			check(key + " finish", task.getFinish(), actual.getFinish());
			check(key + " parent", task.getParentTaskUniqueID(), actual.getParentTaskUniqueID());
			taskCalendars.verify(key, task, actual);
			check(key + " predecessor count", task.getPredecessors().size(), actual.getPredecessors().size());
			for (var link : task.getPredecessors()) {
				if (actual.getPredecessors().stream().noneMatch(candidate -> candidate.getType() == link.getType()
					&& Objects.equals(candidate.getPredecessorTask().getUniqueID(), link.getPredecessorTask().getUniqueID()))) {
					throw new IOException("Missing MPP14 dependency for " + key);
				}
			}
		}
		for (var resource : source.getResources()) {
			if (Integer.valueOf(EnterpriseResource.UNASSIGNED_ID).equals(resource.getUniqueID())) {
				continue;
			}
			var actual = read.getResourceByUniqueID(resourceIds.get(resource.getUniqueID()));
			if (actual == null || !Objects.equals(resource.getName(), actual.getName())) {
				throw new IOException("MPP14 resource mismatch for " + resource.getUniqueID());
			}
			String key = "resource " + resource.getUniqueID();
			check(key + " code", resource.getCode(), actual.getCode());
			check(key + " calendar", calendarId(resource), calendarId(actual));
			if (resource.getType() != null) {
				var type = resource.getType() == org.mpxj.ResourceType.NON_LABOR
					? org.mpxj.ResourceType.MATERIAL : resource.getType();
				check(key + " type", type, actual.getType());
			}
			if (resource.getMaterialLabel() != null) {
				check(key + " material label", resource.getMaterialLabel(), actual.getMaterialLabel());
			}
			checkCustom(key, resource::getText, actual::getText,
				resource::getFlag, actual::getFlag, resource::getNumber, actual::getNumber);
		}
		check("assignment count", source.getResourceAssignments().size(), read.getResourceAssignments().size());
		for (var assignment : source.getResourceAssignments()) {
			var actual = read.getResourceAssignments().getByUniqueID(assignment.getUniqueID());
			if (actual == null || !Objects.equals(assignment.getTaskUniqueID(), actual.getTaskUniqueID())
				|| !Objects.equals(resourceId(resourceIds.get(assignment.getResourceUniqueID())), resourceId(actual.getResourceUniqueID()))) {
				throw new IOException("MPP14 assignment mismatch for " + assignment.getUniqueID());
			}
			String key = "assignment " + assignment.getUniqueID();
			// MPP's absent contour is read as the format's default FLAT.
			var contour = assignment.getWorkContour() == null ? org.mpxj.WorkContour.FLAT : assignment.getWorkContour();
			check(key + " work contour", contour, actual.getWorkContour());
			checkWork(key + " actual", assignment.getRawTimephasedActualRegularWork(),
				actual.getRawTimephasedActualRegularWork(), assignment, actual);
			checkWork(key + " remaining", assignment.getRawTimephasedRemainingRegularWork(),
				actual.getRawTimephasedRemainingRegularWork(), assignment, actual);
			Mpp14Overtime.verify(assignment, actual);
			checkWork(key + " overtime actual", assignment.getRawTimephasedActualOvertimeWork(),
				actual.getRawTimephasedActualOvertimeWork(), assignment, actual);
			checkWork(key + " overtime remaining", assignment.getRawTimephasedRemainingOvertimeWork(),
				actual.getRawTimephasedRemainingOvertimeWork(), assignment, actual);
			checkCustom(key, assignment::getText, actual::getText,
				assignment::getFlag, actual::getFlag, null, null);
		}
	}

	private static void checkWork(String field, List<TimephasedWork> source, List<TimephasedWork> saved,
			org.mpxj.ResourceAssignment before, org.mpxj.ResourceAssignment after) throws IOException {
		if (source.isEmpty()) return;
		var expected = source.stream().filter(item -> item.getTotalAmount().getDuration() > 0).toList();
		var actual = saved.stream().filter(item -> item.getTotalAmount().getDuration() > 0).toList();
		check(field + " intervals", expected.size(), actual.size());
		for (int i = 0; i < expected.size(); i++) {
			var a = expected.get(i);
			var b = actual.get(i);
			double minutes = a.getTotalAmount().convertUnits(TimeUnit.MINUTES, before.getParentFile().getProjectProperties()).getDuration();
			double read = b.getTotalAmount().convertUnits(TimeUnit.MINUTES, after.getParentFile().getProjectProperties()).getDuration();
			if (!Double.isFinite(read) || Math.abs(minutes - read) > 1.0 / 60 + 1e-7)
				throw new IOException("MPP14 work changed for " + field + " interval " + i);
			var calendar = after.getEffectiveCalendar();
			if (Math.abs(calendar.getWork(a.getStart(), b.getStart(), TimeUnit.MINUTES).getDuration()) > 0.1
					|| Math.abs(calendar.getWork(a.getFinish(), b.getFinish(), TimeUnit.MINUTES).getDuration()) > 0.1)
				throw new IOException("MPP14 work dates changed for " + field + " interval " + i);
		}
	}

	private static void checkCustom(String key, IntFunction<String> text, IntFunction<String> savedText,
			IntPredicate flag, IntPredicate savedFlag, IntFunction<Number> number, IntFunction<Number> savedNumber)
			throws IOException {
		for (int i = 1; i <= 30; i++) {
			if (!Objects.equals(text.apply(i), savedText.apply(i))) {
				throw new IOException("MPP14 text " + i + " mismatch for " + key);
			}
			if (i <= 20) {
				check(key + " flag " + i, flag.test(i), savedFlag.test(i));
				if (number != null) {
					var expected = number.apply(i);
					var actual = savedNumber.apply(i);
					// MPXJ materializes absent MPP numeric fields as zero.
					if (expected == null && actual != null && actual.doubleValue() == 0) continue;
					check(key + " number " + i, expected == null ? null : expected.doubleValue(),
						actual == null ? null : actual.doubleValue());
				}
			}
		}
	}

	private static Integer calendarId(org.mpxj.Resource resource) {
		return resource.getCalendar() == null ? null : resource.getCalendar().getUniqueID();
	}

	private static int resourceId(Integer value) {
		return value == null ? EnterpriseResource.UNASSIGNED_ID : value;
	}

	private static void check(String field, Object expected, Object actual) throws IOException {
		if (!Objects.equals(expected, actual)) {
			throw new IOException("MPP14 read-back mismatch for " + field + " (expected " + expected + ", got " + actual + ")");
		}
	}
}
