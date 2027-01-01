/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import java.util.List;

/** Stable field identifiers for the optional CCPM management columns. */
public final class CriticalChainManagementFields {
	public static final String STATUS_FIELD_ID = "Field.ccpmManagementStatus";
	public static final String CRITICAL_CHAIN_FIELD_ID = "Field.ccpmCriticalChain";
	public static final String FIXED_FINISH_FIELD_ID = "Field.ccpmFixedFinish";
	public static final String PLAN_DIFFERENCE_FIELD_ID = "Field.ccpmPlanDifference";
	public static final String BUFFER_DELTA_FIELD_ID = "Field.ccpmBufferDelta";
	public static final String BUFFER_REMAINING_FIELD_ID = "Field.ccpmBufferRemaining";
	public static final String BUFFER_PERCENT_FIELD_ID = "Field.ccpmBufferPercent";
	public static final String RESOURCE_PREDECESSORS_FIELD_ID = "Field.ccpmResourcePredecessors";
	public static final String COMPETING_TASKS_FIELD_ID = "Field.ccpmCompetingTasks";
	public static final String RESOURCE_CONFLICT_COUNT_FIELD_ID = "Field.ccpmResourceConflictCount";
	public static final String MERGE_BUFFER_FIELD_ID = "Field.ccpmMergeBuffer";
	public static final String MERGE_BUFFER_REMAINING_FIELD_ID = "Field.ccpmMergeBufferRemaining";
	public static final String ACTIONABLE_REASON_FIELD_ID = "Field.ccpmActionableReason";

	/** The short row state is rendered beside Name, so the first view remains five columns. */
	public static final List<String> DEFAULT_TASK_FIELD_IDS = List.of(
		"Field.id", "Field.name", "Field.duration", "Field.finish", "Field.actualFinish");

	public static final List<String> OPTIONAL_FIELD_IDS = List.of(CRITICAL_CHAIN_FIELD_ID, FIXED_FINISH_FIELD_ID,
		PLAN_DIFFERENCE_FIELD_ID, BUFFER_DELTA_FIELD_ID, BUFFER_REMAINING_FIELD_ID, BUFFER_PERCENT_FIELD_ID,
		RESOURCE_PREDECESSORS_FIELD_ID, COMPETING_TASKS_FIELD_ID, RESOURCE_CONFLICT_COUNT_FIELD_ID,
		MERGE_BUFFER_FIELD_ID, MERGE_BUFFER_REMAINING_FIELD_ID, ACTIONABLE_REASON_FIELD_ID);

	private CriticalChainManagementFields() { }
}
