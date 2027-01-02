#!/usr/bin/env python3
"""Research-only independent PDF extraction/rendering receipts, never a product gate."""
import argparse
import csv
import hashlib
import json
import pathlib
import subprocess
import sys
import unicodedata

FIXTURES = ("ar", "ar-mixed", "hi", "hi-mixed", "th", "th-mixed")
RTL_VARIANTS = ("CID_CLUSTER_VISUAL", "CID_CLUSTER_LOGICAL", "CID_CLUSTER_WHOLE", "CID_LINE",
                "CID_RTL_REVERSED", "CID_RTL_RUN_ACTUAL", "CID_RTL_TAGGED_VISUAL",
                "CID_RTL_TAGGED_ACTUAL", "CID_RTL_TAGGED_LOGICAL")
LTR_VARIANTS = ("CID_CLUSTER_VISUAL",)


def run(argv, *, cwd=None):
    return subprocess.run([str(x) for x in argv], cwd=cwd, check=True,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=90)

def as_text(data):
    # Only remove file/page framing after the one expected logical line.
    # Do NOT strip bidi controls, reorder, insert spaces, casefold, or normalize.
    return data.decode("utf-8", errors="strict").rstrip("\r\n\f")

def receipt(text, expected):
    return {
        "exact": text == expected,
        "nfc_equal_diagnostic": unicodedata.normalize("NFC", text) == unicodedata.normalize("NFC", expected),
        "actual": text,
        "actual_codepoints": ["U+%04X" % ord(c) for c in text],
        "expected_codepoints": ["U+%04X" % ord(c) for c in expected],
    }

