/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.assignment;

import com.microproject.field.FieldContext;

/** Shared visibility rules for baseline fields rolled up from child values. */
public final class TimeDistributedFieldVisibility {
	private TimeDistributedFieldVisibility() {
	}

	/** A scalar manual cost cannot be apportioned, including inside mixed-owner rollups. */
	public static boolean hasUnknownManualCost(Iterable<?> children, FieldContext context, boolean actual, boolean earnedValue) {
		var pending = new java.util.ArrayDeque<Object>();
		for (Object child : children) if (child != null) pending.add(child);
		var visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
		while (!pending.isEmpty()) {
			Object child = pending.removeLast();
			if (!visited.add(child)) continue;
			if (child instanceof Assignment assignment && assignment.hasUnknownManualCost(context, earnedValue)) return true;
			if (child instanceof com.microproject.model.task.NormalTask task)
				for (Object value : task.aggregateVisibilityChildren(actual)) if (value != null) pending.add(value);
		}
		return false;
	}

	public static boolean hasAggregateOwner(Object value) {
		if (value instanceof Assignment assignment) return assignment.getImportedAggregateWork() != null;
		if (value instanceof com.microproject.model.task.Project project) return project.hasImportedAggregateWork();
		if (value instanceof com.microproject.model.task.NormalTask task) return task.getProject() != null && task.getProject().hasImportedAggregateWork();
		if (value instanceof com.microproject.model.resource.ResourceImpl resource) return resource.getGlobalResource() != null && resource.getGlobalResource().hasImportedAggregateWork();
		if (value instanceof com.microproject.model.resource.EnterpriseResource resource) return resource.hasImportedAggregateWork();
		return false;
	}
	/** An unknown contributing aggregate makes its enclosing rollup unknown too. */
	public static boolean hasUnknownAggregate(Iterable<?> children, FieldContext context, boolean actual) {
		return hasUnknown(children, context, actual ? 1 : 0);
	}
	public static boolean hasUnknownRemaining(Iterable<?> children, FieldContext context) {
		return hasUnknown(children, context, 2);
	}
	private static boolean hasUnknown(Iterable<?> children, FieldContext context, int kind) {
		var pending = new java.util.ArrayDeque<Object>();
		for (Object child : children) if (child != null) pending.add(child);
		var visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
		while (!pending.isEmpty()) {
			Object child = pending.removeLast();
			if (!visited.add(child)) continue;
			if (child instanceof Assignment assignment && assignment.getImportedAggregateWork() != null) {
				if (kind == 0 ? assignment.fieldHideWork(context)
						: kind == 1 ? assignment.fieldHideActualWork(context) : assignment.fieldHideRemainingWork(context)) return true;
			} else if (child instanceof com.microproject.model.task.NormalTask task) {
				for (Object value : task.aggregateVisibilityChildren(kind == 1)) if (value != null) pending.add(value);
			}
		}
		return false;
	}
	/**
	 * Hides a baseline field when no child supplies time-distributed fields or
	 * every child that does is hidden for the requested range.
	 */
	public static boolean isBaselineFieldHidden(Iterable<?> children, int baseline, FieldContext fieldContext) {
		for (Object child : children) {
			if (!(child instanceof TimeDistributedFields fields))
				continue;
			if (!fields.fieldHideBaselineCost(baseline, fieldContext))
				return false;
		}
		return true;
	}
}
