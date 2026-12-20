/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Objects;

import org.mpxj.MPXJException;
import org.mpxj.ProjectFile;
import org.mpxj.mpp.MPPReader;

import com.microproject.model.resource.EnterpriseResource;

/** Reject structural and identity loss before publishing experimental output. */
final class Mpp14ReadBack {
	private Mpp14ReadBack() {
	}

	static void verify(ProjectFile source, byte[] bytes) throws IOException {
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
		for (var task : source.getTasks()) {
			var actual = read.getTaskByUniqueID(task.getUniqueID());
			String key = "task " + task.getUniqueID();
			if (actual == null) {
				throw new IOException("Missing MPP14 " + key);
			}
			check(key + " name", task.getName(), actual.getName());
			check(key + " start", Mpp14Binary.timestamp(task.getStart()), Mpp14Binary.timestamp(actual.getStart()));
			check(key + " finish", Mpp14Binary.timestamp(task.getFinish()), Mpp14Binary.timestamp(actual.getFinish()));
			check(key + " parent", task.getParentTaskUniqueID(), actual.getParentTaskUniqueID());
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
			var actual = read.getResourceByUniqueID(resource.getUniqueID());
			if (actual == null || !Objects.equals(resource.getName(), actual.getName())) {
				throw new IOException("MPP14 resource mismatch for " + resource.getUniqueID());
			}
		}
		check("assignment count", source.getResourceAssignments().size(), read.getResourceAssignments().size());
		for (var assignment : source.getResourceAssignments()) {
			var actual = read.getResourceAssignments().getByUniqueID(assignment.getUniqueID());
			if (actual == null || !Objects.equals(assignment.getTaskUniqueID(), actual.getTaskUniqueID())
				|| !Objects.equals(resourceId(assignment.getResourceUniqueID()), resourceId(actual.getResourceUniqueID()))) {
				throw new IOException("MPP14 assignment mismatch for " + assignment.getUniqueID());
			}
		}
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