def ink_metrics(reference, rendered):
    # Diagnostic geometric comparison only: different font hinting/rasterization
    # can change individual edge pixels. No text can be hidden/rewritten.
    from PIL import Image, ImageChops, ImageFilter
    def mask(path):
        with Image.open(path) as image:
            return image.convert("L").point(lambda n: 255 if n < 128 else 0)
    a, b = mask(reference), mask(rendered)
    if a.size != b.size:
        raise ValueError(f"render dimensions differ: {a.size} != {b.size}")
    ab, bb = a.getbbox(), b.getbbox()
    if not ab or not bb:
        raise ValueError("empty visible text ink")
    aa, ba = a.histogram()[255], b.histogram()[255]
    near_a = ImageChops.multiply(a, b.filter(ImageFilter.MaxFilter(5))).histogram()[255]
    near_b = ImageChops.multiply(b, a.filter(ImageFilter.MaxFilter(5))).histogram()[255]
    return {"size": a.size, "reference_bbox": ab, "pdf_bbox": bb,
            "bbox_delta": [v-u for u,v in zip(ab,bb)],
            "reference_ink_within_2px": near_a / aa, "pdf_ink_within_2px": near_b / ba}

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("artifacts", type=pathlib.Path)
    parser.add_argument("--pdfjs", required=True, type=pathlib.Path,
                        help="Local preinstalled pdfjs-dist legacy/build/pdf.mjs; no fetch")
    args = parser.parse_args()
    root = args.artifacts.resolve(strict=True)
    pdfjs = args.pdfjs.resolve(strict=True)
    expected = {n: as_text((root / (n + ".expected.txt")).read_bytes()) for n in FIXTURES}
    helper = pathlib.Path(__file__).with_name("pdfjs-extract.mjs").resolve(strict=True)
    result = {}
    # Tool version receipts; no downloads or hidden dependency changes.
    versions = {}
    for name, argv in {"poppler": ["pdftotext", "-v"], "mutool": ["mutool", "-v"],
                       "node": ["node", "--version"]}.items():
        try:
            process = run(argv)
            versions[name] = (process.stdout + process.stderr).decode("utf-8", "replace")
        except Exception as exc:
            versions[name] = repr(exc)
    (root / "tool-versions.json").write_text(json.dumps(versions, ensure_ascii=False, indent=2), encoding="utf-8")
    for sample in FIXTURES:
        for variant in (RTL_VARIANTS if sample.startswith("ar") else LTR_VARIANTS):
            stem = sample + "-" + variant
            document = root / (stem + ".pdf")
            row = {"sample": sample, "variant": variant, "exists": document.is_file(),
                   "visual_review": "UNMEASURED"}
            result[stem] = row
            if not document.is_file():
                row["error"] = "PDF not produced"
                continue
            row["bytes"] = document.stat().st_size
            row["sha256"] = hashlib.sha256(document.read_bytes()).hexdigest()
            for engine, command in {
                "poppler-raw": ["pdftotext", "-enc", "UTF-8", "-raw", document, "-"],
                "poppler-default": ["pdftotext", "-enc", "UTF-8", document, "-"],
                "mupdf": ["mutool", "draw", "-F", "txt", "-o", "-", document, "1"],
                "pdfjs": ["node", helper, pdfjs, document],
            }.items():
                try:
                    output = run(command)
                    if engine == "pdfjs":
                        parsed = json.loads(output.stdout.decode("utf-8", errors="strict"))
                        row["pdfjs_items"] = parsed["items"]
                        row["pdfjs_version"] = parsed["version"]
                        row["pdfjs_structure"] = parsed.get("structure")
                        actual = parsed["text"]
                    else:
                        actual = as_text(output.stdout)
                    row[engine] = receipt(actual, expected[sample])
                    (root / (stem + "-" + engine + ".txt")).write_text(actual, encoding="utf-8")
                except Exception as exc:
                    row[engine] = {"exact": False, "error": repr(exc)}
            if variant.startswith("CID_RTL_TAGGED"):
                try:
                    structural = run(["pdfinfo", "-struct-text", document])
                    row["poppler_structure"] = structural.stdout.decode("utf-8", "strict")
                    (root / (stem + "-structure.txt")).write_text(row["poppler_structure"], encoding="utf-8")
                except Exception as exc:
                    row["poppler_structure_error"] = repr(exc)
            for engine, command, image_name in (
                ("poppler", ["pdftoppm", "-f", "1", "-l", "1", "-r", "144", "-png",
                             "-singlefile", document, root / (stem + "-POPPLER")], stem + "-POPPLER.png"),
                ("mupdf", ["mutool", "draw", "-r", "144", "-o", root / (stem + "-MUPDF.png"),
                           document, "1"], stem + "-MUPDF.png"),
            ):
                try:
                    run(command)
                    image = root / image_name
                    if not image.is_file() or image.stat().st_size == 0:
                        raise RuntimeError("render output missing")
                    row[engine + "_render"] = {"png": image_name, "bytes": image.stat().st_size,
                                               "sha256": hashlib.sha256(image.read_bytes()).hexdigest()}
                    reference = root / (sample + ("-AWT-composite.png" if variant.startswith(("COMPOSITE", "CID")) else "-AWT.png"))
                    try:
                        row[engine + "_render"]["ink_diagnostic"] = ink_metrics(reference, image)
                    except Exception as exc:
                        row[engine + "_render"]["ink_diagnostic_error"] = repr(exc)
                except Exception as exc:
                    row[engine + "_render"] = {"error": repr(exc)}
    (root / "receipts.json").write_text(json.dumps(result, indent=2, ensure_ascii=False), encoding="utf-8")
    engines = ("poppler-raw", "poppler-default", "mupdf", "pdfjs")
    with (root / "matrix.csv").open("w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow(["sample", "variant", *engines, "render_outputs_present", "visual_review"])
        for row in result.values():
            writer.writerow([row["sample"], row["variant"], *[row.get(e, {}).get("exact", False) for e in engines],
                             all("png" in row.get(e + "_render", {}) for e in ("poppler", "mupdf")), "UNMEASURED"])
    for stem, row in result.items():
        print("MATRIX", json.dumps({
            "id": stem, "exists": row["exists"],
            "extract": {engine: {k: value for k, value in row.get(engine, {}).items()
                                  if k in ("exact", "actual", "actual_codepoints", "error")}
                        for engine in engines},
            "render": {engine: row.get(engine + "_render", {}) for engine in ("poppler", "mupdf")},
            "pdfjs_structure": row.get("pdfjs_structure"), "poppler_structure": row.get("poppler_structure"),
            "poppler_structure_error": row.get("poppler_structure_error"),
        }, ensure_ascii=False))
    def passes(row):
        return (all(row.get(engine, {}).get("exact", False) for engine in engines)
                and all("png" in row.get(engine + "_render", {}) for engine in ("poppler", "mupdf")))
    rtl_survivors = [variant for variant in RTL_VARIANTS if all(
        passes(result[sample + "-" + variant]) for sample in FIXTURES if sample.startswith("ar"))]
    ltr_pass = sum(passes(result[sample + "-CID_CLUSTER_VISUAL"]) for sample in FIXTURES if not sample.startswith("ar"))
    print("RTL strict extraction + produced render candidates (NOT visual pass):", rtl_survivors)
    print("LTR regression strict extraction and render outputs:", ltr_pass, "/ 4")
    print("Independent human glyph/position review remains required on AWT/Poppler/MuPDF images.")
    return 0 if rtl_survivors and ltr_pass == 4 else 1

if __name__ == "__main__":
    sys.exit(main())
