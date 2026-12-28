#!/usr/bin/env python3
# MIT License
# Copyright (c) 2026 microProject
"""Locate matching Java fragments in the 1.9.8 tree and current production code.

Matches are review leads. Shared ancestry, vendored code and conventional Java
idioms can all produce matches. Short or edited fragments can be missed.
"""
import argparse
import csv
import io
from pathlib import Path
import re
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
BASE = "ea2f9e6edd9040e8edc86f0bb058bb68d323666a"
WINDOW = 50
STRIDE = 10
TOKEN = re.compile(
	r'(?P<skip>//[^\n]*|/\*.*?\*/|^[ \t]*(?:package|import)\s+[^;]*;)'
	r'|"""(?:\\.|[^\\])*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[\w$]+|[^\s]',
	re.DOTALL | re.MULTILINE,
)


def tokenize(data):
	text = data.decode("utf-8-sig", errors="replace").replace("\r\n", "\n")
	tokens, lines = [], []
	pos, line = 0, 1
	for match in TOKEN.finditer(text):
		if match.lastgroup == "skip":
			continue
		line += text.count("\n", pos, match.start())
		pos = match.start()
		word = match[0]
		tokens.append(sys.intern("microproject" if word == "projectlibre1" else word))
		lines.append(line)
	return tokens, lines


def sources(revision):
	if revision is None:
		for path in sorted(ROOT.glob("modules/*/src/main/java/**/*.java")):
			yield path.relative_to(ROOT).as_posix(), path.read_bytes()
		return
	pattern = "*.java" if revision == BASE else "modules/*/src/main/java/*.java"
	archive = subprocess.check_output(
		["git", "archive", "--format=zip", revision, "--", pattern], cwd=ROOT)
	with zipfile.ZipFile(io.BytesIO(archive)) as files:
		for name in sorted(files.namelist()):
			if name.endswith(".java"):
				yield name, files.read(name)


def index_baseline():
	index, files = {}, {}
	for path, data in sources(BASE):
		tokens, lines = tokenize(data)
		files[path] = tokens, lines
		for offset in range(0, len(tokens) - WINDOW + 1, STRIDE):
			key = hash(tuple(tokens[offset:offset + WINDOW]))
			# Skip ambiguous windows. Each surviving hit is checked token by token.
			index[key] = None if key in index else (path, offset)
	return index, files


def matches(data, index, files):
	tokens, lines = tokenize(data)
	best = {}
	for pos in range(len(tokens) - WINDOW + 1):
		hit = index.get(hash(tuple(tokens[pos:pos + WINDOW])))
		if hit is None:
			continue
		path, offset = hit
		original, old_lines = files[path]
		if tokens[pos:pos + WINDOW] != original[offset:offset + WINDOW]:
			continue
		if path in best and pos + WINDOW <= best[path][1]:
			continue
		left, right = 0, WINDOW
		while left < min(pos, offset) and tokens[pos-left-1] == original[offset-left-1]:
			left += 1
		while (pos + right < len(tokens) and offset + right < len(original)
				and tokens[pos+right] == original[offset+right]):
			right += 1
		if path not in best or left + right > best[path][0]:
			best[path] = (left + right, pos + right, lines[pos-left], lines[pos+right-1],
					old_lines[offset-left], old_lines[offset+right-1])
	for path, (size, _, start, end, old_start, old_end) in sorted(best.items()):
		yield path, size, start, end, old_start, old_end


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument("--revision", help="Compare a local commit instead of the working tree")
	parser.add_argument("--output", type=Path, default=ROOT / "build/reports/inherited-java.csv")
	args = parser.parse_args()
	index, files = index_baseline()
	scanned = matched = 0
	rows = []
	for path, data in sources(args.revision):
		scanned += 1
		found = list(matches(data, index, files))
		matched += bool(found)
		rows.extend((path, *hit) for hit in found)
	args.output.parent.mkdir(parents=True, exist_ok=True)
	with args.output.open("w", encoding="utf-8", newline="") as out:
		writer = csv.writer(out)
		writer.writerow(["current_path", "baseline_path", "matching_tokens", "current_start",
				"current_end", "baseline_start", "baseline_end"])
		writer.writerows(sorted(rows, key=lambda row: -row[2]))
	print(f"{len(files)} baseline files, {scanned} scanned, {matched} candidates, {len(rows)} pairs")


if __name__ == "__main__":
	main()
