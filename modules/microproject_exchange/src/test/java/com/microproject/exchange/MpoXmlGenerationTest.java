/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.microproject.schedule.ccpm.CriticalChainService;

/**
 * Characterizes the XML that MPO manifest, meta, settings and portable path rewriting produce, so the generator
 * implementation can change without changing what is written or read back.
 */
class MpoXmlGenerationTest {
	private static final String DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n";

	@Test
	void minimalManifestIsASingleSelfClosedElement() {
		byte[] project = "<Project/>".getBytes(StandardCharsets.UTF_8);
		assertEquals(DECLARATION + "<manifest format=\"mpof\" formatVersion=\"" + MpoFileImporter.FORMAT_VERSION
			+ "\" projectEntry=\"content.xml\" projectSha256=\"" + MpoFileImporter.sha256(project) + "\"/>\n",
			MpoManifest.manifestFor(project));
	}

	@Test
	void fullManifestListsEmbeddedProjectsAndEntryChecksumsWithEscapedAttributes() {
		byte[] project = "<Project/>".getBytes(StandardCharsets.UTF_8);
		byte[] nested = "nested".getBytes(StandardCharsets.UTF_8);
		Map<String, byte[]> archive = new LinkedHashMap<>();
		archive.put("content.xml", project);
		archive.put("META-INF/manifest.xml", new byte[] { 1 });
		archive.put("a&b<\">.bin", nested);
		String actual = MpoManifest.manifestFor(project, "doc&1", 7L, "C:\\pool<1>.mpo",
			List.of(new EmbeddedProject("C:\\x\\a&b.mpo", "projects/a.mpo", nested, "ref\"1"),
				new EmbeddedProject("src", "projects/b.mpo", nested, " ")),
			archive, 9L, 1234L);
		String sha = MpoFileImporter.sha256(project);
		String nestedSha = MpoFileImporter.sha256(nested);
		assertEquals(DECLARATION + "<manifest format=\"mpof\" formatVersion=\"" + MpoFileImporter.FORMAT_VERSION
			+ "\" projectEntry=\"content.xml\" projectSha256=\"" + sha + "\" documentId=\"doc&amp;1\" projectUniqueId=\"7\""
			+ " sharedResourcePoolPath=\"C:\\pool&lt;1&gt;.mpo\" sharedResourcePoolProjectId=\"9\" statusDate=\"1234\">\n"
			+ "  <embeddedProject entry=\"projects/a.mpo\" sourcePath=\"C:\\x\\a&amp;b.mpo\" sha256=\"" + nestedSha
			+ "\" referenceId=\"ref&quot;1\"/>\n"
			+ "  <embeddedProject entry=\"projects/b.mpo\" sourcePath=\"src\" sha256=\"" + nestedSha + "\"/>\n"
			+ "  <entry path=\"content.xml\" sha256=\"" + sha + "\"/>\n"
			+ "  <entry path=\"a&amp;b&lt;&quot;&gt;.bin\" sha256=\"" + nestedSha + "\"/>\n"
			+ "</manifest>\n", actual);
	}

	@Test
	void metaIsASingleSelfClosedElementWithUnitAttributes() throws Exception {
		String meta = MpoManifest.metaXml();
		assertTrue(meta.startsWith(DECLARATION + "<meta formatVersion=\"2.0\" generator=\"microProject\" "), meta);
		assertTrue(meta.endsWith("/>\n"), meta);
		Element root = parse(meta).getDocumentElement();
		assertEquals("meta", root.getTagName());
		assertEquals(MpoFileImporter.LEVELING_DELAY_UNIT_MINUTES, root.getAttribute(MpoFileImporter.LEVELING_DELAY_UNIT_ATTRIBUTE));
	}

	@Test
	void settingsWithoutProjectOrCcpmAreEmpty() {
		assertEquals(DECLARATION + "<settings schemaVersion=\"1\"></settings>\n", MpoManifest.settingsXml(null, null, null));
	}

	@Test
	void settingsWriteCcpmAndBaselineElementsInOrder() {
		CriticalChainService.Settings settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		CriticalChainService.Baseline baseline = new CriticalChainService.Baseline(100L, 20L, 0.5D, List.of(3L, 4L),
			Map.of(5L, 50L), Map.of(6L, 60L), false, List.of(8L));
		String xml = MpoManifest.settingsXml(settings, baseline, null);
		assertTrue(xml.startsWith(DECLARATION + "<settings schemaVersion=\"1\"><ccpm enabled=\"true\" bufferFraction=\"0.5\""), xml);
		assertTrue(xml.endsWith("<baseline projectFinishMillis=\"100\" projectBufferMillis=\"20\" bufferFraction=\"0.5\""
			+ " allResources=\"false\"><criticalTaskIds><id>3</id><id>4</id></criticalTaskIds>"
			+ "<feedingTaskStartMillis><value taskId=\"5\">50</value></feedingTaskStartMillis>"
			+ "<feedingBufferMillis><value taskId=\"6\">60</value></feedingBufferMillis>"
			+ "<resourceIds><id>8</id></resourceIds></baseline></ccpm></settings>\n"), xml);
	}

