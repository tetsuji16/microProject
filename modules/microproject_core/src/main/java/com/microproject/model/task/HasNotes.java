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
/**
 * Contract for objects with a free-text notes field.
 *
 * <p>{@code notes} is {@code Field.notes}, declared with {@code memo="true"} in
 * {@code configuration.xml}: multi-line plain text with no formatting, stored as given.
 * A new task and a new project start with the empty string, and the setters store
 * {@code null} unchanged, so consumers must tolerate {@code null} and compare with
 * {@code Objects.equals}.
 *
 * <p>For tasks, notes are persisted in MPO and copied by task collaboration merges; this
 * is model state, not a transient UI buffer. Notes are not part of {@code TaskSnapshot},
 * so saving a baseline does not copy or restore task notes. Other implementations own
 * their persistence and merge behavior.
 */
public interface HasNotes {
	/**
	 * @return the stored notes text, empty when never set, possibly {@code null}
	 */
	public String getNotes();

	/**
	 * @param notes the notes text to store; {@code null} is stored unchanged
	 */
	public void setNotes(String notes);
}
