// MIT License
// Copyright (c) 2026 microProject
package com.microproject.ccpm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Calculates buffer values from detached work measurements in input order. */
public final class BufferMath {
	private BufferMath() {}

	public enum Status { GREEN, AMBER, RED }

	public record Measurement(long planned, long consumed, long remaining, double ratio, Status status) {}

	public static Measurement buffer(long planned, long consumed) {
		long safePlanned = Math.max(0L, planned);
		long safeConsumed = Math.max(0L, consumed);
		long remaining = Math.max(0L, safePlanned - safeConsumed);
		double ratio = safePlanned == 0L ? (safeConsumed == 0L ? 0D : 1D) : Math.min(1D, (double) safeConsumed / safePlanned);
		Status status = ratio < 1D / 3D ? Status.GREEN : ratio < 2D / 3D ? Status.AMBER : Status.RED;
		return new Measurement(safePlanned, safeConsumed, remaining, ratio, status);
	}

	public record BufferAssignment(long work, long actualWork) { }
	public record ResourceBufferInput(long id, List<BufferAssignment> assignments) {
		public ResourceBufferInput { assignments = List.copyOf(assignments); }
	}

	public static Map<Long, Measurement> resourceBuffers(List<ResourceBufferInput> resources, double fraction) {
		Map<Long, Measurement> result = LinkedHashMap.newLinkedHashMap(resources.size());
		for (ResourceBufferInput resource : resources) {
			if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
			long planned = 0L;
			long consumed = 0L;
			for (BufferAssignment assignment : resource.assignments()) {
				if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
				planned = Math.addExact(planned, assignment.work());
				consumed = Math.addExact(consumed, Math.min(assignment.work(), assignment.actualWork()));
			}
			long plannedBuffer = scaled(planned, fraction);
			long consumedBuffer = Math.min(plannedBuffer, scaled(consumed, fraction));
			result.put(Long.valueOf(resource.id()), buffer(plannedBuffer, consumedBuffer));
		}
		return Collections.unmodifiableMap(result);
	}

	public static long scaled(long duration, double fraction) {
		return Math.round(duration * fraction);
	}
}
