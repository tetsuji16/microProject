/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.geom.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class TimelineHitIndexTest {
	@Test void shapesAndTopmostPaintingDetermineTheOwner() {
		Object a = new Object(), b = new Object();
		var hit = new TimelineHitIndex<Object>();
		hit.record(a, new RoundRectangle2D.Double(1,1,100,20,8,8));
		hit.record(b, new Polygon(new int[] {40,50,40,30},new int[] {1,11,21,11},4));
		hit.record(b, new Rectangle(35,32,60,30));
		assertSame(a,hit.hit(new Point(15,11),x -> true));
		assertSame(b,hit.hit(new Point(40,11),x -> true)); // foremost diamond overlaps the bar
		assertSame(a,hit.hit(new Point(31,2),x -> true)); // outside the diamond but inside the bar
		assertSame(b,hit.hit(new Point(55,42),x -> true)); // callout box or external text
		assertNull(hit.hit(new Point(40,11),x -> x != b)); // stale foreground must not click through
		assertNull(hit.hit(new Point(200,200),x -> true));
	}
	@Test void usesIdentityAndReturnsIndependentSelection() {
		String a = new String("a"), b = new String("a");
		assertEquals(List.of(a),TimelineHitIndex.selection(List.of(b),a,false));
		var both = TimelineHitIndex.selection(List.of(a),b,true);
		assertEquals(2,both.size()); assertSame(a,both.get(0)); assertSame(b,both.get(1));
		var only = TimelineHitIndex.selection(both,a,true);
		assertEquals(1,only.size());assertSame(b,only.getFirst());
		assertTrue(TimelineHitIndex.selection(both,null,false).isEmpty());
		assertEquals(both,TimelineHitIndex.selection(both,null,true));
	}
	@Test void geometryIsFrozenAndPictureIndexIsNotScreenIndex() {
		var screen = new TimelineHitIndex<String>();
		var image = new TimelineHitIndex<String>();
		var shape = new Rectangle(1,1,10,10);
		screen.record("screen",shape);shape.setBounds(80,80,10,10);image.record("picture",shape);
		assertEquals("screen",screen.hit(new Point(5,5),x -> true));
		assertNull(screen.hit(new Point(85,85),x -> true));
		assertEquals("picture",image.hit(new Point(85,85),x -> true));
	}
}
