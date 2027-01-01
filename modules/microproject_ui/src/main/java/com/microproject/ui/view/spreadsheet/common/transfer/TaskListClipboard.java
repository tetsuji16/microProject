/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.spreadsheet.common.transfer;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Inspects a bounded clipboard *selection*, never the page at its source URL. */
final class TaskListClipboard {
    private TaskListClipboard() {}
    sealed interface Content permits Plain, Outline, Unavailable {}
    enum Plain implements Content { INSTANCE }
    enum Unavailable implements Content { INSTANCE }
    record Outline(List<ExplicitHtmlTaskList.Item> roots) implements Content {
        Outline { roots = List.copyOf(roots); }
    }

    static DataFlavor htmlFlavor(DataFlavor[] offered) {
        // Fragment selection is preferable to the entire surrounding Office document.
        for (String region : List.of("selection", "fragment", "all", "")) {
            var candidates = new ArrayList<DataFlavor>();
            for (var f : offered) {
                if (!f.isMimeTypeEqual("text/html") || !f.isFlavorTextType()) continue;
                String document = f.getParameter("document");
                if (region.equalsIgnoreCase(document == null ? "" : document)) candidates.add(f);
            }
            if (!candidates.isEmpty()) return DataFlavor.selectBestTextFlavor(candidates.toArray(DataFlavor[]::new));
        }
        return null;
    }

    static Content read(Transferable clipboard, DataFlavor flavor) {
        if (flavor == null) return Plain.INSTANCE;
        try (Reader in = flavor.getReaderForText(clipboard)) {
            var text = new StringBuilder();
            var block = new char[4096];
            int n;
            while ((n = in.read(block, 0, Math.min(block.length, ExplicitHtmlTaskList.MAX_BYTES - text.length() + 1))) != -1) {
                if (n == 0) return Unavailable.INSTANCE;
                if (text.length() + n > ExplicitHtmlTaskList.MAX_BYTES)
                    return startsWithPlainTable(text) ? Plain.INSTANCE : Unavailable.INSTANCE;
                text.append(block, 0, n);
            }
            String source = text.toString();
            if (source.getBytes(StandardCharsets.UTF_8).length > ExplicitHtmlTaskList.MAX_BYTES)
                return startsWithPlainTable(source) ? Plain.INSTANCE : Unavailable.INSTANCE;
            if (!containsOutlineTag(source)) return Plain.INSTANCE;
            // A tolerant parser is never allowed to manufacture the hierarchy or invent end tags.
            return new Outline(ExplicitHtmlTaskList.parse(new StringReader(source)));
        } catch (UnsupportedFlavorException | IOException | IllegalArgumentException refused) {
            return Unavailable.INSTANCE;
        }
    }

    // An oversized unambiguous table is not an outline. Its ordinary text/TSV transfer
    // remains available without buffering or scanning any more of the HTML stream.
    private static boolean startsWithPlainTable(CharSequence source) {
        int p = 0;
        while (p < source.length() && Character.isWhitespace(source.charAt(p))) p++;
        if (p + 6 >= source.length()) return false;
        for (char c : "<table".toCharArray()) if (Character.toLowerCase(source.charAt(p++)) != c) return false;
        return Character.isWhitespace(source.charAt(p)) || source.charAt(p) == '>';
    }

    /** A bounded linear tag scan for routing only. No DOM, entity resolution, markup rendering or nesting stack. */
    private static boolean containsOutlineTag(String s) {
        int i = 0, tables = 0;
        String raw = null;
        while ((i = s.indexOf('<', i)) >= 0) {
            int p = i + 1;
            if (raw == null && s.startsWith("<!--", i)) {
                int end = s.indexOf("-->", p + 3);
                if (end < 0) break;
                i = end + 3; continue;
            }
            boolean close = p < s.length() && s.charAt(p) == '/';
            if (close) p++;
            int start = p;
            while (p < s.length() && nameCharacter(s.charAt(p))) p++;
            if (p == start || p < s.length() && !(Character.isWhitespace(s.charAt(p)) || s.charAt(p) == '/' || s.charAt(p) == '>')) {
                i++; continue;
            }
            int length = p - start;
            boolean table = length == 5 && s.regionMatches(true,start,"table",0,5);
            if (raw != null) {
                if (!close || length != raw.length() || !s.regionMatches(true,start,raw,0,length)) { i++; continue; }
                raw = null;
            } else if (table) {
                if (close) tables = Math.max(0,tables - 1);
                else tables++;
            } else if (tables == 0 && length == 2 && (s.regionMatches(true,start,"ul",0,2)
                        || s.regionMatches(true,start,"ol",0,2) || s.regionMatches(true,start,"li",0,2))) {
                return true; // even malformed lists are sent to the strict parser, not silently flattened
            } else if (!close && (length == 6 && s.regionMatches(true,start,"script",0,6)
                        || length == 5 && s.regionMatches(true,start,"style",0,5))) {
                raw = s.substring(start,p);
            }
            char quote = 0;
            for (;p < s.length();p++) {
                char c=s.charAt(p);
                if (quote != 0) { if (quote == c) quote=0; }
                else if (c == '\'' || c == '"') quote=c;
                else if (c == '>') break;
            }
            i = Math.min(p + 1,s.length());
        }
        return false;
    }

    private static boolean nameCharacter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == ':';
    }
}
