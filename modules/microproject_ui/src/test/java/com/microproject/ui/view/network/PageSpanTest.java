/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** Issue #3111: a page of a network or WBS print ends between two boxes. */
class PageSpanTest {

	@Test
	void pageEndsBeforeTheBoxThatDoesNotFit() {
		assertEquals(List.of(new PageSpan(0, 85), new PageSpan(85, 175), new PageSpan(175, 200)),
				PageSpan.split(200, 100, List.of(new PageSpan(10, 80), new PageSpan(90, 170), new PageSpan(180, 195))));
	}

	@Test
	void pagesOverlapWhenAParentCoversEveryGap() {
		List<PageSpan> boxes = List.of(new PageSpan(0, 60), new PageSpan(70, 130), new PageSpan(35, 95));
		assertEquals(List.of(new PageSpan(0, 100), new PageSpan(70, 135)), PageSpan.split(135, 100, boxes));
	}

	@Test
	void boxLongerThanAPageIsCutAtThePageEnd() {
		assertEquals(List.of(new PageSpan(0, 100), new PageSpan(100, 200), new PageSpan(200, 250)),
				PageSpan.split(250, 100, List.of(new PageSpan(5, 245))));
	}

	@Test
	void drawingThatFitsHasOnePage() {
		assertEquals(List.of(new PageSpan(0, 100)), PageSpan.split(100, 100, List.of(new PageSpan(10, 90))));
	}

	@Test
	void everyBoxIsWholeOnSomePage() {
		Random random = new Random(3111);
		for (int run = 0; run < 500; run++) {
			List<PageSpan> boxes = new ArrayList<>();
			for (int index = 0; index < 40; index++) {
				int start = random.nextInt(900);
				boxes.add(new PageSpan(start, start + 1 + random.nextInt(100)));
			}
			List<PageSpan> pages = PageSpan.split(1000, 100, boxes);
			for (PageSpan box : boxes)
				assertTrue(pages.stream().anyMatch(page -> page.contains(box)), () -> box + " is cut by " + pages);
			assertTrue(pages.stream().allMatch(page -> page.length() <= 100), pages::toString);
		}
	}
}
