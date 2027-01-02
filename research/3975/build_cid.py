#!/usr/bin/env python3
"""QA-only synthetic Type0/CIDFontType2 subset; no product dependency or release."""
import argparse
import base64
import io
import pathlib
import zlib
from dataclasses import dataclass
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.pens.cu2quPen import Cu2QuPen
from fontTools.ttLib import TTFont

FIXTURES = ("ar", "ar-mixed", "hi", "hi-mixed", "th", "th-mixed")
POINTS = 22
X = 36
Y = 46

@dataclass
class Cluster:
    start: int
    end: int
    level: int
    x: float
    advance: float
    text: str
    path: str
    cid: int = 0
    units_x: int = 0
    units_width: int = 0

def read_rows(file):
    result = []
    for line in file.read_text(encoding="utf-8").splitlines():
        a, b, level, x, width, logical, path = line.split("\t")
        result.append(Cluster(int(a), int(b), int(level), float(x), float(width),
                              base64.b64decode(logical, validate=True).decode("utf-8"), path))
    return result

def validate(rows, expected):
    # Never normalize source. Java indices are UTF16; these fixtures are BMP,
    # but correctly count UTF16 units if more samples include supplementary chars.
    offset = 0
    for row in sorted(rows, key=lambda r: r.start):
        if row.start != offset or row.end - row.start != len(row.text.encode("utf-16-be")) // 2:
            raise ValueError("source interval gap or inconsistent Unicode length")
        offset = row.end
    if "".join(r.text for r in sorted(rows, key=lambda r: r.start)) != expected:
        raise ValueError("source changed")
    visual = sorted(rows, key=lambda r: r.x)
    last = 0.0
    for i, row in enumerate(visual):
        if abs(row.x - last) > .12 or row.advance < 0:
            raise ValueError("visual gap or invalid advance")
        next_x = visual[i+1].x if i+1 < len(visual) else row.x + row.advance
        row.units_x = round(row.x)
        row.units_width = round(next_x) - row.units_x
        if row.units_width < 0:
            raise ValueError("negative rounded advance")
        last = row.x + row.advance
    for cid, row in enumerate(sorted(rows, key=lambda r: r.start), 1):
        row.cid = cid
    if len(rows) > 255:
        raise ValueError("bounded diagnostic glyph count exceeded")
    return visual

def glyph_from_path(path):
    tt = TTGlyphPen(None)
    # Same actual TrueType source outline; if a Java path exposes cubic segments,
    # convert to quadratic tolerance <=0.25/1000 em (~0.006 pt at 22pt).
    pen = Cu2QuPen(tt, max_err=0.25, reverse_direction=False)
    for contour in path.split(";") if path else []:
        tokens = contour.split()
        name = tokens[0]
        values = [float(v) for v in tokens[1:]]
        points = list(zip(values[::2], values[1::2]))
        if name == "M": pen.moveTo(points[0])
        elif name == "L": pen.lineTo(points[0])
        elif name == "Q": pen.qCurveTo(*points)
        elif name == "C": pen.curveTo(*points)
        elif name == "Z": pen.closePath()
        else: raise ValueError("unknown glyph outline command")
    return tt.glyph()

