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
package com.microproject.model.resource;

import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.transaction.ProjectMutationState;

/** The base calendar choice of a control that is bound to a resource and not to its row, and so can outlive the row. */
public final class ResourceCalendarCommand {
	private ResourceCalendarCommand() {
	}

	/**
	 * Gives a resource of an open document another base calendar through the command of the resource sheet, which
	 * settles all documents of the pool and records the Undo step (#4117).
	 *
	 * @throws FieldParseException when the resource was deleted or its document closed; nothing is changed then (#4129)
	 */
	public static void choose(ResourceImpl resource, Field field, Object chosen, Object source, FieldContext context)
			throws FieldParseException {
		FieldParseException[] refusal = { null };
		ProjectMutationState.coordinated(() -> {
			try {
				ResourcePool pool = resource.getResourcePool();
				NodeModel rows = pool == null ? null : pool.getResourceOutline();
				Node row = rows == null ? null : rows.search(resource);
				if (row == null || row.getImpl() != resource || pool.getProjects().isEmpty()
						|| pool.getResourceList().stream().noneMatch(member -> member == resource))
					throw new FieldParseException(Messages.getString("ResourceInformationDialog.DraftConflict"));
				rows.setFieldValue(field, row, source, chosen, context, NodeModel.NORMAL);
			} catch (FieldParseException refused) {
				refusal[0] = refused;
			}
		});
		if (refusal[0] != null) throw refusal[0];
	}
}
