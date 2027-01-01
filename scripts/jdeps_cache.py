# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Content-addressed jdeps results for Gradle's compiled source sets."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ARGS = ("--ignore-missing-deps", "-verbose:class", "-filter:none")
FORMAT = 1


def toolchain():
	executable = shutil.which("jdeps")
	if not executable:
		raise OSError("jdeps unavailable")
	path = Path(executable).resolve()
	return str(path), (path.parents[1] / "release").read_text(encoding="utf-8")


def fingerprint(root, tool):
	digest = hashlib.sha256(json.dumps([FORMAT, str(root.resolve()), tool, ARGS]).encode())
	directories = []
	for source in ("main", "test"):
		folder = root / source
		if not folder.is_dir():
			continue
		directories.append(str(folder))
		digest.update(source.encode())
		for path in sorted(folder.rglob("*.class")):
			digest.update(path.relative_to(root).as_posix().encode() + b"\0")
			digest.update(hashlib.sha256(path.read_bytes()).digest())
	if not directories:
		raise ValueError(f"No compiled classes in {root.name}")
	return digest.hexdigest(), directories


def checksum(key, report):
	return hashlib.sha256((key + report).encode()).hexdigest()


def read_report(file, key):
	try:
		data = json.loads(file.read_text(encoding="utf-8"))
		if data["checksum"] == checksum(key, data["report"]):
			return data["report"]
	except (OSError, ValueError, KeyError, TypeError):
		pass
	return None


def write_report(file, key, report):
	file.parent.mkdir(parents=True, exist_ok=True)
	with tempfile.NamedTemporaryFile(dir=file.parent, delete=False, mode="w", encoding="utf-8") as output:
		temp = Path(output.name)
	try:
		temp.write_text(json.dumps(dict(checksum=checksum(key, report), report=report)), encoding="utf-8")
		os.replace(temp, file)
	finally:
		temp.unlink(missing_ok=True)


def reports_for(root, modules):
	tool = toolchain()
	reports = {}
	reused = 0
	inputs = {}
	for module in sorted(modules):
		build = root / f"modules/microproject_{module}/build"
		classes = build / "classes/java"
		key, directories = fingerprint(classes, tool)
		inputs[classes] = key
		cache = build / "audit/jdeps.json"
		report = read_report(cache, key)
		if report is None:
			output = subprocess.check_output([tool[0], *ARGS, *directories], cwd=root, text=True, errors="replace")
			report = "\n".join(line for line in output.splitlines() if "-> com.microproject." in line)
			if fingerprint(classes, tool)[0] != key:
				raise ValueError("Classes changed during jdeps")
			write_report(cache, key, report)
		else:
			reused += 1
		reports[module] = report
	if any(fingerprint(folder, tool)[0] != key for folder, key in inputs.items()):
		raise ValueError("Classes changed during impact analysis")
	return reports, reused