def build_font(rows, identifier):
    order = [".notdef"] + [f"c{r.cid:04d}" for r in rows]
    if [r.cid for r in rows] != list(range(1, len(rows) + 1)):
        raise ValueError("CID not equal to intended GID")
    glyphs = {".notdef": TTGlyphPen(None).glyph()}
    metrics = {".notdef": (0, 0)}
    cmap = {}
    for row in rows:
        name = f"c{row.cid:04d}"
        glyph = glyph_from_path(row.path)
        glyphs[name] = glyph
        coords = getattr(glyph, "coordinates", [])
        left = min((p[0] for p in coords), default=0)
        metrics[name] = (row.units_width, int(left))
        cmap[0xE000 + row.cid] = name
    fb = FontBuilder(1000, isTTF=True)
    fb.setupGlyphOrder(order)
    fb.setupCharacterMap(cmap)
    fb.setupGlyf(glyphs)
    fb.setupHorizontalMetrics(metrics)
    fb.setupHorizontalHeader(ascent=1200, descent=-400)
    fb.setupNameTable({"familyName": identifier, "styleName": "Regular",
                       "uniqueFontIdentifier": identifier + " research",
                       "fullName": identifier, "psName": identifier,
                       "version": "Version 0.1"})
    fb.font["name"].setName("Derived subset outlines from pinned SIL OFL Noto faces; research only.", 0, 3, 1, 0x409)
    fb.font["name"].setName("SIL Open Font License 1.1; see OFL.txt in evidence.", 13, 3, 1, 0x409)
    fb.font["name"].setName("https://openfontlicense.org/", 14, 3, 1, 0x409)
    fb.setupOS2(sTypoAscender=1200, sTypoDescender=-400,
                usWinAscent=1600, usWinDescent=600, fsType=0)
    fb.setupPost(keepGlyphNames=True)
    fb.setupMaxp()
    raw = io.BytesIO()
    fb.save(raw)
    font = raw.getvalue()
    check = TTFont(io.BytesIO(font))
    if check.getGlyphOrder() != order:
        raise ValueError("synthetic font GID mapping changed")
    for row in rows:
        if check["hmtx"].metrics[f"c{row.cid:04d}"][0] != row.units_width:
            raise ValueError("synthetic font width changed")
    head = check["head"]
    bbox = [head.xMin, head.yMin, head.xMax, head.yMax]
    return font, bbox

