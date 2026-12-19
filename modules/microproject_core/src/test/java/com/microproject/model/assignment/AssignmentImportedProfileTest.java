/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.model.assignment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ObjectStreamClass;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

class AssignmentImportedProfileTest {
	@Test
	void baselineScalarsAreKeptPerSlotUntilDropped() {
		AssignmentImportedProfile profile = new AssignmentImportedProfile();
		profile.putBaselineValues(0, 10L, 20L, 30L);
		profile.putBaselineValues(3, null, 40L, 0L);

		assertEquals(new Assignment.BaselineValues(10L, 20L, 30L), profile.baselineValues(0));
		assertEquals(new Assignment.BaselineValues(null, 40L, 0L), profile.baselineValues(3));
		assertNull(profile.baselineValues(1));

		profile.dropBaselineValues(0);
		assertNull(profile.baselineValues(0));
		assertEquals(new Assignment.BaselineValues(null, 40L, 0L), profile.baselineValues(3));
		profile.dropBaselineValues(3);
		profile.dropBaselineValues(3);
		assertNull(profile.baselineValues(3));
	}

	@Test
	void reimportingASlotReplacesItsScalars() {
		AssignmentImportedProfile profile = new AssignmentImportedProfile();
		profile.putBaselineValues(2, 1L, 2L, 3L);
		profile.putBaselineValues(2, 4L, 5L, 6L);

		assertEquals(new Assignment.BaselineValues(4L, 5L, 6L), profile.baselineValues(2));
	}

	@Test
	void timephasedWorkIsKeptOnlyInsideAPreservingEditAndAfterNestedOnes() {
		AssignmentImportedProfile profile = new AssignmentImportedProfile();
		assertTrue(profile.dropsTimephasedWorkOnEdit());
		AtomicBoolean insideOuter = new AtomicBoolean();
		AtomicBoolean afterInner = new AtomicBoolean();

		profile.preserveTimephasedWorkDuring(() -> {
			profile.preserveTimephasedWorkDuring(() -> insideOuter.set(!profile.dropsTimephasedWorkOnEdit()));
			afterInner.set(!profile.dropsTimephasedWorkOnEdit());
		});

		assertTrue(insideOuter.get());
		assertTrue(afterInner.get(), "the outer edit still keeps the work after a nested one ends");
		assertTrue(profile.dropsTimephasedWorkOnEdit());
	}

	@Test
	void aFailingEditStillEndsThePreservation() {
		AssignmentImportedProfile profile = new AssignmentImportedProfile();

		assertThrows(IllegalStateException.class, () -> profile.preserveTimephasedWorkDuring(() -> {
			throw new IllegalStateException("edit failed");
		}));
		assertTrue(profile.dropsTimephasedWorkOnEdit());
	}

	@Test
	void copyIsIndependentOfTheOriginal() {
		AssignmentImportedProfile original = new AssignmentImportedProfile();
		original.putBaselineValues(1, 1L, 2L, 3L);
		AssignmentImportedProfile copy = original.copy();

		copy.dropBaselineValues(1);
		copy.putBaselineValues(4, 7L, 8L, 9L);

		assertEquals(new Assignment.BaselineValues(1L, 2L, 3L), original.baselineValues(1));
		assertNull(original.baselineValues(4));
		assertFalse(copy.baselineValues(4) == null);
	}

	@Test
	void assignmentSerializedFormKeepsOnlyDetailAndCreated() {
		ObjectStreamClass form = ObjectStreamClass.lookup(Assignment.class);

		assertEquals(56779404923241L, form.getSerialVersionUID());
		assertEquals(2, form.getFields().length);
		assertEquals("created", form.getFields()[0].getName());
		assertEquals("detail", form.getFields()[1].getName());
	}
}
