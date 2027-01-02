/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.transaction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Shared exception boundary: restore failures are distinct from edit and publication failures. */
public final class RestorationFailure {
	private RestorationFailure() { }

	@SuppressWarnings("removal")
	public static boolean isFatal(Throwable failure) {
		return failure instanceof VirtualMachineError || failure instanceof ThreadDeath;
	}

	/** A fatal restoration error takes precedence over the initiating edit failure. */
	public static Throwable primary(Throwable edit, Throwable restore) {
		Throwable primary = isFatal(restore) ? restore : edit;
		Throwable secondary = primary == restore ? edit : restore;
		attachDiagnostic(primary, secondary);
		return primary;
	}

	/** Keep diagnostic errors without creating cyclic/self-suppressed exception graphs. */
	public static void attachDiagnostic(Throwable primary, Throwable secondary) {
		try {
			if (!leadsTo(primary, secondary) && !leadsTo(secondary, primary)) primary.addSuppressed(secondary);
		} catch (VirtualMachineError noRoomForDiagnosis) {
			// Diagnostics are best effort; do not replace the original fatal object.
		}
	}

	private static boolean leadsTo(Throwable from, Throwable to) {
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		List<Throwable> open = new ArrayList<>(List.of(from));
		while (!open.isEmpty()) {
			Throwable current = open.removeLast();
			if (current == to) return true;
			if (!seen.add(current)) continue;
			if (current.getCause() != null) open.add(current.getCause());
			open.addAll(List.of(current.getSuppressed()));
		}
		return false;
	}
}
