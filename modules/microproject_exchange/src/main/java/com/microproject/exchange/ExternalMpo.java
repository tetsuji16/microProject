/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.util.Map;

import com.microproject.collaboration.OperationLog;
import com.microproject.model.task.Project;

record ExternalMpo(OperationLog.DocumentLog document, MpoExtensions extensions, String manifestDocumentId, Long manifestProjectId, Map<Long, Long> taskIdentities, MpoArchiveSnapshot snapshot, Project.GanttAnnotation ganttAnnotation, String rawBoundary, String externalLinks) { }
