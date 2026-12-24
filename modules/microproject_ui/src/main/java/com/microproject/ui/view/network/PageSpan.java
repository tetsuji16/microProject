/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import java.util.ArrayList;
import java.util.List;

/** The part of one axis of a drawing, from {@code start} up to {@code end}, that one page or one box takes. */
record PageSpan(int start,int end) {
	/** Space between the frame of a page and its first box, where the drawing has that much. */
	private static final int ROOM=10;

	int length(){
		return end-start;
	}

	boolean contains(PageSpan other){
		return other.start>=start&&other.end<=end;
	}

	/**
	 * Splits a drawing into pages without cutting a box. A page ends between two boxes when there is such a place in
	 * its second half. Otherwise the next page starts at the first box that does not fit, so the two pages overlap and
	 * each box is whole on one of them. A box longer than a page has to be cut.
	 */
	static List<PageSpan> split(int length,int pageLength,List<PageSpan> boxes){
		int page=Math.max(1,pageLength);
		List<PageSpan> fitting=boxes.stream().filter(box->box.length()<=page).toList();
		List<PageSpan> pages=new ArrayList<>();
		int start=0;
		while (start+page<length){
			int end=start+page;
			int limit=start+page/2;
			int gap=gapBefore(end,limit,fitting);
			boolean clean=gap>limit;
			if (clean) gap=Math.max(limit+1,leaveRoom(gap,fitting));
			pages.add(new PageSpan(start,clean?gap:end));
			start=clean?gap:firstCutBox(end,fitting);
		}
		pages.add(new PageSpan(start,Math.max(start,length)));
		return pages;
	}

	/** The last position up to {@code end} that cuts no box, or a position up to {@code limit} when there is none. */
	private static int gapBefore(int end,int limit,List<PageSpan> boxes){
		int position=end;
		while (position>limit){
			int moved=firstCutBox(position,boxes);
			if (moved==position) break;
			position=moved;
		}
		return position;
	}

	/** Moves a page end back, so that the first box of the next page does not touch the frame. */
	private static int leaveRoom(int position,List<PageSpan> boxes){
		int previousEnd=0;
		int nextStart=Integer.MAX_VALUE;
		for (PageSpan box:boxes){
			if (box.end<=position) previousEnd=Math.max(previousEnd,box.end);
			else nextStart=Math.min(nextStart,box.start);
		}
		if (nextStart-position>=ROOM) return position;
		return Math.min(position,Math.max(nextStart-ROOM,(previousEnd+nextStart)/2));
	}

	/** The start of the first box that {@code position} cuts, or {@code position} itself. */
	private static int firstCutBox(int position,List<PageSpan> boxes){
		int first=position;
		for (PageSpan box:boxes)
			if (box.start<position&&position<box.end) first=Math.min(first,box.start);
		return first;
	}
}