	@Test
	void rewriteReplacesPathsInEveryTextFormAndLeavesUnrelatedXmlUntouched() throws Exception {
		String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Project><A>C:\\work\\Other.mpo</A><B>c:/work/other.mpo</B>"
			+ "<C x=\"C:\\work\\Other.mpo\">keep</C><D>unrelated</D></Project>";
		byte[] rewritten = MpoEmbeddedProjects.rewriteEmbeddedXml(xml.getBytes(StandardCharsets.UTF_8),
			Map.of("C:\\work\\Other.mpo", "projects/p1.mpo"));
		Element root = parse(new String(rewritten, StandardCharsets.UTF_8)).getDocumentElement();
		assertEquals("projects/p1.mpo", root.getElementsByTagName("A").item(0).getTextContent());
		assertEquals("projects/p1.mpo", root.getElementsByTagName("B").item(0).getTextContent());
		assertEquals("projects/p1.mpo", ((Element) root.getElementsByTagName("C").item(0)).getAttribute("x"));
		assertEquals("keep", root.getElementsByTagName("C").item(0).getTextContent());
		assertEquals("unrelated", root.getElementsByTagName("D").item(0).getTextContent());
	}

	@Test
	void rewriteLeavesAPathTypedInsideOtherTextAndKeepsTheCrossProjectTaskSuffix() throws Exception {
		String xml = "<Project><Name>Verify archive C:\\work\\Other.mpo (release note)</Name>"
			+ "<Notes>see c:/work/other.mpo</Notes><SubprojectName>C:\\work\\Other.mpo</SubprojectName>"
			+ "<PredecessorLink><CrossProjectName>C:\\work\\Other.mpo\\12</CrossProjectName></PredecessorLink>"
			+ "<Text1>C:\\work\\Other.mpo\\12</Text1></Project>";
		byte[] rewritten = MpoEmbeddedProjects.rewriteEmbeddedXml(xml.getBytes(StandardCharsets.UTF_8),
			Map.of("C:\\work\\Other.mpo", "projects/p1.mpo"));
		Element root = parse(new String(rewritten, StandardCharsets.UTF_8)).getDocumentElement();
		assertEquals("Verify archive C:\\work\\Other.mpo (release note)", root.getElementsByTagName("Name").item(0).getTextContent());
		assertEquals("see c:/work/other.mpo", root.getElementsByTagName("Notes").item(0).getTextContent());
		assertEquals("projects/p1.mpo", root.getElementsByTagName("SubprojectName").item(0).getTextContent());
		assertEquals("projects/p1.mpo\\12", root.getElementsByTagName("CrossProjectName").item(0).getTextContent());
		assertEquals("C:\\work\\Other.mpo\\12", root.getElementsByTagName("Text1").item(0).getTextContent());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void portablePathRewritePreservesXmlNamespacesAndNativeLinkIdentity(boolean prefixed) throws Exception {
		String msp = "http://schemas.microsoft.com/project";
		String other = "urn:example:extension";
		String original = "file:///original/peer.mpo";
		String replacement = "/portable/peer.mpo";
		String p = prefixed ? "m:" : "";
		String declaration = prefixed ? "xmlns:m=" : "xmlns=";
		String xml = ("<%1$sProject %2$s\"%3$s\" xmlns:x=\"%4$s\" xmlns:identity=\"%5$s\">"
			+ "<%1$sTasks><%1$sTask><%1$sUID>19</%1$sUID><%1$sExternalTask>0</%1$sExternalTask>"
			+ "<%1$sPredecessorLink><%1$sPredecessorUID>919</%1$sPredecessorUID>"
			+ "<%1$sCrossProject>1</%1$sCrossProject><%1$sCrossProjectName>%5$s\\1</%1$sCrossProjectName>"
			+ "</%1$sPredecessorLink></%1$sTask></%1$sTasks>"
			+ "<x:Extra x:label=\"keep\"><x:Name>Keep me</x:Name><Raw xmlns=\"\">unqualified</Raw></x:Extra>"
			+ "<identity:Marker>Identifier namespace is not a file reference</identity:Marker>"
			+ "</%1$sProject>").formatted(p, declaration, msp, other, original);
		byte[] source = xml.getBytes(StandardCharsets.UTF_8);
		assertEquals(Map.of(919L, original + "\\1"), MpoExternalPredecessors.linkOnlyReferences(
			MspdiProjectBoundary.parseSecureDocument(source)));
		byte[] rewritten = MpoEmbeddedProjects.rewriteEmbeddedXml(source, Map.of(original, replacement));
		Document result = MspdiProjectBoundary.parseSecureDocument(rewritten);
		assertEquals(msp, result.getDocumentElement().getNamespaceURI());
		assertEquals(1, result.getElementsByTagNameNS(msp, "Tasks").getLength());
		assertEquals(1, result.getElementsByTagNameNS(msp, "Task").getLength());
		assertEquals(Map.of(919L, replacement + "\\1"), MpoExternalPredecessors.linkOnlyReferences(result));
		Element extension = (Element) result.getElementsByTagNameNS(other, "Extra").item(0);
		assertEquals("keep", extension.getAttributeNS(other, "label"));
		assertEquals("Keep me", result.getElementsByTagNameNS(other, "Name").item(0).getTextContent());
		assertEquals("unqualified", result.getElementsByTagNameNS(null, "Raw").item(0).getTextContent());
		assertEquals("Identifier namespace is not a file reference",
			result.getElementsByTagNameNS(original, "Marker").item(0).getTextContent());
		assertEquals(original, result.getDocumentElement().lookupNamespaceURI("identity"));
	}

	@Test
	void rewriteEscapesTheReplacementPath() throws Exception {
		byte[] rewritten = MpoEmbeddedProjects.rewriteEmbeddedXml("<P><A>C:\\a.mpo</A></P>".getBytes(StandardCharsets.UTF_8),
			Map.of("C:\\a.mpo", "e/x&y<z>.mpo"));
		assertEquals("e/x&y<z>.mpo", parse(new String(rewritten, StandardCharsets.UTF_8)).getElementsByTagName("A").item(0).getTextContent());
	}

	@Test
	void rewriteWithoutAMatchReturnsTheSameBytes() {
		byte[] xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<P>\n  <A>x</A>\n</P>\n".getBytes(StandardCharsets.UTF_8);
		assertArrayEquals(xml, MpoEmbeddedProjects.rewriteEmbeddedXml(xml, Map.of("C:\\a.mpo", "e/a.mpo")));
	}

	@Test
	void extractedChildArchiveDropsNestedEntriesAndKeepsChecksumsConsistent(@TempDir Path directory) throws Exception {
		byte[] project = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Project><Link>C:\\work\\Other.mpo</Link></Project>")
			.getBytes(StandardCharsets.UTF_8);
		byte[] nested = "nested-bytes".getBytes(StandardCharsets.UTF_8);
		Map<String, byte[]> payload = new LinkedHashMap<>();
		payload.put("content.xml", project);
		payload.put("projects/nested.mpo", nested);
		byte[] manifest = MpoManifest.manifestFor(project, null, null, null,
			List.of(new EmbeddedProject("D:\\nested.mpo", "projects/nested.mpo", nested, null)), payload, 0L, 0L)
			.getBytes(StandardCharsets.UTF_8);
		Path archive = directory.resolve("child.mpo");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive), StandardCharsets.UTF_8)) {
			MpoFileImporter.writeEntry(zip, MpoFileImporter.MANIFEST_ENTRY, manifest);
			MpoFileImporter.writeEntry(zip, "content.xml", project);
			MpoFileImporter.writeEntry(zip, "projects/nested.mpo", nested);
		}

		MpoEmbeddedProjects.rewriteExtractedProjectReferences(archive, Map.of("C:\\work\\Other.mpo", "projects/p1.mpo"));

		Map<String, byte[]> after = new LinkedHashMap<>();
		try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) after.put(entry.getName(), zip.readAllBytes());
		}
		assertFalse(after.containsKey("projects/nested.mpo"));
		String newProject = new String(after.get("content.xml"), StandardCharsets.UTF_8);
		assertTrue(newProject.contains("projects/p1.mpo") && !newProject.contains("C:\\work"), newProject);
		String newManifest = new String(after.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		assertFalse(newManifest.contains("projects/nested.mpo"), newManifest);
		String projectSha = MpoFileImporter.sha256(after.get("content.xml"));
		assertTrue(newManifest.contains("projectSha256=\"" + projectSha + "\""), newManifest);
		assertTrue(newManifest.contains("<entry path=\"content.xml\" sha256=\"" + projectSha + "\""), newManifest);
		MpoManifest.readManifest(after.get(MpoFileImporter.MANIFEST_ENTRY), after.get("content.xml"));
	}

	private static Document parse(String xml) throws Exception {
		return MpoFileImporter.secureDocumentBuilderFactory().newDocumentBuilder()
			.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
	}
}
