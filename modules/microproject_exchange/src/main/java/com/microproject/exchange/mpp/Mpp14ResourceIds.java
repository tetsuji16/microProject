/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.mpxj.ProjectFile;
import org.mpxj.Resource;

import com.microproject.model.resource.EnterpriseResource;

/**
 * The resource unique IDs of one exported file. MPP14 readers take 16 bits of a resource record's ID, while
 * the assignment, calendar and text records refer to it with 32 bits. ID 0 belongs to the blank resource row
 * of the file, and a base calendar with owner 0 reads as a calendar without owner. A resource outside 1 to
 * 65535 gets a free ID here, and every table asks this projection. The source project is never changed.
 */
final class Mpp14ResourceIds {
	static final int MAX = 0xffff;
	private final Map<Integer, Integer> renumbered = new HashMap<>();

	private Mpp14ResourceIds() {
	}

	/** Gives the same result for the same project, so the read-back check can ask for it again. */
	static Mpp14ResourceIds of(ProjectFile project) throws IOException {
		Set<Integer> resources = new HashSet<>();
		for (Resource resource : project.getResources()) {
			Integer uid = resource.getUniqueID();
			if (uid != null && uid != EnterpriseResource.UNASSIGNED_ID && !resources.add(uid))
				throw new IOException("Duplicate MPP resource identifier: " + uid);
		}
		// An assignment may name a resource that the project does not hold. Never give it one.
		Set<Integer> taken = new HashSet<>(resources);
		project.getResourceAssignments().stream().map(assignment -> assignment.getResourceUniqueID())
			.filter(Objects::nonNull).forEach(taken::add);
		var ids = new Mpp14ResourceIds();
		int next = 1;
		for (Resource resource : project.getResources()) {
			if (!needsNewId(resource)) continue;
			while (taken.contains(next)) next++;
			if (next > MAX) throw new IOException("Too many resources for an MPP file (at most " + MAX + ")");
			ids.renumbered.put(resource.getUniqueID(), next++);
		}
		return ids;
	}

	private static boolean needsNewId(Resource resource) {
		// A missing or negative ID is an error in the source, which the writer reports.
		Integer uid = resource.getUniqueID();
		return uid != null && (uid > MAX || uid == 0 && !isBlankRow(resource));
	}

	/** Project's own files hold an unnamed resource with row ID 0 and unique ID 0 before the real ones. */
	private static boolean isBlankRow(Resource resource) {
		return Integer.valueOf(0).equals(resource.getID()) && (resource.getName() == null || resource.getName().isEmpty())
			&& resource.getTaskAssignments().isEmpty();
	}

	/** The ID to write for a resource ID of the source. Null and the unassigned marker stay as they are. */
	Integer get(Integer uniqueId) {
		return renumbered.getOrDefault(uniqueId, uniqueId);
	}
}
