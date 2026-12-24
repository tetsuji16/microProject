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
package com.microproject.model;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.print.PageFormat;

import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.standard.MediaPrintableArea;
import javax.print.attribute.standard.MediaSizeName;
import javax.print.attribute.standard.OrientationRequested;

import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.timesheet.TimesheetHelper;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.model.dependency.DependencyType;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.session.FileHelper;
import com.microproject.session.LocalSession;

/** Pins the value each discriminator maps to, including the fallback (#952). */
class SwitchMappingContractTest {
	@Test
	void timesheetStatusMapsToStyleAndName() {
		assertEquals("timesheetEntered", TimesheetHelper.getTimesheetStatusStyle(TimesheetStatus.Kind.ENTERED));
		assertEquals("timesheetMixed", TimesheetHelper.getTimesheetStatusStyle(TimesheetStatus.Kind.MIXED));
		assertEquals("timesheetNoData", TimesheetHelper.getTimesheetStatusStyle(TimesheetStatus.Kind.SAVED));
		assertEquals("timesheetNoData", TimesheetHelper.getTimesheetStatusStyle(null));
		assertEquals(Messages.getString("TimesheetHelper.Saved"), TimesheetHelper.getStatusName(TimesheetStatus.Kind.SAVED));
		assertEquals(Messages.getString("TimesheetHelper.Rejected"), TimesheetHelper.getStatusName(TimesheetStatus.Kind.REJECTED));
		assertEquals(Messages.getString("TimesheetHelper.New"), TimesheetHelper.getStatusName(null));
	}

	@Test
	void summaryTypeNamesSumCountAndAverageOnly() {
		assertEquals("sum", summaryType("Sum"));
		assertEquals("count", summaryType("CountAll"));
		assertEquals("average", summaryType("Average"));
		assertNull(new Field().getSummaryType());
	}

	private static String summaryType(String configured) {
		Field field = new Field();
		field.setSummary(configured);
		return field.getSummaryType();
	}

	@Test
	void dependencyKindsHaveLongNamesAndNullIsRejected() {
		for (DependencyType.Kind kind : DependencyType.Kind.values())
			assertEquals(Messages.getString("DependencyType.long" + kind.name()), DependencyType.toLongString(kind));
		assertThrows(NullPointerException.class, () -> DependencyType.toLongString((DependencyType.Kind) null));
	}

	@Test
	void pageOrientationRotatesMarginsAndPrintAttributes() {
		ExtendedPageFormat format = new ExtendedPageFormat(MediaSizeName.ISO_A4,
				new MediaPrintableArea(1, 2, 200, 290, MediaPrintableArea.MM));
		double[] plain = format.getMargins(false);
		int[] orientations = { PageFormat.PORTRAIT, PageFormat.LANDSCAPE, PageFormat.REVERSE_LANDSCAPE };
		double[][] margins = { plain, { plain[3], plain[2], plain[0], plain[1] }, { plain[2], plain[3], plain[1], plain[0] } };
		OrientationRequested[] requested = { OrientationRequested.PORTRAIT, OrientationRequested.LANDSCAPE,
				OrientationRequested.REVERSE_LANDSCAPE };
		for (int i = 0; i < orientations.length; i++) {
			format.setOrientation(orientations[i]);
			assertArrayEquals(margins[i], format.getMargins(true));
			HashPrintRequestAttributeSet attributes = new HashPrintRequestAttributeSet();
			format.addAttributes(attributes);
			assertEquals(requested[i], attributes.get(OrientationRequested.class));
		}
	}

	@Test
	void fileTypesMapToExtensionAndImporter() {
		assertEquals(FileHelper.POD_FILE_EXTENSION, FileHelper.getFileExtension(FileHelper.POD_FILE_TYPE));
		assertEquals(FileHelper.MPO_FILE_EXTENSION, FileHelper.getFileExtension(FileHelper.MPO_FILE_TYPE));
		assertEquals("xml", FileHelper.getFileExtension(FileHelper.MSP_FILE_TYPE));
		assertEquals(FileHelper.DEFAULT_FILE_EXTENSION, FileHelper.getFileExtension(-1));
		assertEquals(LocalSession.LOCAL_PROJECT_IMPORTER, LocalSession.getImporter(FileHelper.POD_FILE_TYPE));
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, LocalSession.getImporter(FileHelper.MPO_FILE_TYPE));
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, LocalSession.getImporter(FileHelper.MSP_FILE_TYPE));
		assertNull(LocalSession.getImporter(-1));
	}
}
