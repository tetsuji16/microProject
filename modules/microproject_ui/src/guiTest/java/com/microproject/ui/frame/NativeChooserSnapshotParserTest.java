/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class NativeChooserSnapshotParserTest {
	private static final long TARGET_PID = 6616;
	private static final String BASE = """
		foreground pid=6616 hwnd=0x100 class=#32770 title=Open bounds=10,10,900,600
		ownedDialog pid=6616 hwnd=0x100 owner=0x80 ownerPid=6616 class=#32770 visible=true enabled=true bounds=10,10,900,600
		cancelControl pid=6616 hwnd=0x102 dialog=0x100 dialogClass=#32770 dialogOwnedByTarget=true dialogVisible=true dialogEnabled=true controlId=2 class=Button visible=true enabled=true bounds=800,550,80,30 dialogBounds=10,10,900,600
		nativeChooserReady=True
		""";

	@Test
	void acceptsForegroundOwnedDialogAndDirectCancelControl() {
		var parsed = RibbonExternalCommandGuiAcceptanceTest.parseNativeCancelControl(BASE, "synthetic", TARGET_PID);
		assertEquals("0x100", parsed.dialogHandle);
	}

	@Test
	void bindsTheForegroundDialogToItsExactDocumentWithinOneProcess() {
		assertEquals("0x100", RibbonExternalCommandGuiAcceptanceTest
			.parseNativeCancelControl(BASE, "second", TARGET_PID, 0x80L).dialogHandle);
		assertThrows(AssertionError.class, () -> RibbonExternalCommandGuiAcceptanceTest
			.parseNativeCancelControl(BASE, "other-document", TARGET_PID, 0x81L));
		assertThrows(AssertionError.class, () -> RibbonExternalCommandGuiAcceptanceTest
			.parseNativeCancelControl(BASE.replace("owner=0x80", "owner=0x0"), "no-handle", TARGET_PID, 0L));
		assertThrows(AssertionError.class, () -> RibbonExternalCommandGuiAcceptanceTest
			.parseNativeCancelControl(BASE.replace("hwnd=0x100 owner=", "hwnd=0x111 owner="), "other-dialog", TARGET_PID, 0x80L));
	}

	@Test
	void acceptsForegroundNativeChildOfOwnedDialog() {
		String snapshot = BASE.replace("hwnd=0x100 class=#32770", "hwnd=0x103 class=Button")
			+ "nativeChild pid=6616 hwnd=0x103 dialog=0x100 controlId=2 class=Button visible=true enabled=true bounds=800,550,80,30\n";
		assertEquals("0x100", RibbonExternalCommandGuiAcceptanceTest
			.parseNativeCancelControl(snapshot, "synthetic-child", TARGET_PID).dialogHandle);
	}

	@Test
	void rejectsDialogThatIsNotTheForegroundWindow() {
		String snapshot = BASE.replace("foreground pid=6616 hwnd=0x100", "foreground pid=6616 hwnd=0x200");
		assertThrows(AssertionError.class,
			() -> RibbonExternalCommandGuiAcceptanceTest.parseNativeCancelControl(snapshot, "behind", TARGET_PID));
	}

	@Test
	void rejectsHiddenDialog() {
		String snapshot = BASE.replace("visible=true enabled=true bounds=10,10,900,600\n", "visible=false enabled=true bounds=10,10,900,600\n");
		assertThrows(AssertionError.class,
			() -> RibbonExternalCommandGuiAcceptanceTest.parseNativeCancelControl(snapshot, "hidden", TARGET_PID));
	}

	@Test
	void rejectsMultipleOwnedDialogsAndInvalidCancelControl() {
		String multiple = BASE + BASE.substring(BASE.indexOf("ownedDialog "));
		assertThrows(AssertionError.class,
			() -> RibbonExternalCommandGuiAcceptanceTest.parseNativeCancelControl(multiple, "multiple", TARGET_PID));
		String invalidControl = BASE.replace("controlId=2 class=Button", "controlId=1 class=Button");
		assertThrows(AssertionError.class,
			() -> RibbonExternalCommandGuiAcceptanceTest.parseNativeCancelControl(invalidControl, "invalid", TARGET_PID));
	}

	private static final String CHOOSER_ONLY = """
		foreground pid=6616 hwnd=0x100 class=#32770 title=SaveAs bounds=10,10,900,600
		ownedDialog pid=6616 hwnd=0x100 owner=0x80 ownerPid=6616 class=#32770 visible=true enabled=true bounds=10,10,900,600
		nativeChooserReady=True
		""";
	private static final String OVERWRITE_PROMPT = """
		foreground pid=6616 hwnd=0x300 class=#32770 title=Confirm bounds=200,200,400,180
		ownedDialog pid=6616 hwnd=0x100 owner=0x80 ownerPid=6616 class=#32770 visible=true enabled=false bounds=10,10,900,600
		ownedDialog pid=6616 hwnd=0x300 owner=0x100 ownerPid=6616 class=#32770 visible=true enabled=true bounds=200,200,400,180
		nativeChild pid=6616 hwnd=0x306 dialog=0x300 controlId=6 class=Button visible=true enabled=true bounds=20,20,30,20
		nativeChild pid=6616 hwnd=0x307 dialog=0x300 controlId=7 class=Button visible=true enabled=true bounds=60,20,30,20
		nativeChooserReady=True
		""";

	@Test
	void findsTheOverwritePromptOnlyWhenItIsTheForegroundDialogOverTheBlockedChooser() {
		assertEquals("0x300", SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(OVERWRITE_PROMPT, TARGET_PID, "0x100"));
		String foregroundChild = OVERWRITE_PROMPT.replace("foreground pid=6616 hwnd=0x300 class=#32770", "foreground pid=6616 hwnd=0x301 class=DirectUIHWND")
			+ "nativeChild pid=6616 hwnd=0x301 dialog=0x300 controlId=0 class=DirectUIHWND visible=true enabled=true bounds=200,200,400,180\n";
		assertEquals("0x300", SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(foregroundChild, TARGET_PID, "0x100"));
	}

	@Test
	void sendsNothingWhileTheChooserItselfIsStillTheForegroundDialog() {
		// The case of #2974: before the prompt opens, a Y would land in the chooser.
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(CHOOSER_ONLY, TARGET_PID, "0x100"));
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(BASE, TARGET_PID, "0x100"));
	}

	@Test
	void sendsNothingWhenThePromptIsNotTheForegroundWindowOrBelongsToAnotherProcess() {
		String behind = OVERWRITE_PROMPT.replace("foreground pid=6616 hwnd=0x300", "foreground pid=6616 hwnd=0x80");
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(behind, TARGET_PID, "0x100"));
		String otherProcess = OVERWRITE_PROMPT.replace("foreground pid=6616 hwnd=0x300", "foreground pid=7000 hwnd=0x300");
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(otherProcess, TARGET_PID, "0x100"));
		String chooserNotBlocked = OVERWRITE_PROMPT.replace("visible=true enabled=false", "visible=true enabled=true");
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(chooserNotBlocked, TARGET_PID, "0x100"));
		String hiddenPrompt = OVERWRITE_PROMPT.replace("hwnd=0x300 owner=0x100 ownerPid=6616 class=#32770 visible=true",
			"hwnd=0x300 owner=0x100 ownerPid=6616 class=#32770 visible=false");
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(hiddenPrompt, TARGET_PID, "0x100"));
	}

	@Test
	void ignoresOtherOwnedModalsAndIncompleteConfirmations() {
		for (String snapshot : java.util.List.of(
			OVERWRITE_PROMPT.replace("hwnd=0x300 owner=0x100", "hwnd=0x300 owner=0x80"),
			OVERWRITE_PROMPT.replace("controlId=7", "controlId=2"),
			OVERWRITE_PROMPT.replace("controlId=6 class=Button visible=true", "controlId=6 class=Button visible=false"),
			OVERWRITE_PROMPT.replace("controlId=7 class=Button visible=true enabled=true", "controlId=7 class=Button visible=true enabled=false"),
			OVERWRITE_PROMPT.replace("hwnd=0x306 dialog=0x300", "hwnd=0x306 dialog=0x400"),
			OVERWRITE_PROMPT.replace("nativeChild pid=6616 hwnd=0x307", "nativeChild pid=7000 hwnd=0x307")))
			assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(snapshot, TARGET_PID, "0x100"));
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(OVERWRITE_PROMPT, TARGET_PID, "0x999"));
	}

	@Test
	void acceptsTheTaskDialogFormOfTheRealConfirmSaveAsPrompt() {
		// Shape of the real prompt in CI run 51359275176: the buttons live inside one DirectUIHWND pane.
		String taskDialog = """
			foreground pid=6616 hwnd=0x300 class=#32770 title=Confirm Save As bounds=321,259,366,140
			ownedDialog pid=6616 hwnd=0x300 owner=0x100 ownerPid=6616 class=#32770 visible=True enabled=True bounds=321,259,366,140
			ownedDialog pid=6616 hwnd=0x100 owner=0x80 ownerPid=6616 class=#32770 visible=True enabled=False bounds=8,21,625,480
			nativeChild pid=6616 hwnd=0x301 dialog=0x300 controlId=0 class=DirectUIHWND visible=True enabled=True bounds=329,290,350,101
			nativeChild pid=6616 hwnd=0x302 dialog=0x300 controlId=0 class=CtrlNotifySink visible=False enabled=True bounds=329,290,0,0
			nativeChooserReady=False
			""";
		assertEquals("0x300", SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(taskDialog, TARGET_PID, "0x100"));
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(
			taskDialog.replace("class=DirectUIHWND visible=True", "class=DirectUIHWND visible=False"), TARGET_PID, "0x100"));
		assertNull(SaveAsOpenDocumentTargetGuiAcceptanceTest.foregroundNativeOverwritePrompt(taskDialog, TARGET_PID, "0x999"));
	}
}
