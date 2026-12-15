/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.ui.dialog.util.ComponentFactory;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.undo.UndoController;

/** Ordinary resource-information text fields are private until OK, including focus and tab changes.
 * Never undo an already-published model edit merely to remove typing belonging to this dialog. */
final class ResourceInformationTextDrafts {
	private static final Set<String> TEXT = Set.of("Field.name","Field.notes","Field.initials","Field.group",
		"Field.emailAddress","Field.rbsCode","Field.materialLabel");
	private static ResourcePool poolOf(Resource owner) { return owner instanceof com.microproject.model.resource.ResourceImpl r ? r.getResourcePool() : null; }
	private record Pending(Resource owner, ResourcePool pool, Field field, FieldContext context, Object before, String next) {
		FieldComponentMap exactTarget() { return new FieldComponentMap(owner,context); }
		boolean current(Resource live) {
			return live == owner && poolOf(owner) == pool && pool.getResourceList().stream().anyMatch(r -> r == owner)
				&& !field.isReadOnly(exactTarget(),context)
				&& Objects.equals(before,field.getValue(exactTarget(),context));
		}
	}
	private final LinkedHashMap<String,Pending> edits=new LinkedHashMap<>();
	static Set<String> fieldIds() { return TEXT; }
	boolean supports(Field field,Object target) { return target instanceof Resource r && poolOf(r) != null && TEXT.contains(field.getId()); }
	boolean changed() { return !edits.isEmpty(); }
	void clear() { edits.clear(); }
	boolean stage(Resource owner,Field field,FieldContext context,Object displayedBefore,String value) throws FieldParseException {
		if (!supports(field,owner)) return false;
		var ref=new FieldComponentMap(owner,context);
		if (field.isReadOnly(ref,context)) throw new FieldParseException(field.syntaxErrorForField());
		field.validateValue(value,context);
		var previous=edits.get(field.getId());
		if (previous != null && previous.owner != owner) throw new FieldParseException(field.syntaxErrorForField());
		Object baseline=previous==null ? field.getValue(ref,context) : previous.before;
		if (previous==null && !Objects.equals(Objects.toString(displayedBefore,""),Objects.toString(baseline,"")))
			throw new FieldParseException(com.microproject.i18n.Messages.getString("ResourceInformationDialog.DraftConflict"));
		if (Objects.equals(Objects.toString(baseline,""),value)) edits.remove(field.getId());
		else edits.put(field.getId(),new Pending(owner,poolOf(owner),field,context,baseline,value));
		return true;
	}
	void restore(List<FieldComponentMap> maps) {
		for (var pending : edits.values()) for (var map : maps) {
			if (map.getObject()!=pending.owner) continue;
			var component=map.existingComponent(pending.field.getId());
			if (component==null) continue;
			ComponentFactory.restoreDraftText(component,pending.next);
		}
	}
	private static final String NAME="Field.name";
	private static final String INITIALS="Field.initials";
	/** The name setter fills blank initials without an edit of its own. Fill them first as an edit of
	 *  this session, so one Undo restores the blank initials and the name, in that order (#2492). */
	private static boolean fillBlankInitials(Resource owner,com.microproject.node.model.NodeModel outline,
			com.microproject.node.Node node,Object source,FieldContext context,String name) throws FieldParseException {
		String current=owner.getInitials();
		if ((current!=null && !current.isEmpty()) || name==null || name.isEmpty()) return true;
		Field initials=com.microproject.configuration.Configuration.getFieldFromId(INITIALS);
		if (initials==null) return false;
		String filled=name.substring(0,1);
		outline.setFieldValue(initials,node,source,filled,context,com.microproject.node.model.NodeModel.NORMAL);
		return Objects.equals(owner.getInitials(),filled);
	}
	boolean accept(Resource owner, Object source, java.util.function.BooleanSupplier stillAdmitted) {
		if (edits.isEmpty()) return true;
		var pool=poolOf(owner);
		if (pool==null || pool.getUndoController()==null) return false;
		var history=pool.getUndoController();
		// Name last: a name typed over blank initials fills them, so staged initials go first (#2492).
		var batch=edits.values().stream().sorted(java.util.Comparator.comparing(p -> NAME.equals(p.field.getId()))).toList();
		Object token=new Object();
		var session=history.beginSession(token);
		UndoController.enterDialogEditScope(token);
		try {
			boolean applied=ProjectMutationState.coordinated(() -> {
				if (!stillAdmitted.getAsBoolean() || batch.stream().anyMatch(p -> !p.current(owner))) return false;
				var outline=pool.getResourceOutline();
				var node=outline.search(owner);
				if (node==null || node.getImpl()!=owner) return false;
				try {
					for (var pending:batch) {
						if (!stillAdmitted.getAsBoolean() || !pending.current(owner)) return false;
						if (NAME.equals(pending.field.getId()) && !edits.containsKey(INITIALS)
								&& !fillBlankInitials(owner,outline,node,source,pending.context,pending.next)) return false;
						// The same pool-owned node-model operation used by the resource sheet. It owns
						// revision, notifications, Undo and all projects sharing this pool.
						outline.setFieldValue(pending.field,node,source,pending.next,pending.context,
							com.microproject.node.model.NodeModel.NORMAL);
						if (!Objects.equals(pending.field.getValue(pending.exactTarget(),pending.context),pending.next)) return false;
					}
					return true;
				} catch (FieldParseException rejected) { return false; }
			});
			// ResourceFieldMutationService may publish edits only after the outer coordinator
			// releases. Keep our tiny owner scope alive until normal Undo publication completes.
			if (applied) { session.commit(); clear(); } else session.rollback();
			return applied;
		} catch (RuntimeException failure) {
			session.rollback(); throw failure;
		} finally { UndoController.exitDialogEditScope(); }
	}
}
