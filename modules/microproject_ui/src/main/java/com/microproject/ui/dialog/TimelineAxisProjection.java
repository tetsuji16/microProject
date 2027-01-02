/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import com.microproject.model.task.Task;
import java.util.List;

/** One consistent axis for Timeline layout, painting, copied output and input geometry. */
final class TimelineAxisProjection {
	private TimelineAxisProjection() { }
	record Axis(long start,long finish) {
		Axis { if(finish<=start) throw new IllegalArgumentException("empty axis"); }
		long[] bounds(){return new long[]{start,finish};}
		int position(long date,int left,int right) {
			double fraction=((double)date-start)/((double)finish-start);
			return left+(int)Math.round(Math.max(-1000D,Math.min(fraction*(right-left),right-left+1000D)));
		}
		boolean intersects(Task task) {
			return task.isMilestone() ? task.getStart()>=start && task.getStart()<=finish
				: task.getStart()<finish && task.getEnd()>start;
		}
		int leftOf(Task task,int left,int right) {
			int x=position(Math.max(start,Math.min(finish,task.getStart())),left,right);
			return task.isMilestone()?x:Math.min(right-Math.min(8,right-left),x);
		}
		int rightOf(Task task,int x,int left,int right) {
			return Math.min(right,Math.max(x+Math.min(8,right-left),position(Math.max(start,Math.min(finish,task.getEnd())),left,right)));
		}
		int progressWidth(Task task,int x1,int x2,int left,int right) {
			double fraction=Math.max(0D,Math.min(1D,task.getPercentComplete()));
			if (fraction<=0) return 0;
			// Preserve the legacy proportional visual within a fully visible short bar.
			if (task.getStart()>=start && task.getEnd()<=finish)
				return Math.min(x2-x1,Math.max(2,(int)Math.round((x2-x1)*fraction)));
			double completed=task.getStart()+((double)task.getEnd()-task.getStart())*fraction;
			int end=position(Math.round(Math.max(start,Math.min(finish,completed))),left,right);
			return Math.max(0,Math.min(x2-x1,end-x1));
		}
	}
	static Axis axis(TimelineViewSettings settings,int bar,List<Task> tasks,long projectStart,long projectFinish) {
		var range=settings.barRangeOverride(bar);
		if (range==null && settings.hasDateRange()) return new Axis(settings.getRangeStart(),settings.getRangeEnd());
		if (range!=null && range.fixed()) return new Axis(range.start(),range.finish());
		List<Task> visible=range==null?tasks:tasks.stream().filter(task -> settings.barOf(task.getUniqueId())==bar).toList();
		long min=visible.stream().mapToLong(Task::getStart).min().orElse(projectStart);
		long max=visible.stream().mapToLong(Task::getEnd).max().orElse(projectFinish);
		if(max<=min) {
			if (min==Long.MAX_VALUE) min--;
			max=min+1L;
		}
		return new Axis(min,max);
	}
}
