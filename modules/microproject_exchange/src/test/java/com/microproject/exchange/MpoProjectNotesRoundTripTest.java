/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

import com.microproject.configuration.Configuration;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class MpoProjectNotesRoundTripTest {
	private static final String PROJECT_NOTE = "工程全体: A & B <確認>\n次回の判断は金曜日。";
	private static final String TASK_NOTE = "タスクだけのメモ";
	private static final String REVISED_NOTE = "追記ではなく差替え。\n第2版";
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;

	private Project create() throws Exception {
		var undo = new DataFactoryUndoController();
		Project p = Project.createProject(ResourcePool.createRourcePool("Notes", undo), undo);
		p.initialize(false, false);
		p.setLocal(true);
		p.setName("Project notes test");
		var task = p.createScriptedTask();
		task.setName("Only task");
		opened.open(p);
		editNotes(task, TASK_NOTE);
		return p;
	}

	// This is the field bound by the Notes tab in Project Information, not a task edit.
	private static void editNotes(Object owner, String value) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				Configuration.getFieldFromId("Field.notes").setValue(owner, MpoProjectNotesRoundTripTest.class, value, null);
			} catch (com.microproject.field.FieldParseException e) {
				throw new AssertionError(e);
			}
		});
	}

	private static MpoFileImporter write(Project p, Path file) throws Exception {
		var w = new MpoFileImporter();
		w.setProject(p);
		w.setFileName(file.toString());
		w.exportFile();
		assertNotNull(w.getCommittedNativeArchive());
		return w;
	}

	private static void save(Project p, Path file) throws Exception {
		assertTrue(write(p, file).markSavedAfterConfirmation(p));
	}

	private Project open(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}

	private static String projectNotes(Project p) {
		return Objects.toString(p.getNotes(), "");
	}

	private static String taskNotes(Project p) {
		return p.getTaskOutlineIterator().next().getNotes();
	}

	@Test void twoRealArchivesRetainDistinctMultilineProjectAndTaskNotes() throws Exception {
		Project source = create();
		editNotes(source, PROJECT_NOTE);
		assertEquals(PROJECT_NOTE, projectNotes(source));
		Path first = dir.resolve("first.mpo"), copy = dir.resolve("copy.mpo");
		save(source, first);
		byte[] original = Files.readAllBytes(first);
		Project once = open(first);
		save(once, copy);
		Project twice = open(copy);
		assertAll(() -> assertEquals(PROJECT_NOTE, projectNotes(once)),
			() -> assertEquals(PROJECT_NOTE, projectNotes(twice)),
			() -> assertEquals(TASK_NOTE, taskNotes(once)),
			() -> assertEquals(TASK_NOTE, taskNotes(twice)),
			() -> assertArrayEquals(original, Files.readAllBytes(first)));
	}

	@Test void replacingThenClearingOnTheSamePathDoesNotReviveOldText() throws Exception {
		Project source = create();
		editNotes(source, PROJECT_NOTE);
		Path file = dir.resolve("ordinary.mpo");
		save(source, file);
		Project replace = open(file);
		String prior = projectNotes(replace);
		editNotes(replace, REVISED_NOTE);
		save(replace, file);
		Project clear = open(file);
		String revised = projectNotes(clear);
		editNotes(clear, "");
		save(clear, file);
		Project reloaded = open(file);
		assertAll(() -> assertEquals(PROJECT_NOTE, prior),
			() -> assertEquals(REVISED_NOTE, revised),
			() -> assertEquals("", projectNotes(reloaded)),
			() -> assertEquals(TASK_NOTE, taskNotes(reloaded)));
	}

	@Test void unchangedHistoricalArchiveWithNoProjectNoteOpensEmptyWithoutWriting() throws Exception {
		// Released specimen predating this feature; only read its working copy.
		Path sample = Path.of("testdata", "mpo", "v024-1265-previous-writer.mpo");
		Path original = Files.copy(sample, dir.resolve("legacy.mpo"));
		byte[] before = Files.readAllBytes(original);
		var modified = Files.getLastModifiedTime(original);
		Project p = open(original);
		assertEquals("", projectNotes(p));
		assertArrayEquals(before, Files.readAllBytes(original));
		assertEquals(modified, Files.getLastModifiedTime(original));
	}

	@Test void freshTaskNotesOnlyProjectRemainsUnchangedAfterSaveAndReload() throws Exception {
		Project p = create();
		Path file = dir.resolve("empty.mpo");
		save(p, file);
		Project loaded = open(file);
		assertEquals("", projectNotes(loaded));
		assertEquals(TASK_NOTE, taskNotes(loaded));
	}

	@Test void standaloneMspdiIsUnchangedWhenOnlyTheProjectNoteChanges() throws Exception {
		Project p = create();
		p.recalculate(); // settle the initial task dates before taking an XML control
		Document before = externalXml(p);
		editNotes(p, PROJECT_NOTE);
		Document after = externalXml(p);
		assertTrue(before.getDocumentElement().isEqualNode(after.getDocumentElement()),
			"native project notes must not change the external MSPDI projection");
		var notes = after.getElementsByTagNameNS("*", "Notes");
		assertEquals(1, notes.getLength());
		assertEquals("Task", notes.item(0).getParentNode().getLocalName());
		assertEquals(TASK_NOTE, notes.item(0).getTextContent());
	}

	private static Document externalXml(Project p) throws Exception {
		var writer = new MicrosoftImporter();
		writer.setFileName("standalone.xml");
		var bytes = new ByteArrayOutputStream();
		assertTrue(writer.saveProject(p, bytes));
		var factory = MpoFileImporter.secureDocumentBuilderFactory();
		factory.setNamespaceAware(true);
		var doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes.toByteArray()));
		// The MSPDI serializer stamps the wall clock at each export.
		var clocks = doc.getElementsByTagNameNS("*", "CurrentDate");
		for (int i = 0; i < clocks.getLength(); i++) clocks.item(i).setTextContent("");
		return doc;
	}

	@Test void noteEditedBetweenConfirmationAndAcknowledgmentStaysDirty() throws Exception {
		Project p = create();
		editNotes(p, PROJECT_NOTE);
		Path file = dir.resolve("ack.mpo");
		var writer = write(p, file);
		assertTrue(writer.confirmSavedState());
		editNotes(p, REVISED_NOTE);
		boolean acknowledged = writer.markSavedAfterConfirmation(p);
		assertAll(() -> assertFalse(acknowledged),
			() -> assertTrue(p.needsSaving()),
			() -> assertEquals(REVISED_NOTE, projectNotes(p)),
			() -> assertEquals(PROJECT_NOTE, projectNotes(open(file))));
	}
	private static byte[] nativeBytes(Path path) throws Exception {
		try (var zip = new java.util.zip.ZipFile(path.toFile())) {
			var entry = zip.getEntry(MpoProjectNotes.ENTRY);
			if (entry == null) return null;
			try (var in = zip.getInputStream(entry)) { return in.readAllBytes(); }
		}
	}

	@Test void neverSetAndExplicitlyClearedAreDistinctOnDiskAndAfterSaveAs() throws Exception {
		var p = create(); var file = dir.resolve("doc.mpo"); save(p,file);
		assertNull(nativeBytes(file));
		editNotes(p, " \r\n改行\n "); save(p,file);
		assertArrayEquals(" \r\n改行\n ".getBytes(java.nio.charset.StandardCharsets.UTF_8),nativeBytes(file));
		var restored = open(file); assertEquals(" \r\n改行\n ",projectNotes(restored));
		editNotes(restored, ""); save(restored,file); assertArrayEquals(new byte[0],nativeBytes(file));
		var copy = dir.resolve("copy.mpo"); save(open(file),copy); assertArrayEquals(new byte[0],nativeBytes(copy));
		assertEquals("",projectNotes(open(copy)));
	}

	@Test void conflictingClearCannotEraseAnotherEditorsProjectNoteAndRecoveryHasLocalClear() throws Exception {
		var p = create(); var file = dir.resolve("conflict.mpo"); editNotes(p,PROJECT_NOTE); save(p,file);
		var local=open(file); var other=open(file); editNotes(other,REVISED_NOTE); save(other,file);
		byte[] untouched=Files.readAllBytes(file); var modified=Files.getLastModifiedTime(file);
		editNotes(local,"");
		var writer=new MpoFileImporter();writer.setProject(local);writer.setFileName(file.toString());
		var failure=assertThrows(MpoConflictRecoveryException.class,writer::exportFile);
		assertFalse(writer.confirmSavedState());assertTrue(local.needsSaving());
		assertArrayEquals(untouched,Files.readAllBytes(file));assertEquals(modified,Files.getLastModifiedTime(file));
		assertEquals(REVISED_NOTE,projectNotes(open(file)));
		assertArrayEquals(new byte[0],nativeBytes(failure.recoveryCopy()));
		assertEquals("",projectNotes(open(failure.recoveryCopy())));
	}

	@Test void remoteTaskEditAndLocalNoteSurviveTheExistingMergeAndSecondSave() throws Exception {
		var p = create(); var file=dir.resolve("two-fields.mpo"); editNotes(p,PROJECT_NOTE);save(p,file);
		var local=open(file);var other=open(file);editNotes(other.getTaskOutlineIterator().next(),"改訂したタスクだけのメモ");save(other,file);
		editNotes(local,REVISED_NOTE);save(local,file); var result=open(file);
		assertEquals(REVISED_NOTE,projectNotes(result));assertEquals("改訂したタスクだけのメモ",taskNotes(result));
		save(result,file);assertEquals(REVISED_NOTE,projectNotes(open(file)));
	}
	@Test void oversizedOrInvalidTextIsRejectedInsteadOfPartiallySaved() throws Exception {
		var p=create();var file=dir.resolve("limit.mpo");editNotes(p,PROJECT_NOTE);save(p,file);
		byte[] original=Files.readAllBytes(file);
		p.setNotes("日".repeat(350_000));p.setDirty(true);
		var writer=new MpoFileImporter();writer.setProject(p);writer.setFileName(file.toString());
		assertThrows(java.io.IOException.class,writer::exportFile);assertFalse(writer.markSavedAfterConfirmation(p));
		assertArrayEquals(original,Files.readAllBytes(file));assertTrue(p.needsSaving());
		p.setNotes("preserve");assertThrows(java.io.IOException.class,()->MpoProjectNotes.restore(p,new byte[]{(byte)0xc3}));assertEquals("preserve",p.getNotes());
	}
	@Test void recoveryDestinationDoesNotChangeTheSourceNotesBaseline() throws Exception {
		var p=create();var source=dir.resolve("source.mpo");var snapshot=dir.resolve("snapshot.mpo");
		editNotes(p,PROJECT_NOTE);save(p,source);var original=Files.readAllBytes(source);
		editNotes(p,REVISED_NOTE);
		write(p,snapshot); // successful independent recovery write, no clean/save-as acknowledgement
		assertTrue(p.needsSaving());assertArrayEquals(original,Files.readAllBytes(source));
		save(p,source);assertEquals(REVISED_NOTE,projectNotes(open(source)));assertEquals(REVISED_NOTE,projectNotes(open(snapshot)));
	}

	@Test void changesAtOneTargetCannotAuthorizeReplacingAnotherAfterSaveAs() throws Exception {
		var p=create();var a=dir.resolve("A.mpo");var b=dir.resolve("B.mpo");editNotes(p,PROJECT_NOTE);save(p,a);
		var remote=open(a);
		editNotes(p,REVISED_NOTE);save(p,b);
		editNotes(remote,REVISED_NOTE);save(remote,a);
		byte[] before=Files.readAllBytes(a);var stamp=Files.getLastModifiedTime(a);
		editNotes(p,"Bの編集者がAに戻る");
		var writer=new MpoFileImporter();writer.setProject(p);writer.setFileName(a.toString());writer.setReplaceDifferentDocument(true);
		var refusal=assertThrows(MpoConflictRecoveryException.class,writer::exportFile);
		assertFalse(writer.markSavedAfterConfirmation(p));assertTrue(p.needsSaving());
		assertArrayEquals(before,Files.readAllBytes(a));assertEquals(stamp,Files.getLastModifiedTime(a));
		assertEquals(REVISED_NOTE,projectNotes(open(a)));assertEquals("Bの編集者がAに戻る",projectNotes(open(refusal.recoveryCopy())));
	}
	@Test void snapshotOfAClearDoesNotAuthorizeOverwritingAPeerClear() throws Exception {
		for(boolean withSnapshot : new boolean[]{false,true}) {
			var p=create();var a=dir.resolve("primary-"+withSnapshot+".mpo");editNotes(p,PROJECT_NOTE);save(p,a);
			var peer=open(a);editNotes(p,"");
			if (withSnapshot) write(p,dir.resolve("auto.mpo"));
			editNotes(peer,"");save(peer,a);
			byte[] preserved=Files.readAllBytes(a);editNotes(p,REVISED_NOTE);
			var w=new MpoFileImporter();w.setProject(p);w.setFileName(a.toString());
			var refused=assertThrows(MpoConflictRecoveryException.class,w::exportFile);
			assertTrue(p.needsSaving());assertArrayEquals(preserved,Files.readAllBytes(a));
			assertArrayEquals(new byte[0],nativeBytes(a));assertEquals(REVISED_NOTE,projectNotes(open(refused.recoveryCopy())));
		}
	}

	@Test void rejectedAcknowledgmentAdvancesOnlyTheActuallyWrittenDestination() throws Exception {
		for(boolean same : new boolean[]{false,true}) {
			var p=create();var a=dir.resolve("primary-"+same+".mpo");editNotes(p,PROJECT_NOTE);save(p,a);
			var dest=same?a:dir.resolve("alternate.mpo"); editNotes(p,REVISED_NOTE);var w=write(p,dest);
			editNotes(p,"完了待ちの編集");assertFalse(w.markSavedAfterConfirmation(p));assertTrue(p.needsSaving());
			assertEquals(same?REVISED_NOTE:PROJECT_NOTE,projectNotes(open(a)));
			save(p,a);assertEquals("完了待ちの編集",projectNotes(open(a)));
			if (!same) assertEquals(REVISED_NOTE,projectNotes(open(dest)));
		}
	}

	@Test void committedReplacementBeforePartialApplyStillOnlyRecognizesThatTarget() throws Exception {
		for(boolean same : new boolean[]{false,true}) {
			var p=create();var a=dir.resolve("partial-"+same+".mpo");editNotes(p,PROJECT_NOTE);save(p,a);
			var dest=same?a:dir.resolve("partial-alternate.mpo");editNotes(p,REVISED_NOTE);
			var w=new MpoFileImporter() {
				@Override protected void moveTemporary(Path staged,Path target) throws java.io.IOException {
					super.moveTemporary(staged,target);p.setNotes("after replace");p.setDirty(true);
				}
			}; w.setProject(p);w.setFileName(dest.toString());assertThrows(MpoPartialApplyException.class,w::exportFile);
			assertFalse(w.markSavedAfterConfirmation(p));assertTrue(p.needsSaving());
			assertEquals(REVISED_NOTE,projectNotes(open(dest)));
			save(p,a);assertEquals("after replace",projectNotes(open(a)));
		}
	}
	@Test void outputBudgetIncludesTheActualManifestAndExistingMembers() throws Exception {
		var budget = new MpoArchiveBudgetValidator.Budget(10L, 3, 4);
		java.util.List<byte[]> entries=java.util.List.of(new byte[2],new byte[4]);
		MpoExternalMerge.checkWriteBudget(entries,new byte[4],budget,5);
		assertThrows(java.io.IOException.class,()->MpoExternalMerge.checkWriteBudget(entries,new byte[5],budget,5));
		assertThrows(java.io.IOException.class,()->MpoExternalMerge.checkWriteBudget(java.util.List.of(new byte[6]),new byte[1],budget,5));
		assertThrows(java.io.IOException.class,()->MpoExternalMerge.checkWriteBudget(java.util.List.of(new byte[1]),new byte[6],budget,5));
		assertThrows(java.io.IOException.class,()->MpoExternalMerge.checkWriteBudget(java.util.List.of(new byte[1],new byte[1],new byte[1]),new byte[1],budget,5));
	}
	@Test void newNoteFitsExactlyAtReaderEntryLimitAndOtherwisePreservesOriginal() throws Exception {
		for(int slotsLeft : new int[]{0,1}) {
			var p=create();var initial=dir.resolve("start-"+slotsLeft+".mpo");save(p,initial);
			var extras=p.findTransientDocumentState(MpoExtensions.class);
			int originalCount;
			try(var zip=new java.util.zip.ZipFile(initial.toFile())) {originalCount=zip.size();}
			for(int row=originalCount;row<MpoFileImporter.MAX_ENTRIES-slotsLeft;row++)
				extras.entries.put("extensions/kept-"+row+".txt",new byte[]{65});
			var file=dir.resolve("within-limit-"+slotsLeft+".mpo");save(p,file);
			var restored=open(file);save(restored,file); // untouched maximum-size legacy collection still round-trips
			byte[] original=Files.readAllBytes(file);var timestamp=Files.getLastModifiedTime(file);
			editNotes(restored,PROJECT_NOTE);
			if(slotsLeft==0) {
				var writer=new MpoFileImporter();writer.setProject(restored);writer.setFileName(file.toString());
				assertThrows(java.io.IOException.class,writer::exportFile);assertFalse(writer.markSavedAfterConfirmation(restored));
				assertTrue(restored.needsSaving());assertArrayEquals(original,Files.readAllBytes(file));
				assertEquals(timestamp,Files.getLastModifiedTime(file));assertEquals("",projectNotes(open(file)));
			} else {
				save(restored,file);assertEquals(PROJECT_NOTE,projectNotes(open(file)));
				try(var zip=new java.util.zip.ZipFile(file.toFile())) {assertEquals(MpoFileImporter.MAX_ENTRIES,zip.size());}
			}
		}
	}
	@Test void verifiedDirectoryAliasRecognizesOnlyTheFileActuallyOpened() throws Exception {
		Path left = Files.createDirectory(dir.resolve("left")), right = Files.createDirectory(dir.resolve("right"));
		Path link = dir.resolve("selected-folder");
		try { Files.createSymbolicLink(link, left); }
		catch (UnsupportedOperationException | java.io.IOException | SecurityException noSymlinks) {
			org.junit.jupiter.api.Assumptions.abort("Directory symlinks unavailable: " + noSymlinks);
		}
		Path a = left.resolve("main.mpo"), b = right.resolve("main.mpo"), selected = link.resolve("main.mpo");
		var source = create(); editNotes(source, PROJECT_NOTE); save(source, a);
		var reader = new MpoFileImporter(); reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setVerifiedFileReadPath(selected.toRealPath()); reader.setFileName(selected.toString()); reader.importFile();
		var model = opened.open(reader.getProject()); editNotes(model, REVISED_NOTE);
		save(model, selected); assertEquals(REVISED_NOTE, projectNotes(open(a)));
		// Both copies now have exactly the same document ID, note and basename.
		// Changing directory selection must not transfer the A receipt to B.
		Files.copy(a, b); Files.delete(link); Files.createSymbolicLink(link, right);
		byte[] before = Files.readAllBytes(b); var modified = Files.getLastModifiedTime(b);
		editNotes(model, "左側だけの追記");
		var writer = new MpoFileImporter(); writer.setProject(model); writer.setFileName(selected.toString());
		assertThrows(MpoConflictRecoveryException.class, writer::exportFile);
		assertFalse(writer.markSavedAfterConfirmation(model)); assertTrue(model.needsSaving());
		assertArrayEquals(before, Files.readAllBytes(b)); assertEquals(modified, Files.getLastModifiedTime(b));
		assertEquals(REVISED_NOTE, projectNotes(open(a)));
	}

}
