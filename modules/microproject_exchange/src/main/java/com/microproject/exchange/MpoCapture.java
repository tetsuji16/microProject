/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import com.microproject.model.task.Project;

record MpoCapture(SerializedProjectXml serialized, java.util.Map<String, byte[]> entries,
		MpoDocumentMetadata metadata, String fingerprint, MpoOperationState operationState, long authoredProgressRevision,
		Project.GanttAnnotationState ganttAnnotation, ProjectHeader header, MpoTaskValues taskValues) {
	/** Cheap, live header values not represented by the task operation journal.
	 * Compare the active scheduling input, not the opposite endpoint derived from tasks. */
	record ProjectHeader(String name, String manager, String notes, boolean forward, long activeDate, long statusDate, Long nativeStart) {
		static ProjectHeader of(Project p) {
			boolean forward = p.isForward();
			return new ProjectHeader(p.getName(), p.getManager(), MpoProjectNotes.value(p), forward,
				forward ? p.getStartDate() : p.getFinishDate(), p.isStatusDateSet() ? p.getStatusDate() : 0L,
				MpoNativeOrigin.value(p));
		}
		boolean matches(Project p) { return equals(of(p)); }
	}
}
