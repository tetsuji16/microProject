/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import com.microproject.session.LocalSession;
import com.microproject.session.SessionFactory;

/** Test-only native archive identity fixture for Usage history round trips. */
final class NativeUsageSaveIdentity implements AutoCloseable {
	private final SessionFactory factory;
	private final Field sessionField;
	private final Object previousSession;

	NativeUsageSaveIdentity(boolean negativeIds) throws ReflectiveOperationException {
		// Tasks of an old POD can have negative IDs, and so can objects of earlier versions.
		// Exercise them without altering the suite's shared session.
		factory = SessionFactory.getInstance();
		sessionField = SessionFactory.class.getDeclaredField("localSession");
		sessionField.setAccessible(true);
		previousSession = sessionField.get(factory);
		var ownedSession = new LocalSession();
		ownedSession.setJobQueue(factory.getJobQueue());
		if (negativeIds) {
			Field seed = LocalSession.class.getDeclaredField("localSeed");
			seed.setAccessible(true);
			seed.setLong(ownedSession, -1_000_000_000L);
		}
		sessionField.set(factory, ownedSession);
	}

	@Override public void close() throws IllegalAccessException {
		sessionField.set(factory, previousSession);
	}

	/** Resolve the original task via the archive's exact identity map, and verify its persisted resource link. */
	static long savedTaskUid(java.nio.file.Path file, long sourceTaskId, long exportedResource) throws Exception {
		try (var archive = new java.util.zip.ZipFile(file.toFile())) {
			var identityEntry = archive.getEntry("changes/task-identities.json");
			assertNotNull(identityEntry, "saved task identity map");
			long taskId;
			try (var input = archive.getInputStream(identityEntry)) {
				var identity = new tools.jackson.databind.ObjectMapper().readTree(input).get(Long.toString(sourceTaskId));
				assertNotNull(identity, "source task mapped in saved archive");
				assertTrue(identity.isIntegralNumber() && identity.canConvertToLong(), "serialized task UID");
				taskId = identity.longValue();
			}
			assertTrue(taskId > 0, "serialized task UID is positive");
			var xmlEntry = archive.getEntry("content.xml");
			assertNotNull(xmlEntry, "saved project XML");
			var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			try (var input = archive.getInputStream(xmlEntry)) {
				var assignments = factory.newDocumentBuilder().parse(input).getElementsByTagNameNS("*", "Assignment");
				int matches = 0;
				for (int i = 0; i < assignments.getLength(); i++) {
					var assignment = (org.w3c.dom.Element) assignments.item(i);
					var tasks = assignment.getElementsByTagNameNS("*", "TaskUID");
					var resources = assignment.getElementsByTagNameNS("*", "ResourceUID");
					if (tasks.getLength() == 1 && resources.getLength() == 1
							&& Long.parseLong(tasks.item(0).getTextContent().trim()) == taskId
							&& Long.parseLong(resources.item(0).getTextContent().trim()) == exportedResource)
						matches++;
				}
				assertEquals(1, matches, "one saved assignment owns the exact serialized task/resource pair");
			}
			return taskId;
		}
	}

}
