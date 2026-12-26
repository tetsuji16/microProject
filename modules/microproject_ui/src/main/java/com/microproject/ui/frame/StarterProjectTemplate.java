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
package com.microproject.ui.frame;

import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.ui.dialog.UsabilityStrings;

/** Localized starter projects shared by the new-project workflow. */
record StarterProjectTemplate(String name, String[][] tasks) {
	private static final Logger logger = Logger.getLogger(StarterProjectTemplate.class.getName());

	static StarterProjectTemplate forId(String templateId) {
		String[][] definitions = switch (templateId) {
			case "software" -> new String[][] {
				{UsabilityStrings.text("template.software.backlog"), "2"},
				{UsabilityStrings.text("template.software.architecture"), "3"},
				{UsabilityStrings.text("template.software.implementation"), "10"},
				{UsabilityStrings.text("template.software.test"), "5"},
				{UsabilityStrings.text("template.software.release"), "0"} };
			case "construction" -> new String[][] {
				{UsabilityStrings.text("template.construction.site"), "5"},
				{UsabilityStrings.text("template.construction.foundation"), "8"},
				{UsabilityStrings.text("template.construction.structure"), "15"},
				{UsabilityStrings.text("template.construction.utilities"), "8"},
				{UsabilityStrings.text("template.construction.inspection"), "0"} };
			default -> new String[][] {
				{UsabilityStrings.text("template.basic.planning"), "2"},
				{UsabilityStrings.text("template.basic.execution"), "5"},
				{UsabilityStrings.text("template.basic.review"), "2"},
				{UsabilityStrings.text("template.basic.complete"), "0"} };
		};
		String name = switch (templateId) {
			case "software" -> UsabilityStrings.text("template.name.software");
			case "construction" -> UsabilityStrings.text("template.name.construction");
			default -> UsabilityStrings.text("template.name.basic");
		};
		return new StarterProjectTemplate(name, definitions);
	}

	/**
	 * Parses a template task duration (in days) from the task definition row.
	 * A malformed token or a short row degrades to a zero-day (milestone) task
	 * instead of crashing template creation with an uncaught
	 * NumberFormatException / ArrayIndexOutOfBoundsException (issue #178).
	 */
	static long templateTaskDurationDays(String[] definition) {
		if (definition == null || definition.length < 2) {
			return 0L;
		}
		return parseTemplateDurationDays(definition[1]);
	}

	/**
	 * Parses a template task duration (in days) from the template definition.
	 * A malformed token degrades to a zero-day (milestone) task instead of
	 * crashing template creation with an uncaught NumberFormatException
	 * (issue #178).
	 */
	static long parseTemplateDurationDays(String token) {
		if (token == null) {
			return 0L;
		}
		try {
			return Long.parseLong(token);
		} catch (NumberFormatException e) {
			logger.log(Level.WARNING, "Ignoring malformed template task duration ''{0}''", token);
			return 0L;
		}
	}
}
