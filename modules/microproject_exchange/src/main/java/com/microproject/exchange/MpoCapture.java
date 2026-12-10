/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import com.microproject.model.task.Project;

record MpoCapture(SerializedProjectXml serialized, java.util.Map<String, byte[]> entries,
		MpoDocumentMetadata metadata, String fingerprint, MpoOperationState operationState, long authoredProgressRevision,
		Project.GanttAnnotationState ganttAnnotation) { }
