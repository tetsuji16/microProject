/*
 * MIT License
 * Copyright (c) 2027 microProject
 * Research-only independent PDFBox structure/ToUnicode extraction.
 */
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureNode;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDMarkedContentReference;
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDMarkedContent;
import org.apache.pdfbox.text.PDFMarkedContentExtractor;
import org.apache.pdfbox.text.TextPosition;

/**
 * Traverse the actual PDF structure using a second independent parser.
 * Each marked sequence's text comes from actual displayed glyph TextPositions
 * and ToUnicode (not /ActualText, source ledger, or expected fixture).
 * No position-based sorting, bidi reversal, whitespace repair or normalization.
 */
public final class MarkedLogicalProbe {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected artifact directory");
        Path root = Path.of(args[0]);
        try (var paths = Files.list(root)) {
            for (Path pdf : paths.filter(p -> p.getFileName().toString().contains("-CID_RTL_TAGGED") &&
                    p.toString().endsWith(".pdf")).sorted().toList()) {
                String filename = pdf.getFileName().toString();
                Path output = pdf.resolveSibling(filename + ".pdfbox-structure.txt");
                try {
                    String text = extract(pdf);
                    // Expected is used only for the independent pass/fail comparison.
                    Path expectedFile = root.resolve(filename.substring(0, filename.indexOf("-CID_")) + ".expected.txt");
                    String expected = Files.readString(expectedFile, StandardCharsets.UTF_8);
                    if (!expected.endsWith("\n")) throw new IllegalStateException("Expected fixture framing missing");
                    expected = expected.substring(0, expected.length() - 1);
                    Files.writeString(output, text, StandardCharsets.UTF_8);
                    System.out.println("PDFBOX STRUCTURE " + filename + " exact=" + text.equals(expected) +
                        " actual=[" + text + "] codepoints=" + text.codePoints().mapToObj(c ->
                        String.format("U+%04X", c)).toList());
                } catch (Exception failure) {
                    Files.writeString(pdf.resolveSibling(filename + ".pdfbox-structure.error.txt"),
                        failure.toString(), StandardCharsets.UTF_8);
                    System.err.println("PDFBOX STRUCTURE " + filename + " failed: " + failure);
                }
            }
        }
    }

    private static String extract(Path pdf) throws Exception {
        try (var doc = Loader.loadPDF(pdf.toFile())) {
            if (doc.getNumberOfPages() != 1) throw new IllegalArgumentException("Expected one page");
            var page = doc.getPage(0);
            var extractor = new PDFMarkedContentExtractor();
            extractor.setSuppressDuplicateOverlappingText(false);
            extractor.processPage(page);
            Map<Integer, String> byId = new HashMap<>();
            for (PDMarkedContent content : extractor.getMarkedContents()) collect(content, byId);
            var tree = doc.getDocumentCatalog().getStructureTreeRoot();
            if (tree == null) throw new IllegalArgumentException("No structure tree");
            Set<Integer> seen = new HashSet<>();
            var result = new StringBuilder();
            walk(tree, byId, seen, result);
            if (!seen.equals(byId.keySet())) throw new IllegalArgumentException("Structure/marked content coverage mismatch");
            return result.toString();
        }
    }

    private static void collect(PDMarkedContent content, Map<Integer, String> byId) {
        int mcid = content.getMCID();
        var directText = new StringBuilder();
        for (Object item : content.getContents()) {
            if (item instanceof TextPosition position) {
                if (position.getUnicode() == null) throw new IllegalArgumentException("Glyph Unicode missing");
                directText.append(position.getUnicode());
            } else if (item instanceof PDMarkedContent child) collect(child, byId);
            else throw new IllegalArgumentException("Unexpected marked item");
        }
        if (mcid >= 0) {
            if (byId.putIfAbsent(mcid, directText.toString()) != null)
                throw new IllegalArgumentException("Duplicate MCID " + mcid);
        } else if (!directText.isEmpty()) throw new IllegalArgumentException("Unreferenced painted text");
    }

    private static void walk(PDStructureNode node, Map<Integer, String> byId, Set<Integer> seen, StringBuilder out) {
        for (Object child : node.getKids()) {
            if (child instanceof PDStructureNode childNode) walk(childNode, byId, seen, out);
            else if (child instanceof Integer id) append(id, byId, seen, out);
            else if (child instanceof PDMarkedContentReference ref) append(ref.getMCID(), byId, seen, out);
            else throw new IllegalArgumentException("Unexpected structure kid " + child);
        }
    }

    private static void append(int id, Map<Integer, String> byId, Set<Integer> seen, StringBuilder out) {
        if (!byId.containsKey(id) || !seen.add(id)) throw new IllegalArgumentException("Invalid or repeated MCID " + id);
        out.append(byId.get(id));
    }
}
