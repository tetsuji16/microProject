/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet;

/** A task-table projection used while CCPM management is active. */
public enum CcpmTaskFilterMode {
	ALL,
	CRITICAL_CHAIN,
	ACTIONABLE,
	CONFLICTS,
	UNFINISHED
}
