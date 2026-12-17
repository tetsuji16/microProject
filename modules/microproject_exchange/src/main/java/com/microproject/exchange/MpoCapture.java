/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.util.Map;

import com.microproject.model.task.Project;
import com.microproject.view.configuration.GanttBarFormatOverrides;

record MpoCapture(SerializedProjectXml serialized, java.util.Map<String, byte[]> entries,
		MpoDocumentMetadata metadata, String fingerprint, MpoOperationState operationState, long authoredProgressRevision,
		Project.GanttAnnotationState ganttAnnotation, ProjectHeader header, MpoTaskValues taskValues) {
	/** Cheap, live header values not represented by the task operation journal.
	 * Compare the active scheduling input, not the opposite endpoint derived from tasks.
	 * Project Information and report preset witnesses are the exact values captured for the archive.  */
	record ProjectHeader(String name, String manager, String notes, boolean forward, long activeDate, long statusDate, Long nativeStart,
			MpoProjectFields.Values fields, Map<String, String> reportPresets, GanttBarFormatOverrides.Snapshot barFormats) {
		static ProjectHeader of(Project p) {
			return of(p, MpoProjectFields.Values.of(p), p.snapshotCustomReportPresets(), p.getGanttBarFormatOverrides().snapshot());
		}
		static ProjectHeader of(Project p, MpoProjectFields.Values written, Map<String, String> reportPresets,
				GanttBarFormatOverrides.Snapshot barFormats) {
			boolean forward = p.isForward();
			return new ProjectHeader(p.getName(), p.getManager(), MpoProjectNotes.value(p), forward,
				forward ? p.getStartDate() : p.getFinishDate(), p.isStatusDateSet() ? p.getStatusDate() : 0L,
				MpoNativeOrigin.value(p), written, reportPresets, barFormats);
		}
		boolean matches(Project p) { return equals(of(p)); }
	}
}
