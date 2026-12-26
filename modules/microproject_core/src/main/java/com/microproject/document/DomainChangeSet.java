/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.document;

import java.util.List;

import com.microproject.field.Field;

/**
 * Everything one committed command changed, carried by each of its notifications.
 *
 * <p>A view installs a revision once, on the first notification it receives. The change set lets
 * that single installation account for every object of the command, including the ones that later
 * notifications of the same revision name.</p>
 *
 * @param revision committed project revision
 * @param changes changed objects in the order the command recorded them
 * @param scheduleChanged whether dates, actuals or a baseline may have moved
 */
public record DomainChangeSet(long revision, List<Change> changes, boolean scheduleChanged) {
	public DomainChangeSet {
		changes = List.copyOf(changes);
	}

	/** One changed object; {@code type} is one of the {@link ObjectEvent} type constants. */
	public record Change(Object object, int type, Field field) { }
}
