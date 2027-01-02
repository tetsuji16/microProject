/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.calendar.BaseCalendarChoicesFixture;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.NormalTask;

class AnonymousCalendarTest {
	@RegisterExtension
	final BaseCalendarChoicesFixture choices = new BaseCalendarChoicesFixture();

	@Test void mppDoesNotPublishAnonymousBases() throws Exception {
		var service = CalendarService.getInstance();
		assertNamedChoices();
		var before = service.getBaseCalendars();
		var file = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
		var project = new MspImporter().importProject(file.toString(), (v, l) -> {});
		try {
			project.recalculate();
			assertEquals(55L * 3_600_000, ((NormalTask) project.findByUniqueId(17)).getWork(null));
			assertNamedChoices();
		} finally {
			project.dispose();
		}
		assertNamedChoices();
		assertTrue(service.getBaseCalendars().containsAll(before));
	}

	@Test void anonymousBasesStillInvalidateDerivedCalendars() {
		var service = CalendarService.getInstance();
		var base = WorkingCalendar.getStandardBasedInstance();
		base.setName(null);
		service.add(base);
		var derived = WorkingCalendar.getInstanceBasedOn(base);
		derived.setName(null);
		service.add(derived);
		derived.getConcreteInstance();
		assertFalse(derived.isInvalid());
		base.invalidate();
		assertTrue(derived.isInvalid());
		assertNamedChoices();
		var named = WorkingCalendar.getStandardBasedInstance();
		named.setName("New named base");
		service.add(named);
		assertSame(named, CalendarService.findBaseCalendar(named.getName()));
	}

	private static void assertNamedChoices() {
		for (var calendar : CalendarService.getInstance().getBaseCalendars())
			assertTrue(calendar.getName() != null && !calendar.getName().isBlank());
	}
}
