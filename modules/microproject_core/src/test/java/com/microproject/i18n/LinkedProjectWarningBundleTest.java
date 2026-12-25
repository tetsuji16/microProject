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
package com.microproject.i18n;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;

import com.microproject.collaboration.ProjectMergeService;

class LinkedProjectWarningBundleTest {
	private static final ResourceBundle.Control EXACT =
		ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT);
	private static final ResourceBundle ENGLISH =
		ResourceBundle.getBundle("com.microproject.i18n.client", Locale.ROOT, EXACT);
	private static final ResourceBundle JAPANESE =
		ResourceBundle.getBundle("com.microproject.i18n.client", Locale.JAPANESE, EXACT);

	@Test
	void linkedProjectAndCollaborationWarningsExistInBothLanguages() {
		for (String key : new String[] {
				"Message.linkedNoFileToRefresh",
				"Message.linkedRefreshFailed",
				"Message.linkedNoFileToSave",
				"Message.linkedSaveNeedsMpo",
				"Message.linkedSaveFailed",
				"Message.linkedReloadFailed",
				"Message.linkedReplaceFailed",
				"Message.linkedUnsaved",
				"Message.linkedUnsavedTitle",
				"Message.linkedUnsavedSave",
				"Message.linkedUnsavedDiscard",
				"Message.replacementPathInvalid",
				"Message.replacementFileMissing",
				"Message.replacementAlreadyReferenced",
				"Message.externalRefreshFailed",
				"Message.resourcePoolSaveFirst",
				"Message.failureDetails",
				"Message.externalLoadReason.NOT_FOUND",
				"Message.externalLoadReason.ACCESS_DENIED",
				"Message.externalLoadReason.TRANSIENT_FAILURE",
				"Message.externalLoadReason.INVALID_FILE",
				"Message.projectAccessDenied",
				"Message.projectNotFound",
				"Message.projectInvalid",
				"Message.selectedProjectAccessDenied",
				"Message.selectedProjectNotFound",
				"Message.selectedProjectInvalid",
				"Message.projectsUnchanged",
				"Message.linkedOpenAccessDenied",
				"Message.linkedOpenMissing",
				"Message.linkedOpenInvalid",
				"Message.linkedReferenceKept",
				"Message.circularSubproject",
				"Message.circularSubprojectChain",
				"Message.externallyUpdated",
				"Collaboration.AnotherUser",
				"Collaboration.TaskLockedBy",
				"Collaboration.TaskNotChangedLocked",
				"Collaboration.LockBusy",
				"Collaboration.LockOperationInProgress",
				"Collaboration.LockOperationChanged",
				"Collaboration.MetadataBusy",
				"Collaboration.SessionClosing",
				"Message.projectWindowsButton",
				"Message.projectWindowsTooltip",
				"Message.fitToHeightAutomatic",
		}) {
			assertTrue(ENGLISH.containsKey(key), key);
			assertTrue(JAPANESE.containsKey(key), key);
			assertNotEquals(ENGLISH.getString(key), JAPANESE.getString(key), key);
		}
	}

	@Test
	void loadFailureReasonsNeverShowTheStatusName() {
		for (ProjectMergeService.LoadStatus status : ProjectMergeService.LoadStatus.values()) {
			if (status == ProjectMergeService.LoadStatus.SUCCESS) continue;
			String key = "Message.externalLoadReason." + status.name();
			for (ResourceBundle bundle : new ResourceBundle[] {ENGLISH, JAPANESE}) {
				assertTrue(bundle.containsKey(key), key);
				assertFalse(bundle.getString(key).contains(status.name()), key);
			}
		}
	}
}