class PDF:
    def __init__(self):
        self.objects = []
    def add(self, value=b""):
        self.objects.append(value.encode("ascii") if isinstance(value, str) else value)
        return len(self.objects)
    def set(self, i, value):
        self.objects[i-1] = value.encode("ascii")
    def stream(self, data, extra=""):
        compressed = zlib.compress(data)
        return self.add(f"<< /Length {len(compressed)} /Filter /FlateDecode {extra} >>\nstream\n".encode("ascii")
                        + compressed + b"\nendstream")
    def save(self, target):
        body = bytearray(b"%PDF-1.7\n%\xe2\xe3\xcf\xd3\n")
        offsets = [0]
        for i, obj in enumerate(self.objects, 1):
            offsets.append(len(body))
            body.extend(f"{i} 0 obj\n".encode("ascii") + obj + b"\nendobj\n")
        xref = len(body)
        body.extend(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode("ascii"))
        for offset in offsets[1:]:
            body.extend(f"{offset:010d} 00000 n \n".encode("ascii"))
        body.extend(f"trailer\n<< /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode("ascii"))
        target.write_bytes(body)

def hx(s): return s.encode("utf-16-be").hex().upper()
def code(cid): return f"{cid:04X}"

def visual_bidi_groups(visual):
    groups = []
    for row in visual:
        if groups:
            last = groups[-1][-1]
            adjacent = last.start == row.end if row.level & 1 else last.end == row.start
            if last.level == row.level and adjacent:
                groups[-1].append(row)
                continue
        groups.append([row])
    return groups

def add_structure(pdf, page, logical, expected, variant):
    # Each MCID is unique and bound through the page's StructParents number
    # tree. K is logical cluster order even when the physical stream is visual.
    root = pdf.add()
    document = pdf.add()
    paragraph = pdf.add()
    spans = [pdf.add() for row in logical]
    references = " ".join(f"{ref} 0 R" for ref in spans)
    parent_tree = pdf.add(f"<< /Nums [0 [{references}]] >>")
    pdf.set(root, f"<< /Type /StructTreeRoot /K [{document} 0 R] /ParentTree {parent_tree} 0 R /ParentTreeNextKey 1 >>")
    pdf.set(document, f"<< /Type /StructElem /S /Document /P {root} 0 R /K [{paragraph} 0 R] /Lang (ar) >>")
    actual = f" /ActualText <FEFF{hx(expected)}>" if variant == "CID_RTL_TAGGED_ACTUAL" else ""
    pdf.set(paragraph, f"<< /Type /StructElem /S /P /P {document} 0 R /Pg {page} 0 R /Lang (ar) "
            f"/A << /O /Layout /WritingMode /RlTb >> /K [{references}]{actual} >>")
    for row, ref in zip(logical, spans):
        pdf.set(ref, f"<< /Type /StructElem /S /Span /P {paragraph} 0 R /Pg {page} 0 R /K {row.cid-1} >>")
    return root

def make_pdf(target, rows, expected, visual, variant):
    # Font IDs are synthetic, not the original reserved font family names.
    identifier = "MPResearchCluster" + target.stem.replace("-", "").replace("_", "")
    logical = sorted(rows, key=lambda r: r.start)
    font, bbox = build_font(logical, identifier)
    pdf = PDF()
    catalog, pages = pdf.add(), pdf.add()
    ff = pdf.stream(font, f"/Length1 {len(font)}")
    descriptor = pdf.add(f"<< /Type /FontDescriptor /FontName /{identifier} /Flags 4 "
                         f"/FontBBox [{' '.join(str(x) for x in bbox)}] /ItalicAngle 0 /Ascent 1200 "
                         f"/Descent -400 /CapHeight 700 /StemV 80 /FontFile2 {ff} 0 R >>")
    widths = " ".join(str(r.units_width) for r in logical)
    descendant = pdf.add(f"<< /Type /Font /Subtype /CIDFontType2 /BaseFont /{identifier} "
                         f"/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> "
                         f"/FontDescriptor {descriptor} 0 R /CIDToGIDMap /Identity /DW 1000 /W [1 [{widths}]] >>")
    cmap = ["/CIDInit /ProcSet findresource begin", "12 dict begin", "begincmap",
            "/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def",
            "/CMapName /MPResearchUnicode def", "/CMapType 2 def",
            "1 begincodespacerange", "<0000> <FFFF>", "endcodespacerange"]
    for i in range(0, len(logical), 100):
        group = logical[i:i+100]
        cmap.append(f"{len(group)} beginbfchar")
        for row in group:
            cmap.append(f"<{code(row.cid)}> <{hx(row.text)}>")
        cmap.append("endbfchar")
    cmap += ["endcmap", "CMapName currentdict /CMap defineresource pop", "end", "end"]
    uni = pdf.stream("\n".join(cmap).encode("ascii"))
    type0 = pdf.add(f"<< /Type /Font /Subtype /Type0 /BaseFont /{identifier} /Encoding /Identity-H "
                    f"/DescendantFonts [{descendant} 0 R] /ToUnicode {uni} 0 R >>")
    # Natural advance is identical in PDF /W and TrueType hmtx. Cumulative
    # visual starts are rounded once, not per-cluster. No extra spaces, no
    # separate helper glyphs, no guessed inversions of logical Unicode.
    commands = []
    tagged = variant.startswith("CID_RTL_TAGGED")
    if variant == "CID_CLUSTER_WHOLE":
        commands.append(f"/Span << /ActualText <FEFF{hx(expected)}> >> BDC")
    commands += ["BT", f"/F1 {POINTS} Tf"]
    if variant in ("CID_CLUSTER_LOGICAL", "CID_RTL_TAGGED_LOGICAL"):
        # Logical stream order and absolute physical positions, same font widths.
        for row in logical:
            xpos = X + row.units_x * POINTS / 1000
            if tagged: commands.append(f"/Span << /MCID {row.cid-1} >> BDC")
            commands += [f"1 0 0 1 {xpos:.6f} {Y} Tm", f"<{code(row.cid)}> Tj"]
            if tagged: commands.append("EMC")
    elif variant in ("CID_RTL_REVERSED", "CID_RTL_RUN_ACTUAL"):
        commands.append(f"1 0 0 1 {X} {Y} Tm")
        for group in visual_bidi_groups(visual):
            if variant == "CID_RTL_REVERSED" and group[0].level & 1:
                # Only visual-reversed character-code sequences, not digits/LTR.
                commands.append("/ReversedChars BMC")
            elif variant == "CID_RTL_RUN_ACTUAL":
                logical_text = "".join(r.text for r in sorted(group, key=lambda r: r.start))
                commands.append(f"/Span << /ActualText <FEFF{hx(logical_text)}> >> BDC")
            commands.append(f"<{''.join(code(r.cid) for r in group)}> Tj")
            if variant == "CID_RTL_RUN_ACTUAL" or group[0].level & 1:
                commands.append("EMC")
    elif tagged:
        commands.append(f"1 0 0 1 {X} {Y} Tm")
        for row in visual:
            commands += [f"/Span << /MCID {row.cid-1} >> BDC", f"<{code(row.cid)}> Tj", "EMC"]
    else:
        commands += [f"1 0 0 1 {X} {Y} Tm", f"<{''.join(code(r.cid) for r in visual)}> Tj"]
    commands.append("ET")
    if variant == "CID_CLUSTER_WHOLE": commands.append("EMC")
    content = pdf.stream("\n".join(commands).encode("ascii"))
    page = pdf.add()
    structure = add_structure(pdf, page, logical, expected, variant) if tagged else None
    page_tags = " /StructParents 0 /Tabs /S" if tagged else ""
    pdf.set(page, f"<< /Type /Page /Parent {pages} 0 R /MediaBox [0 0 480 110] "
                  f"/Resources << /Font << /F1 {type0} 0 R >> >> /Contents {content} 0 R{page_tags} >>")
    catalog_tags = f" /MarkInfo << /Marked true >> /StructTreeRoot {structure} 0 R /Lang (ar)" if tagged else ""
    pdf.set(catalog, f"<< /Type /Catalog /Pages {pages} 0 R{catalog_tags} >>")
    pdf.set(pages, f"<< /Type /Pages /Kids [{page} 0 R] /Count 1 >>")
    pdf.save(target)
    # Preserve exact mapping and advance ledger in logs for every candidate.
    print(target.name, "font bytes", len(font), "clusters", len(rows), "PDF bytes", target.stat().st_size)
    for row in logical:
        print(f"CID {row.cid} x={row.units_x} advance={row.units_width} Unicode={hx(row.text)}")

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("artifacts", type=pathlib.Path)
    args = ap.parse_args()
    for sample in FIXTURES:
        expected = (args.artifacts / (sample + ".expected.txt")).read_text(encoding="utf-8").rstrip("\r\n\f")
        variants = ("CID_CLUSTER_VISUAL",)
        if sample.startswith("ar"):
            variants += ("CID_CLUSTER_LOGICAL", "CID_CLUSTER_WHOLE", "CID_LINE",
                         "CID_RTL_REVERSED", "CID_RTL_RUN_ACTUAL", "CID_RTL_TAGGED_VISUAL",
                         "CID_RTL_TAGGED_ACTUAL", "CID_RTL_TAGGED_LOGICAL")
        for variant in variants:
            target = args.artifacts / (sample + "-" + variant + ".pdf")
            try:
                source = args.artifacts / (sample + (".line.tsv" if variant == "CID_LINE" else ".clusters.tsv"))
                rows = read_rows(source)
                visual = validate(rows, expected)
                make_pdf(target, rows, expected, visual, variant)
            except Exception as exc:
                target.unlink(missing_ok=True)
                target.with_suffix(".error.txt").write_text(repr(exc), encoding="utf-8")
                print(target.name, "ERROR", repr(exc))
if __name__ == "__main__":
    main()
