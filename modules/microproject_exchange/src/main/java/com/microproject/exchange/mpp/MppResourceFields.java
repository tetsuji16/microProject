/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.util.IdentityHashMap;
import java.util.Map;

import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType.Kind;
import com.microproject.model.task.Project;

/** Preserve source codes and types by object identity, including when export renumbers resource UIDs. */
public final class MppResourceFields {
	public record Fields(String code, org.mpxj.ResourceType type, String label, Kind importedKind) {}
	private final Map<Resource, Fields> fields = new IdentityHashMap<>();

	private MppResourceFields() {
	}

	public static void capture(Project project, Resource resource, org.mpxj.Resource source) {
		if (source.getCode() != null || source.getType() == org.mpxj.ResourceType.COST
				|| source.getType() == org.mpxj.ResourceType.MATERIAL) {
			project.getOrCreateTransientDocumentState(MppResourceFields.class, MppResourceFields::new)
				.fields.put(resource, new Fields(source.getCode(), source.getType(),
					source.getMaterialLabel(), resource.getResourceTypeKind()));
		}
	}

	public static boolean present(Project project) {
		return project.findTransientDocumentState(MppResourceFields.class) != null;
	}

	public static java.util.Map<Long, Fields> snapshot(Project project, java.util.Map<Long, Long> ids) {
		var state = project.findTransientDocumentState(MppResourceFields.class);
		var result = new java.util.LinkedHashMap<Long, Fields>();
		if (state == null) return result;
		for (Resource resource : project.getResourcePool().getResourceList()) {
			var fields = state.fields.get(resource);
			var id = ids.get(resource.getUniqueId());
			if (fields != null && id != null) result.put(id, fields);
		}
		return result;
	}

	public static void restore(Project project, java.util.Map<Long, Fields> values) {
		for (Resource resource : project.getResourcePool().getResourceList()) {
			var fields = values.get(resource.getUniqueId());
			if (fields != null) {
				project.getOrCreateTransientDocumentState(MppResourceFields.class, MppResourceFields::new)
					.fields.put(resource, fields);
			}
		}
	}

	static void apply(Project project, org.mpxj.ProjectFile data, MSPDISerializer serializer) {
		var state = project.findTransientDocumentState(MppResourceFields.class);
		for (Resource resource : project.getResourcePool().getResourceList()) {
			var target = serializer.exportedResource(resource);
			if (target == null || resource == ResourceImpl.getUnassignedInstance()) continue;
			var saved = state == null ? null : state.fields.get(resource);
			if (saved != null) target.setCode(saved.code());
			if (saved != null && saved.importedKind() == resource.getResourceTypeKind() && saved.importedKind() == Kind.WORK) {
				target.setType(saved.type());
				if (saved.label() != null && !saved.label().isEmpty()) {
					target.setUnitOfMeasure(data.getUnitsOfMeasure().getOrCreateByAbbreviation(saved.label()));
				}
			} else if (resource.getResourceTypeKind() == Kind.COST) {
				target.setType(org.mpxj.ResourceType.COST);
			}
		}
	}
}
