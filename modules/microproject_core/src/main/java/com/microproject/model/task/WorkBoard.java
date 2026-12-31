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
package com.microproject.model.task;

import java.util.List;
import java.util.Objects;

/** Document-local board. A snapshot is ordered and immutable so it can be held by Undo. */
public final class WorkBoard {
	public enum Kind {
		COLUMN, CARD, DAY, CHECK, LABEL, CHANGE, SPRINT, ACTUAL, GOAL, COMMENT, ATTACHMENT, FIELD
	}

	/** The owning project scopes all IDs. Empty task ID denotes a project-level item. */
	public record Item(Kind kind, String id, String taskId, String parentId, String value) {
		public Item {
			Objects.requireNonNull(kind);
			if (id.isBlank()) throw new IllegalArgumentException("Missing board item ID");
			Objects.requireNonNull(taskId);
			Objects.requireNonNull(parentId);
			Objects.requireNonNull(value);
		}
	}

	private volatile List<Item> items = List.of();

	public List<Item> snapshot() {
		return items;
	}

	public void replace(List<Item> next) {
		var copy = List.copyOf(next);
		if (copy.stream().map(Item::id).distinct().count() != copy.size())
			throw new IllegalArgumentException("Duplicate board item ID");
		items = copy;
	}
}
