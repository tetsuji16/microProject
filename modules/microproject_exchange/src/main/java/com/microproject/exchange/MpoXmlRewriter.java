/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * DOM based edits of MPO XML parts. Only attribute values and text nodes are rewritten, so element names, other
 * markup and the XML escaping of the result stay the serializer's responsibility.
 */
final class MpoXmlRewriter {
	private MpoXmlRewriter() {
	}

	static Document parse(byte[] xml) throws IOException {
		try {
			// A DOM with no namespace information serializes default-namespace children as xmlns="".
			return MspdiProjectBoundary.secureDocumentBuilderFactory(true).newDocumentBuilder().parse(new ByteArrayInputStream(xml));
		} catch (IOException failure) {
			throw failure;
		} catch (Exception failure) {
			throw new IOException("MPO XML part is not valid XML", failure);
		}
	}

	static byte[] serialize(Document document) throws IOException {
		try {
			TransformerFactory factory = TransformerFactory.newInstance();
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
			javax.xml.transform.Transformer transformer = factory.newTransformer();
			transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
			transformer.setOutputProperty(OutputKeys.INDENT, "no");
			document.setXmlStandalone(true);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			transformer.transform(new DOMSource(document), new StreamResult(out));
			return out.toByteArray();
		} catch (TransformerException failure) {
			throw new IOException("Could not write MPO XML part", failure);
		}
	}

	/**
	 * Replaces each reference to a linked project's original path, in the spellings Windows/JDK combinations
	 * produce, by the portable entry path. Returns whether any value changed.
	 * <p>
	 * Only a value that is the reference as a whole is rewritten: an attribute or text whose complete value is
	 * the path, and a {@code CrossProjectName} that is the path followed by the external task's
	 * {@code \<id>}. A path that appears inside other text, such as a task name, note or custom text that a user
	 * typed, is not a reference and stays as written (#2448).
	 */
	static boolean rewritePaths(Document document, Map<String, String> extractedBySource) {
		java.util.List<Pattern> patterns = new java.util.ArrayList<>();
		java.util.List<String> targets = new java.util.ArrayList<>();
		collectPatterns(extractedBySource, patterns, targets);
		if (patterns.isEmpty()) return false;
		return rewriteNode(document.getDocumentElement(), patterns, targets, false);
	}

	/** Rewrites a {@code path\id} reference exactly as {@link #rewritePaths} rewrites a {@code CrossProjectName}. */
	static java.util.function.UnaryOperator<String> referenceRewriter(Map<String, String> extractedBySource) {
		java.util.List<Pattern> patterns = new java.util.ArrayList<>();
		java.util.List<String> targets = new java.util.ArrayList<>();
		collectPatterns(extractedBySource, patterns, targets);
		return reference -> rewrite(reference, patterns, targets, true);
	}

	private static void collectPatterns(Map<String, String> extractedBySource, List<Pattern> patterns, List<String> targets) {
		for (Map.Entry<String, String> entry : extractedBySource.entrySet())
			for (String variant : pathVariants(entry.getKey())) {
				patterns.add(Pattern.compile(Pattern.quote(variant) + "(\\\\[0-9]+)?", Pattern.CASE_INSENSITIVE));
				targets.add(entry.getValue());
			}
	}

	private static boolean rewriteNode(Node node, List<Pattern> patterns, List<String> targets, boolean crossProjectName) {
		boolean changed = false;
		if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
			String text = node.getNodeValue();
			String rewritten = rewrite(text, patterns, targets, crossProjectName);
			if (!rewritten.equals(text)) {
				node.setNodeValue(rewritten);
				changed = true;
			}
			return changed;
		}
		NamedNodeMap attributes = node.getAttributes();
		if (attributes != null) for (int i = 0; i < attributes.getLength(); i++) {
			Node attribute = attributes.item(i);
			// Namespace identities are markup, not paths, even if their URI resembles an extracted file.
			if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())) continue;
			String rewritten = rewrite(attribute.getNodeValue(), patterns, targets, false);
			if (!rewritten.equals(attribute.getNodeValue())) {
				attribute.setNodeValue(rewritten);
				changed = true;
			}
		}
		boolean childrenAreCrossProjectName = node.getNodeType() == Node.ELEMENT_NODE
			&& "CrossProjectName".equals(localName(node));
		for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling())
			changed |= rewriteNode(child, patterns, targets, childrenAreCrossProjectName);
		return changed;
	}

	private static String localName(Node node) {
		return node.getLocalName() != null ? node.getLocalName() : node.getNodeName();
	}

	/**
	 * Returns the portable path when the whole value is one spelling of a linked project's path. Only a
	 * {@code CrossProjectName} may also carry the external task's {@code \<id>} suffix, which is kept.
	 */
	private static String rewrite(String value, List<Pattern> patterns, List<String> targets, boolean crossProjectName) {
		if (value == null) return value;
		for (int i = 0; i < patterns.size(); i++) {
			Matcher matcher = patterns.get(i).matcher(value);
			if (!matcher.matches()) continue;
			String taskSuffix = matcher.group(1);
			if (taskSuffix != null && !crossProjectName) continue;
			return targets.get(i) + (taskSuffix == null ? "" : taskSuffix);
		}
		return value;
	}

	/**
	 * XML produced by different Windows/JDK combinations can use either slash direction and may normalize
	 * drive/path casing differently, so match the complete path in each spelling (case-insensitively).
	 */
	private static Set<String> pathVariants(String source) {
		Set<String> variants = new LinkedHashSet<>();
		variants.add(source);
		variants.add(source.replace('\\', '/'));
		variants.add(source.replace('/', '\\'));
		variants.add(source.replace(":", "%3A").replace("\\", "%5C"));
		variants.add(source.replace(":", "%3a").replace("\\", "%5c"));
		try {
			String uri = new File(source).toURI().toString();
			variants.add(uri);
			if (uri.startsWith("file:/")) {
				variants.add("file:///" + uri.substring("file:/".length()));
				variants.add("file://" + uri.substring("file:/".length()));
			}
		} catch (RuntimeException ignored) {
			// Keep the raw forms above when a malformed legacy path is encountered.
		}
		return variants;
	}

	/** Removes a manifest child element together with the indentation text that precedes it. */
	static void removeWithIndentation(Element element) {
		Node parent = element.getParentNode();
		Node previous = element.getPreviousSibling();
		if (previous != null && previous.getNodeType() == Node.TEXT_NODE && previous.getNodeValue().isBlank())
			parent.removeChild(previous);
		parent.removeChild(element);
	}
}
