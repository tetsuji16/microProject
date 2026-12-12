#!/usr/bin/env python3
# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Check the document types declared by a generated macOS app image (#2267).

Reads Contents/Info.plist from a microProject.app directory or from a ZIP that
contains one, and requires that the app declares exactly the MPO document type,
keeps its existing bundle identifier, and does not claim any other extension.
The file is only read; nothing in the app or the archive is changed.
"""

from __future__ import annotations

import argparse
import hashlib
import plistlib
import sys
import zipfile
from pathlib import Path

EXPECTED_BUNDLE_ID = "com.microproject.ui.app"
EXPECTED_EXTENSIONS = {"mpo"}
EXPECTED_MIME_TYPE = "application/vnd.microproject.openproject"
INFO_PLIST = "microProject.app/Contents/Info.plist"


def load_info_plist(path: Path) -> dict:
    if path.is_dir():
        plist = path / "Contents" / "Info.plist"
        with plist.open("rb") as stream:
            return plistlib.load(stream)
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as archive:
            return plistlib.loads(archive.read(INFO_PLIST))
    with path.open("rb") as stream:
        return plistlib.load(stream)


def _type_declarations(info: dict) -> dict[str, dict]:
    declarations: dict[str, dict] = {}
    for key in ("UTExportedTypeDeclarations", "UTImportedTypeDeclarations"):
        for declaration in info.get(key, []) or []:
            identifier = declaration.get("UTTypeIdentifier")
            if identifier:
                declarations[identifier] = declaration
    return declarations


def _as_list(value) -> list:
    if value is None:
        return []
    return list(value) if isinstance(value, (list, tuple)) else [value]


def declared_extensions(info: dict) -> tuple[set[str], set[str]]:
    """Return the extensions and MIME types the app claims as documents."""
    declarations = _type_declarations(info)
    extensions: set[str] = set()
    mime_types: set[str] = set()
    for document in info.get("CFBundleDocumentTypes", []) or []:
        extensions.update(str(e).lower() for e in _as_list(document.get("CFBundleTypeExtensions")))
        mime_types.update(str(m) for m in _as_list(document.get("CFBundleTypeMIMETypes")))
        for content_type in _as_list(document.get("LSItemContentTypes")):
            declaration = declarations.get(content_type)
            if declaration is None:
                continue
            tags = declaration.get("UTTypeTagSpecification", {}) or {}
            extensions.update(str(e).lower() for e in _as_list(tags.get("public.filename-extension")))
            mime_types.update(str(m) for m in _as_list(tags.get("public.mime-type")))
    return extensions, mime_types


def check(info: dict, expected_bundle_id: str = EXPECTED_BUNDLE_ID) -> list[str]:
    problems: list[str] = []
    bundle_id = info.get("CFBundleIdentifier")
    if bundle_id != expected_bundle_id:
        problems.append(f"CFBundleIdentifier is {bundle_id!r}, expected {expected_bundle_id!r}")
    documents = info.get("CFBundleDocumentTypes") or []
    if not documents:
        problems.append("CFBundleDocumentTypes is missing")
    extensions, mime_types = declared_extensions(info)
    if extensions != EXPECTED_EXTENSIONS:
        problems.append(f"declared document extensions are {sorted(extensions)}, expected {sorted(EXPECTED_EXTENSIONS)}")
    if mime_types and mime_types != {EXPECTED_MIME_TYPE}:
        problems.append(f"declared MIME types are {sorted(mime_types)}, expected only {EXPECTED_MIME_TYPE!r}")
    return problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="+", type=Path, help="microProject.app directory, ZIP archive or Info.plist")
    parser.add_argument("--bundle-id", default=EXPECTED_BUNDLE_ID)
    args = parser.parse_args(argv)
    failed = False
    for path in args.paths:
        info = load_info_plist(path)
        problems = check(info, args.bundle_id)
        extensions, _ = declared_extensions(info)
        digest = ""
        if path.is_file():
            digest = " sha256=" + hashlib.sha256(path.read_bytes()).hexdigest()
        if problems:
            failed = True
            for problem in problems:
                print(f"FAIL {path}: {problem}", file=sys.stderr)
        else:
            print(f"OK {path}: CFBundleIdentifier={info.get('CFBundleIdentifier')} "
                  f"document extensions={sorted(extensions)}{digest}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
