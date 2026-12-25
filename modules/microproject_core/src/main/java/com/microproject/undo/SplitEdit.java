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
package com.microproject.undo;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.model.task.NormalTask;
import com.microproject.schedule.Schedule;
import com.microproject.schedule.ScheduleService;

/**
 *
 */
public class SplitEdit extends AbstractUndoableEdit{
	private static final long serialVersionUID = -3121923762671762185L;

	protected Schedule schedule;
	protected long from,to;
	protected Object source,detailBackup;
	private boolean restoreResolvedSource;
	
	/**
	 * @param interval
	 * @param oldInterval
	 * @param source
	 */
	public SplitEdit(Schedule schedule, Object detailBackup, long from, long to,
			Object source) {
		this(schedule, detailBackup, from, to, source, false);
	}

	public SplitEdit(Schedule schedule, Object detailBackup, long from, long to,
			Object source, boolean restoreResolvedSource) {
		super();
		this.restoreResolvedSource = restoreResolvedSource;
		this.schedule=schedule;
		this.from=from;
		this.to=to;
		this.source = source;
		this.detailBackup=detailBackup;
	}
	public boolean canRedo() {
		return super.canRedo();
	}
	public boolean canUndo() {
		return super.canUndo();
	}
	public String getPresentationName() {
		return UndoEditPresentationName.forSchedule("Split", schedule);
	}
	public void redo() throws CannotRedoException {
		super.redo();
		ScheduleService.getInstance().split(this, schedule, from, to, null);
	}
	public void undo() throws CannotUndoException {
		super.undo();
		if (restoreResolvedSource && schedule instanceof NormalTask task)
			task.restoreResolvedIntervalDetail(this, detailBackup);
		else
			schedule.restoreDetail(this,detailBackup,false);
	}
}
