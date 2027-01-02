# Issue #3975: isolated complex-text PDF probe (not measured)
This branch stores research source only. The first QA run 53332472219 generated 8 PDFs for ar/hi; the other four samples failed the single-physical-face coverage precondition (Latin U+0041 or digit U+0031). No all-fixture survivor. The second probe adds explicit Noto Sans Latin fallback while retaining earlier routes for covered samples. Do not merge into product branches. No production PR or release changes are proposed.

## Purpose and scope
Compare the existing one-physical-face Graphics2D route (controlled approximation of the report route), direct OpenPDF 4.0.1 GlyphLayoutManager with no ActualText, per-run ActualText, and a whole logical line ActualText span. Additional composite candidates shape contiguous same-face/same-bidi-level extended grapheme clusters, assign visual positions using whole-paragraph Bidi, then emit either visual order, logical order at absolute positions, or logical order plus whole-line ActualText. Same six original logical strings, font size, page dimensions and position. A cluster with no covering font or mixed bidi level is rejected. We deliberately do not change format to raster or emit duplicate invisible text. This does not cover actual ReportPrintable / clipping / multi-page / mixed font routing yet.

The exact [OpenPDF 4.0.1 source, tag commit af1e6465](https://github.com/LibrePDF/OpenPDF/blob/af1e646535e99225e54d7a20e05d86bd31f9680c/openpdf-core/src/main/java/org/openpdf/text/pdf/GlyphLayoutManager.java) provides `loadFont`, `showText`, and `setWriteActualText`. It lays out a physical font through JDK glyph vectors and attempts to divide mixed bidi text into runs. Run-level marked content need not imply logical order across runs; whole-line marked content also needs independent extraction proof. The existing Graphics2D route does not automatically invoke this manager. See also [JDK25 TextLayout](https://docs.oracle.com/en/java/javase/25/docs/api/java.desktop/java/awt/font/TextLayout.html) and [OpenPDF wiki](https://github.com/LibrePDF/OpenPDF/wiki/Accents,-DIN-91379,-non-Latin-scripts).

## Inputs
Use locally available, explicitly selected static TrueType faces for Arabic, Devanagari, Thai, and Latin fallback. Combined physical fonts must cover each extended grapheme cluster without splitting it; a one-face variant is unavailable if its script face lacks any input character. Check source/version and license before use; record these in a separate evidence note. Suggested diagnostic fonts are static OFL Noto script faces if available and licensed, but no fonts are provided or fetched by this probe. It rejects variable fonts, TTC, incomplete glyph sets, and restricted/no-subsetting/bitmap-only embedding flags. Missing coverage is a test setup failure, not a pass. Font size and SHA-256 are recorded, not redistributed.

## Run (unexecuted)
Use JDK25 and the already-used OpenPDF4.0.1 JAR. No dependency change or download is made by the source.

```sh
mkdir -p /tmp/3975-classes
javac -encoding UTF-8 -cp "$OPENPDF_JAR" -d /tmp/3975-classes ComplexScriptProbe.java
java -Djava.awt.headless=true -cp "/tmp/3975-classes:$OPENPDF_JAR" ComplexScriptProbe \
  /tmp/3975-results /path/to/Arabic.ttf /path/to/Devanagari.ttf /path/to/Thai.ttf /path/to/Latin.ttf
python3 compare.py /tmp/3975-results --pdfjs /path/to/local/pdfjs-dist/legacy/build/pdf.mjs
```
Use the platform classpath separator on Windows. Output directory must not exist; no old files are overwritten. For actual version pinning, record SHA-256 of the existing OpenPDF JAR and the local PDF.js module/package, with runtime tool versions and OS. Install nothing automatically.

## Independent evidence and decision
- Each fixture includes a logical expected UTF-8 string and an AWT TextLayout reference PNG at 144dpi. Direct PDFs compare all available variants under the same page geometry. No PDF is successful merely because created.
- Compare visible images from Poppler and MuPDF against shaped AWT reference for logical reading direction, mark placement, conjuncts, mixed digits/currency and clipping; do not apply per-image reordering or shape correction. Record manual verdict and ink/bounding geometry. Antialiasing differences are not a glyph error.
- Extract via Poppler raw and default, MuPDF and PDF.js independently. Strict comparison removes trailing CR/LF/formfeed only, preserving internal spaces, direction controls and combining sequences. NFC is diagnostics only. Save exact codepoints and PDF.js item positions; exact extraction alone is not visual acceptance.
- Probe records bytes and hash per PDF, but performance and actual package delta require later integrated tests. Compare source/report export after selecting a valid candidate, including EN/JA/DE, CJK/LGC, Cairo/Windows path where applicable, long strings, multiple pages, clipping/rotation, mixed physical fonts, safe abort. A standard valid PDF with incomplete extraction is still not a pass. No particular client behavior or native Microsoft Project parity is assumed.
- A broad fix may require explicit cluster-to-CID handling and logical order separate from painted positions, but prior custom-cluster attempts exposed PDF.js whitespace/RTL problems. Do not implement that boundary before candidate evidence.

**Current status:** composite candidate is source-only, not yet compiled or run; the first single-face QA completed but did not establish a passing candidate. No visual, extraction, license-of-specific-font, performance or release claim. Existing JDK and OpenPDF dependencies are intended to keep package delta zero; this is a design constraint, not measured size evidence.
