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
			return MpoFileImporter.secureDocumentBuilderFactory().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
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
	 * Replaces every occurrence of a linked project's original path, in the spellings Windows/JDK combinations
	 * produce, by the portable entry path. Returns whether any value changed.
	 */
	static boolean rewritePaths(Document document, Map<String, String> extractedBySource) {
		java.util.List<Pattern> patterns = new java.util.ArrayList<>();
		java.util.List<String> targets = new java.util.ArrayList<>();
		for (Map.Entry<String, String> entry : extractedBySource.entrySet())
			for (String variant : pathVariants(entry.getKey())) {
				patterns.add(Pattern.compile(Pattern.quote(variant), Pattern.CASE_INSENSITIVE));
				targets.add(Matcher.quoteReplacement(entry.getValue()));
			}
		if (patterns.isEmpty()) return false;
		return rewriteNode(document.getDocumentElement(), patterns, targets);
	}

	private static boolean rewriteNode(Node node, List<Pattern> patterns, List<String> targets) {
		boolean changed = false;
		if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
			String text = node.getNodeValue();
			String rewritten = rewrite(text, patterns, targets);
			if (!rewritten.equals(text)) {
				node.setNodeValue(rewritten);
				changed = true;
			}
			return changed;
		}
		NamedNodeMap attributes = node.getAttributes();
		if (attributes != null) for (int i = 0; i < attributes.getLength(); i++) {
			Node attribute = attributes.item(i);
			String rewritten = rewrite(attribute.getNodeValue(), patterns, targets);
			if (!rewritten.equals(attribute.getNodeValue())) {
				attribute.setNodeValue(rewritten);
				changed = true;
			}
		}
		for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling())
			changed |= rewriteNode(child, patterns, targets);
		return changed;
	}

	private static String rewrite(String value, List<Pattern> patterns, List<String> targets) {
		String result = value;
		for (int i = 0; i < patterns.size(); i++) result = patterns.get(i).matcher(result).replaceAll(targets.get(i));
		return result;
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
