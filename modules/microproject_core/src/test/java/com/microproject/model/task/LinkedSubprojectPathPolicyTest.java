/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Issue #1879: a master file must not make microProject open a linked subproject path without
 * the user's say. UNC paths are never opened (touching one sends credentials to that server);
 * paths below the master file's folder open as before; any other path needs confirmation.
 */
class LinkedSubprojectPathPolicyTest {
	@ParameterizedTest(name = "{1}")
	@CsvSource(delimiter = '|', value = {
		"C:\\work\\master.mpo | \\\\attacker\\share\\x.pod | REFUSE",
		"C:\\work\\master.mpo | //attacker/share/x.pod | REFUSE",
		"C:\\work\\master.mpo | \\\\?\\UNC\\attacker\\share\\x.pod | REFUSE",
		"C:\\work\\master.mpo | C:\\work\\child.mpo | OPEN",
		"C:\\work\\master.mpo | c:/WORK/sub/child.mpo | OPEN",
		"C:\\work\\master.mpo | C:\\work\\..\\other\\child.mpo | CONFIRM",
		"C:\\work\\master.mpo | C:\\workshop\\child.mpo | CONFIRM",
		"C:\\work\\master.mpo | D:\\work\\child.mpo | CONFIRM",
		"C:\\work\\master.mpo | child.mpo | CONFIRM",
		"/home/me/plans/master.mpo | /home/me/plans/sub/child.mpo | OPEN",
		"/home/me/plans/master.mpo | /home/me/plans/../child.mpo | CONFIRM",
		"/home/me/plans/master.mpo | /home/me/other/child.mpo | CONFIRM",
		" | /home/me/plans/child.mpo | CONFIRM"
	})
	void classifiesLinkedPathsWithoutTouchingTheFileSystem(String master, String linked,
			LinkedSubprojectPathPolicy.Decision expected) {
		assertEquals(expected, LinkedSubprojectPathPolicy.classify(master, linked));
	}

	/** Embedded MPO children extracted by this process open from their private extraction folder. */
	@Test
	void extractionFolderOfThisProcessIsTrustedOnlyWhileRegistered() {
		String folder = "/tmp/microProject-temp-mpof-123";
		String child = folder + "/child.mpo";
		assertEquals(LinkedSubprojectPathPolicy.Decision.CONFIRM,
			LinkedSubprojectPathPolicy.classify("/home/me/plans/master.mpo", child));
		LinkedSubprojectPathPolicy.trustExtractionFolder(folder);
		try {
			assertEquals(LinkedSubprojectPathPolicy.Decision.OPEN,
				LinkedSubprojectPathPolicy.classify("/home/me/plans/master.mpo", child));
			assertEquals(LinkedSubprojectPathPolicy.Decision.REFUSE,
				LinkedSubprojectPathPolicy.classify("/home/me/plans/master.mpo", "\\\\server\\share\\x.mpo"));
		} finally {
			LinkedSubprojectPathPolicy.forgetExtractionFolder(folder);
		}
		assertEquals(LinkedSubprojectPathPolicy.Decision.CONFIRM,
			LinkedSubprojectPathPolicy.classify("/home/me/plans/master.mpo", child));
	}

	@Test
	void uncLinkIsRefusedBeforeAnyFileCheck(@TempDir Path directory) throws Exception {
		Fixture fixture = fixture(directory, "\\\\attacker\\share\\x.pod");
		try {
			ProjectFactory.getInstance().restoreLinkedLocalSubprojects(fixture.master());
			assertEquals(SubProj.LoadStatus.UNAVAILABLE, fixture.reference().getLoadStatus(),
				"a UNC link must be refused, not probed and reported missing");
		} finally {
			fixture.master().getResourcePool().removeProject(fixture.master());
		}
	}

	@Test
	void linkOutsideTheMasterFolderIsNotOpenedWithoutConfirmation(@TempDir Path directory) throws Exception {
		Path outside = Files.createDirectories(directory.resolve("other")).resolve("child.mpo");
		Files.writeString(outside, "not opened");
		Fixture fixture = fixture(directory, outside.toString());
		try {
			ProjectFactory.getInstance().restoreLinkedLocalSubprojects(fixture.master());
			assertEquals(SubProj.LoadStatus.UNAVAILABLE, fixture.reference().getLoadStatus(),
				"without a yes from the user the outside link stays unloaded");
		} finally {
			fixture.master().getResourcePool().removeProject(fixture.master());
		}
	}

	private record Fixture(Project master, DefaultSubProj reference) { }

	private static Fixture fixture(Path directory, String linkedFile) throws Exception {
		Path masterFolder = Files.createDirectories(directory.resolve("plans"));
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project master = Project.createProject(ResourcePool.createRourcePool("linked-policy", undo), undo);
		master.initialize(false, false);
		master.setFileName(masterFolder.resolve("master.mpo").toString());
		DefaultSubProj reference = new DefaultSubProj(master, 987654321L);
		reference.setSubprojectFile(linkedFile);
		Node node = NodeFactory.getInstance().createNode(reference);
		master.addToDefaultOutline(null, node);
		return new Fixture(master, reference);
	}
}
