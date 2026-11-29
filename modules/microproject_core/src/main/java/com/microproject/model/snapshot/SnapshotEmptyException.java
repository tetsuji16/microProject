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
package com.microproject.model.snapshot;
/**
 * Signals that a snapshot was requested where no snapshot data exists.
 *
 * <p>The class is retained for serialized compatibility: {@code ClassRelocations} lists
 * it under its old {@code com.microproject.pm.snapshot} name, so a persisted POD object
 * stream that references it must still resolve. Do not rename the class, move the
 * package, or change {@code serialVersionUID}. Current code reports "no baseline" by
 * returning {@code 0} from {@link BaselineScheduleFields} instead of throwing, so there
 * is no throw site in production code today.
 */
public class SnapshotEmptyException extends Exception {
	private static final long serialVersionUID = -2676510180081824790L;

	/**
	 * Creates an exception without a detail message or cause.
	 */
	public SnapshotEmptyException() {
		super();
	}

	/**
	 * @param arg0 the detail message
	 */
	public SnapshotEmptyException(String arg0) {
		super(arg0);
	}

	/**
	 * @param arg0 the cause
	 */
	public SnapshotEmptyException(Throwable arg0) {
		super(arg0);
	}

	/**
	 * @param arg0 the detail message
	 * @param arg1 the cause
	 */
	public SnapshotEmptyException(String arg0, Throwable arg1) {
		super(arg0, arg1);
	}

}
