/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class AggregateActualWorkAllocationTest {
    @Test void preservesExactTotalAndStableTieForSubunitRounding() {
        assertArrayEquals(new long[]{1,0}, AggregateActualWork.allocate(1, new long[]{8,8}));
        assertArrayEquals(new long[]{0,1}, AggregateActualWork.allocate(1, new long[]{1,2}));
        assertArrayEquals(new long[]{2,1,0}, AggregateActualWork.allocate(3, new long[]{8,4,0}));
        assertArrayEquals(new long[]{1,1,0}, AggregateActualWork.allocate(2, new long[]{1,1,1}));
    }
    @Test void productAndAccumulatedWeightCannotOverflow() {
        assertArrayEquals(new long[]{2_000_000_001L,2_000_000_000L},
            AggregateActualWork.allocate(4_000_000_001L, new long[]{Long.MAX_VALUE,Long.MAX_VALUE}));
    }
    @Test void ambiguousZeroWeightsRefuseAndUniqueAssignmentCanOwnTotal() {
        assertThrows(IllegalArgumentException.class, () -> AggregateActualWork.allocate(3, new long[]{0,0}));
        assertThrows(IllegalArgumentException.class, () -> AggregateActualWork.allocate(3, new long[0]));
        assertThrows(IllegalArgumentException.class, () -> AggregateActualWork.allocate(-3, new long[]{8,4}));
        assertThrows(IllegalArgumentException.class, () -> AggregateActualWork.allocate(3, new long[]{-1,4}));
        assertArrayEquals(new long[]{3}, AggregateActualWork.allocate(3, new long[]{0}));
        assertArrayEquals(new long[]{0,0}, AggregateActualWork.allocate(0, new long[]{0,0}));
    }
}
