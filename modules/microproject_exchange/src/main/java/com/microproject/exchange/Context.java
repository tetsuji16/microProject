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
package com.microproject.exchange;

import org.mpxj.ProjectCalendar;

/**
 * Per-import flags for the MPX and MSPDI converters.
 *
 * <p>The flags mirror format capabilities rather than application settings: a flag is set
 * when the file being read or written has that capability, and the converters branch on it.
 * The fields are package-private because only the converters in this package read them, and
 * the getter/setter pairs keep the boolean defaults explicit at the call site.</p>
 *
 * <p>Default values are part of the import behavior, so a flag that is not explicitly set by
 * a converter keeps the "off" value described here.</p>
 */
public class Context {
	/** {@code true} when the source is an MSPDI (XML) document rather than MPX. */
	private boolean xml = false;

	/** Calendar MPX uses when a resource or task does not carry one. */
	ProjectCalendar defaultMPXCalendar = null;

	/** {@code true} when the source stores dates without a time zone. */
	boolean datesWithoutTimeZone = false;

	/** {@code true} to ignore fields the destination format cannot represent. */
	boolean skipExtraFields = false;

	/** {@code true} when assignment delays must not be written. */
	boolean noAssignmentDelays = false;

	/** {@code true} for Mariner-era files with their extended field layout. */
	boolean mariner = false;

	/** {@code true} when imported dates must not be recalculated. */
	boolean datesPinned = false;

	/** {@code true} when durations are fixed rather than driven by the task type. */
	boolean useFixedDuration = false;

	/** {@code true} when actual values are protected from leveling and recalculation. */
	boolean actualsProtected = false;

	/** {@code true} once the "actuals were not imported" warning has been shown. */
	boolean showedActualWarning = false;

	public Context() {
	}

	public final boolean isXml() {
		return xml;
	}

	public final void setXml(boolean xml) {
		this.xml = xml;
	}

	public final ProjectCalendar getDefaultMPXCalendar() {
		return defaultMPXCalendar;
	}

	public final void setDefaultMPXCalendar(ProjectCalendar defaultMPXCalendar) {
		this.defaultMPXCalendar = defaultMPXCalendar;
	}

	public boolean isDatesWithoutTimeZone() {
		return datesWithoutTimeZone;
	}

	public void setDatesWithoutTimeZone(boolean datesWithoutTimeZone) {
		this.datesWithoutTimeZone = datesWithoutTimeZone;
	}

	public boolean isSkipExtraFields() {
		return skipExtraFields;
	}

	public void setSkipExtraFields(boolean skipExtraFields) {
		this.skipExtraFields = skipExtraFields;
	}

	public boolean isNoAssignmentDelays() {
		return noAssignmentDelays;
	}

	public void setNoAssignmentDelays(boolean noAssignmentDelays) {
		this.noAssignmentDelays = noAssignmentDelays;
	}

	public boolean isMariner() {
		return mariner;
	}

	public void setMariner(boolean mariner) {
		this.mariner = mariner;
	}

	public boolean isUseFixedDuration() {
		return useFixedDuration;
	}

	public void setUseFixedDuration(boolean useFixedDuration) {
		this.useFixedDuration = useFixedDuration;
	}

	public boolean isDatesPinned() {
		return datesPinned;
	}

	public void setDatesPinned(boolean datesPinned) {
		this.datesPinned = datesPinned;
	}

	public boolean isActualsProtected() {
		return actualsProtected;
	}

	public void setActualsProtected(boolean actualsProtected) {
		this.actualsProtected = actualsProtected;
	}

	public boolean isShowedActualWarning() {
		return showedActualWarning;
	}

	public void setShowedActualWarning(boolean showedActualWarning) {
		this.showedActualWarning = showedActualWarning;
	}
}
