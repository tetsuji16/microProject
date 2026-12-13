/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.util.Map;

import com.microproject.collaboration.OperationLog;

record ExternalMpo(OperationLog.DocumentLog document, MpoExtensions extensions, String manifestDocumentId, Long manifestProjectId, Map<Long, Long> taskIdentities, MpoArchiveSnapshot snapshot, MpoManifest.GanttSettings gantt, String rawBoundary, String externalLinks) { }
