/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.formdev.flatlaf.util.SystemFileChooser;
import com.microproject.ui.ribbon.RibbonCustomization;
import com.microproject.ui.ribbon.RibbonCustomization.CustomGroup;
import com.microproject.ui.ribbon.RibbonCustomization.CustomTab;
import com.microproject.ui.ribbon.RibbonCustomizationFile;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;

class CustomizationTransferTest {
	private final CustomizationTransfer.FileChoice previousChoice = CustomizationTransfer.fileChoice;
	private final java.util.function.BiConsumer<java.awt.Component, String> previousRefusal = CustomizationTransfer.importRefusal;

	private final java.util.function.BiPredicate<java.awt.Component, String> previousConfirmation =
		CustomizationTransfer.overwriteConfirmation;

	private final java.util.function.Supplier<SystemFileChooser> previousFactory = CustomizationTransfer.chooserFactory;

	@TempDir
	Path directory;

	@AfterEach
	void restoreSeams() {
		CustomizationTransfer.fileChoice = previousChoice;
		CustomizationTransfer.importRefusal = previousRefusal;
		CustomizationTransfer.overwriteConfirmation = previousConfirmation;
		CustomizationTransfer.chooserFactory = previousFactory;
	}

	@Test
	void exportAndImportUseTheSystemFileChooserWithTitleFilterAndSuggestedName() {
		FakeChooser export = new FakeChooser(null);
		CustomizationTransfer.chooserFactory = () -> export;
		assertNull(CustomizationTransfer.fileChoice.choose(null, true));
		assertChooser(export, "ribbonTransfer.export.title");
		assertEquals(UsabilityStrings.text("ribbonTransfer.export.fileName") + ".mpui", export.suggested.getName());

		FakeChooser open = new FakeChooser(null);
		CustomizationTransfer.chooserFactory = () -> open;
		assertNull(CustomizationTransfer.fileChoice.choose(null, false));
		assertChooser(open, "ribbonTransfer.import.title");
		assertNull(open.suggested);
	}

	@Test
	void anExistingSelectionThatNeedsNoExtensionIsReturnedWithoutAnAppPrompt() throws Exception {
		Path file = Files.writeString(directory.resolve("shared.MPUI"), "old");
		List<String> prompts = recordPrompts(false);
		CustomizationTransfer.chooserFactory = () -> new FakeChooser(file.toFile());

		assertEquals(file, CustomizationTransfer.fileChoice.choose(null, true));
		assertEquals(List.of(), prompts);
	}

	@Test
	void anAddedExtensionThatHitsAnExistingFileIsConfirmedOnceAndCancelKeepsItsContent() throws Exception {
		Path existing = Files.writeString(directory.resolve("shared.mpui"), "old");
		List<String> prompts = recordPrompts(false);
		CustomizationTransfer.chooserFactory = () -> new FakeChooser(directory.resolve("shared").toFile());

		new CustomizationTransfer(RibbonCustomization::none, List::of, (customization, commands) -> {}).exportTo(null);

		assertEquals(1, prompts.size());
		assertEquals("old", Files.readString(existing));
	}

	@Test
	void anAddedExtensionThatHitsAnExistingFileReplacesItWhenConfirmed() throws Exception {
		Path existing = Files.writeString(directory.resolve("shared.mpui"), "old");
		List<String> prompts = recordPrompts(true);
		CustomizationTransfer.chooserFactory = () -> new FakeChooser(directory.resolve("shared").toFile());

		new CustomizationTransfer(RibbonCustomization::none, List::of, (customization, commands) -> {}).exportTo(null);

		assertEquals(1, prompts.size());
		assertEquals(RibbonCustomization.none(), RibbonCustomizationFile.read(existing).customization());
	}

	private static List<String> recordPrompts(boolean answer) {
		List<String> prompts = new ArrayList<>();
		CustomizationTransfer.overwriteConfirmation = (parent, message) -> {
			prompts.add(message);
			return answer;
		};
		return prompts;
	}

	private static void assertChooser(FakeChooser chooser, String titleKey) {
		assertEquals(UsabilityStrings.text(titleKey), chooser.getDialogTitle());
		assertFalse(chooser.isAcceptAllFileFilterUsed());
		SystemFileChooser.FileNameExtensionFilter filter =
			(SystemFileChooser.FileNameExtensionFilter) chooser.getFileFilter();
		assertEquals(UsabilityStrings.text("ribbonTransfer.filter"), filter.getDescription());
		assertArrayEquals(new String[] { "mpui" }, filter.getExtensions());
	}

	/** Answers without opening a window; a {@code null} selection is a cancelled dialog. */
	private static final class FakeChooser extends SystemFileChooser {
		private final File selection;
		private File suggested;

		FakeChooser(File selection) {
			this.selection = selection;
		}

		@Override public int showOpenDialog(java.awt.Component parent) { return show(); }
		@Override public int showSaveDialog(java.awt.Component parent) { return show(); }

		private int show() {
			suggested = super.getSelectedFile();
			return selection == null ? CANCEL_OPTION : APPROVE_OPTION;
		}

		@Override public File getSelectedFile() {
			return selection;
		}
	}

	@Test
	void anExistingFileChosenWithoutChangingItsExtensionIsNotConfirmedAgain() throws Exception {
		Path file = Files.writeString(directory.resolve("shared.mpui"), "old");
		List<String> prompts = new ArrayList<>();
		CustomizationTransfer.fileChoice = (parent, forSave) -> file;
		CustomizationTransfer.overwriteConfirmation = (parent, message) -> {
			prompts.add(message);
			return false;
		};

		new CustomizationTransfer(RibbonCustomization::none, List::of, (customization, commands) -> {}).exportTo(null);

		assertEquals(List.of(), prompts, "the file chooser has already asked");
		assertEquals(RibbonCustomization.none(), RibbonCustomizationFile.read(file).customization());
	}

	@Test
	void anImportThatApplyCouldNotStoreIsRefusedAndLeavesTheDraftsUnchanged() throws Exception {
		List<CustomTab> tabs = new ArrayList<>();
		for (int i = 0; i < 300; i++) {
			tabs.add(new CustomTab("tab-" + i, "A fairly long custom tab name number " + i,
				List.of(new CustomGroup("group-" + i, "Group " + i, List.of("RibbonFind")))));
		}
		RibbonCustomization oversized = new RibbonCustomization(List.of(), Set.of(), tabs, Map.of());
		assertFalse(RibbonDisplayPreferences.isStorable(oversized), "the fixture must exceed the storage limit");
		Path file = directory.resolve("big.mpui");
		RibbonCustomizationFile.write(file, oversized, List.of("RibbonFind"));

		List<String> refusals = new ArrayList<>();
		List<RibbonCustomization> replaced = new ArrayList<>();
		CustomizationTransfer.fileChoice = (parent, forSave) -> file;
		CustomizationTransfer.importRefusal = (parent, message) -> refusals.add(message);
		CustomizationTransfer transfer = new CustomizationTransfer(RibbonCustomization::none, List::of,
			(customization, commands) -> replaced.add(customization));

		transfer.importFrom(null);

		assertEquals(List.of(UsabilityStrings.text("ribbonCustomize.tooLarge")), refusals);
		assertEquals(List.of(), replaced, "neither draft may be replaced");
	}
}
