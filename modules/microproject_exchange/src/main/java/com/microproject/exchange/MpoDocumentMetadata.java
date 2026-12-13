/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import com.microproject.model.task.ProgressLineSettings;

record MpoDocumentMetadata(String documentId, long uniqueId, String name, String sharedResourcePoolFile,
		long sharedResourcePoolProjectId, long statusDate, java.util.Map<String, String> embeddedSources,
		ProgressLineSettings progressLines) { }
