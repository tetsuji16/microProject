/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;

import org.junit.jupiter.api.Test;

class MpoFormatVersionTest {
	@Test
	void currentReaderAcceptsLegacyAndCurrentAdditiveMinorVersions() throws Exception {
		assertTrue(MpoFormatVersion.parse("1.0").isReadableBy(MpoFormatVersion.CURRENT));
		assertTrue(MpoFormatVersion.parse("1.99").isReadableBy(MpoFormatVersion.CURRENT));
		assertTrue(MpoFormatVersion.parse("2.0").isReadableBy(MpoFormatVersion.CURRENT));
		assertTrue(MpoFormatVersion.parse("2.99").isReadableBy(MpoFormatVersion.CURRENT));
		assertFalse(MpoFormatVersion.parse("3.0").isReadableBy(MpoFormatVersion.CURRENT));
		assertFalse(MpoFormatVersion.parse("2.0").isReadableBy(MpoFormatVersion.parse("1.0")));
	}

	@Test
	void legacyReaderRejectsManualProfileAndNewReaderKeepsOlderGenerations() throws Exception {
		assertFalse(MpoFormatVersion.parse("4.0").isReadableBy(MpoFormatVersion.CURRENT));
		assertFalse(MpoFormatVersion.parse("4.0").isReadableBy(MpoFormatVersion.HISTORICAL_FLAT));
		for (String earlier : java.util.List.of("1.0", "2.0", "3.0", "4.0"))
			assertTrue(MpoFormatVersion.parse(earlier).isReadableBy(MpoFormatVersion.MANUAL_ACTUAL_COSTS));
		assertFalse(MpoFormatVersion.parse("5.0").isReadableBy(MpoFormatVersion.MANUAL_ACTUAL_COSTS));
	}

	@Test
	void markerTracksModeAndHistoricalSidecarWithoutChangingOrdinaryArchives() throws Exception {
		var entries = new java.util.LinkedHashMap<String, byte[]>();
		byte[] manual = "<Project xmlns=\"http://schemas.microsoft.com/project\"><EditableActualCosts>1</EditableActualCosts></Project>"
			.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		byte[] automatic = "<Project xmlns=\"http://schemas.microsoft.com/project\"><EditableActualCosts>0</EditableActualCosts></Project>"
			.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		MpoFormatVersion.protectManualCosts(entries, automatic, java.util.List.of());
		org.junit.jupiter.api.Assertions.assertEquals("2.0", MpoFormatVersion.forArchive(entries).toString());
		entries.put(MpoFileImporter.HISTORICAL_FLAT_ENTRY, new byte[0]);
		org.junit.jupiter.api.Assertions.assertEquals("3.0", MpoFormatVersion.forArchive(entries).toString());
		MpoFormatVersion.protectManualCosts(entries, manual, java.util.List.of());
		org.junit.jupiter.api.Assertions.assertEquals("4.0", MpoFormatVersion.forArchive(entries).toString());
		MpoFormatVersion.validateManualMarker("4.0", entries);
		assertThrows(IOException.class, () -> MpoFormatVersion.validateManualMarker("3.0", entries));
		assertTrue(entries.containsKey(MpoFileImporter.HISTORICAL_FLAT_ENTRY));
		entries.put(MpoFormatVersion.MANUAL_COST_ENTRY, new byte[] { 1 });
		assertThrows(IOException.class, () -> MpoFormatVersion.validateManualMarker("4.0", entries));
		MpoFormatVersion.protectManualCosts(entries, automatic, java.util.List.of());
		org.junit.jupiter.api.Assertions.assertEquals("3.0", MpoFormatVersion.forArchive(entries).toString());
		assertFalse(entries.containsKey(MpoFormatVersion.MANUAL_COST_ENTRY));
		assertThrows(IOException.class, () -> MpoFormatVersion.validateManualMarker("4.0", entries));
	}

	@Test
	void streamingManualModeUsesOnlyTheProjectHeaderAndRejectsDuplicateValues() throws Exception {
		String opening = "<Project xmlns=\"http://schemas.microsoft.com/project\">";
		String closing = "</Project>";
		java.util.function.Function<String, byte[]> xml = body -> (opening + body + closing)
			.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		assertFalse(MpoFormatVersion.manualMode(xml.apply("<Tasks><Task><EditableActualCosts>1</EditableActualCosts></Task></Tasks>")));
		assertTrue(MpoFormatVersion.manualMode(xml.apply("<EditableActualCosts>true</EditableActualCosts>")));
		assertFalse(MpoFormatVersion.manualMode(xml.apply("<EditableActualCosts>false</EditableActualCosts>")));
		assertThrows(IOException.class, () -> MpoFormatVersion.manualMode(xml.apply(
			"<EditableActualCosts>0</EditableActualCosts><EditableActualCosts>1</EditableActualCosts>")));
		assertThrows(IOException.class, () -> MpoFormatVersion.manualMode(xml.apply("<EditableActualCosts>other</EditableActualCosts>")));
	}

	@Test
	void malformedVersionsCannotSilentlyChangeCompatibility() {
		assertThrows(IOException.class, () -> MpoFormatVersion.parse("1"));
		assertThrows(IOException.class, () -> MpoFormatVersion.parse("1.-1"));
	}
}
