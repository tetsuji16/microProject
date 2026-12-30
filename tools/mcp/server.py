# MIT License
# Copyright (c) 2026 microProject
"""Read-only MCP view of one explicitly selected, saved MPO project."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import stat
import struct
import sys
import time
from xml.etree import ElementTree as ET
from xml.parsers import expat
import zipfile
import zlib


VERSION = "2025-11-25"
MIB = 1024 * 1024
ARCHIVE_MAX = 32 * MIB
XML_MAX = 8 * MIB
FRAME_MAX = 64 * 1024
PAGE_BYTES = 32 * 1024
NS = "{http://schemas.microsoft.com/project}"


def require(condition):
	if not condition:
		raise ValueError("invalid or unsupported data")


def parse_xml(data):
	"""No DTD/entity resolution; enforce structural limits before allocating nodes."""
	builder = ET.TreeBuilder()
	parser = expat.ParserCreate(namespace_separator="}")
	count = depth = 0

	def start(tag, attrs):
		nonlocal count, depth
		count += 1
		depth += 1
		require(count <= 100000 and depth <= 64 and len(attrs) <= 64)
		builder.start("{" + tag if "}" in tag else tag, attrs)

	def end(tag):
		nonlocal depth
		builder.end("{" + tag if "}" in tag else tag)
		depth -= 1

	def forbidden(*args):
		raise ValueError("DTD not supported")

	parser.StartElementHandler = start
	parser.EndElementHandler = end
	parser.CharacterDataHandler = builder.data
	parser.StartDoctypeDeclHandler = forbidden
	parser.ExternalEntityRefHandler = forbidden
	parser.Parse(data, True)
	return builder.close()


def archive_parts(stream):
	# Bound the classic ZIP directory before ZipFile materialises its entry list.
	# MPO writers do not need ZIP64 or archive comments for this snapshot profile.
	stream.seek(-22, 2)
	header = struct.unpack("<4s4H2IH", stream.read(22))
	sig, disk, central_disk, on_disk, total, size, pos, comment = header
	require(sig == b"PK\x05\x06" and disk == central_disk == comment == 0)
	require(on_disk == total and 0 < total <= 2048 and size <= MIB)
	require(pos + size + 22 == stream.tell())
	stream.seek(-42, 2)
	require(stream.read(4) != b"PK\x06\x07")
	stream.seek(pos)
	directory = stream.read(size)
	# Do not trust total: ZipFile iterates by size rather than the stated count.
	offset = 0
	for _ in range(total):
		require(directory[offset:offset + 4] == b"PK\x01\x02")
		lengths = struct.unpack_from("<3H", directory, offset + 28)
		offset += 46 + sum(lengths)
	require(offset == size)
	with zipfile.ZipFile(stream) as archive:
		infos = archive.infolist()
		require(len(infos) == total and len({i.filename for i in infos}) == total)
		require(all(i.orig_filename == i.filename for i in infos))
		def read(name, maximum):
			info = archive.getinfo(name)
			require(info.compress_type in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED))
			require(not info.flag_bits & 1 and 0 < info.file_size <= maximum)
			with archive.open(info) as src:
				data = src.read(maximum + 1)
			require(len(data) == info.file_size)
			return data
		require(read("mimetype", 128) == b"application/vnd.microproject.openproject")
		manifest = parse_xml(read("META-INF/manifest.xml", 512 * 1024))
		require(manifest.tag == "manifest" and manifest.get("format") == "mpof")
		version = manifest.get("formatVersion", "")
		require(re.fullmatch(r"[1234]\.[0-9]{1,4}", version))
		manual_marker = "microproject/manual-actual-costs-v1"
		if version.startswith("4."):
			# The protected profile changes cost semantics, not the saved task,
			# resource and dependency snapshot exposed by these read-only tools.
			marker = read(manual_marker, 128)
			require(marker == b"manual-actual-costs:1\n")
			entries = [entry for entry in manifest.findall("entry") if entry.get("path") == manual_marker]
			require(len(entries) == 1 and entries[0].get("sha256") == hashlib.sha256(marker).hexdigest())
		else:
			require(manual_marker not in archive.namelist())
		require(manifest.get("projectEntry") == "content.xml")
		content = read("content.xml", XML_MAX)
		require(hashlib.sha256(content).hexdigest() == manifest.get("projectSha256"))
		return content


def one(element, name):
	nodes = element.findall(NS + name)
	require(len(nodes) <= 1)
	return nodes[0] if nodes else None


def fields(element, definitions):
	row = {}
	for tag, key, kind in definitions:
		node = one(element, tag)
		if node is None:
			continue
		require(not len(node))
		value = node.text or ""
		if tag != "Name":
			value = value.strip()
		require(len(value.encode("utf-8")) <= 2048)
		if kind is int:
			require(re.fullmatch(r"-?[0-9]{1,19}", value))
			value = int(value)
		row[key] = value
	return row


def project_view(content):
	root = parse_xml(content)
	require(root.tag == NS + "Project")
	summary = fields(root, [("Name", "name", str), ("StartDate", "start", str), ("FinishDate", "finish", str)])
	tasks, resources, dependencies = [], [], []
	for group, item, target in [("Tasks", "Task", tasks), ("Resources", "Resource", resources)]:
		parent = one(root, group)
		if parent is None:
			continue
		seen = set()
		for element in parent.findall(NS + item):
			spec = [("UID", "uid", int), ("ID", "id", int), ("Name", "name", str)]
			if item == "Task":
				spec += [("Start", "start", str), ("Finish", "finish", str), ("Duration", "duration", str), ("PercentComplete", "percentComplete", int)]
			row = fields(element, spec)
			require("uid" in row and row["uid"] not in seen)
			seen.add(row["uid"])
			target.append(row)
			if item == "Task":
				for link in element.findall(NS + "PredecessorLink"):
					dep = fields(link, [("PredecessorUID", "predecessorUid", int), ("Type", "type", int),
						("CrossProject", "crossProject", str), ("LinkLag", "linkLag", int), ("LagFormat", "lagFormat", int)])
					require("predecessorUid" in dep)
					dep["successorUid"] = row["uid"]
					dependencies.append(dep)
	summary.update(taskCount=len(tasks), resourceCount=len(resources), dependencyCount=len(dependencies))
	return {"project_summary": summary, "list_tasks": tasks, "list_resources": resources, "list_dependencies": dependencies}


def load(path):
	require(path.is_absolute() and path.suffix.casefold() == ".mpo")
	require(not str(path).replace("\\", "/").startswith("//"))
	# Read a bounded, stable byte buffer once. Avoid blocking on named pipes and
	# never read the filesystem again during the protocol session.
	fd = os.open(path, os.O_RDONLY | getattr(os, "O_NONBLOCK", 0) | getattr(os, "O_BINARY", 0))
	with os.fdopen(fd, "rb") as stream:
		st = os.fstat(stream.fileno())
		require(stat.S_ISREG(st.st_mode) and 22 <= st.st_size <= ARCHIVE_MAX)
		raw = stream.read(st.st_size + 1)
		require(len(raw) == st.st_size)
	return project_view(archive_parts(io.BytesIO(raw)))


DESCRIPTIONS = {
	"project_summary": "Read the saved project's summary and record counts.",
	"list_tasks": "Read a page of saved task rows in file order.",
	"list_resources": "Read a page of saved resource rows in file order.",
	"list_dependencies": "Read saved predecessor links without following external projects.",
}


def catalog():
	result = []
	for name, desc in DESCRIPTIONS.items():
		props = {} if name == "project_summary" else {
			"offset": {"type": "integer", "minimum": 0, "default": 0},
			"limit": {"type": "integer", "minimum": 1, "maximum": 100, "default": 25}}
		result.append({"name": name, "description": desc,
			"inputSchema": {"type": "object", "properties": props, "additionalProperties": False},
			"annotations": {"readOnlyHint": True, "openWorldHint": False}})
	return result


def encode(obj):
	return json.dumps(obj, ensure_ascii=False, allow_nan=False, separators=(",", ":"))


def rpc_error(code, message):
	return {"error": {"code": code, "message": message}}


def call(data, params):
	name = params.get("name")
	if not isinstance(name, str) or name not in data:
		return rpc_error(-32602, "Unknown tool")
	args = params.get("arguments", {})
	if not isinstance(args, dict):
		return rpc_error(-32602, "Expected an arguments object")
	try:
		if name == "project_summary":
			require(not args)
			result = data[name]
		else:
			require(args.keys() <= {"offset", "limit"})
			start, limit = args.get("offset", 0), args.get("limit", 25)
			require(type(start) is int and start >= 0 and type(limit) is int and 1 <= limit <= 100)
			rows = data[name]
			items = []
			size = 0
			for row in rows[start:start + limit]:
				cost = len(encode(row).encode()) + 1
				if items and size + cost > PAGE_BYTES:
					break
				items.append(row)
				size += cost
			end = start + len(items)
			result = {"items": items, "nextOffset": end if end < len(rows) else None, "total": len(rows)}
	except ValueError:
		return {"result": {"isError": True, "content": [{"type": "text", "text": "Invalid tool arguments"}]}}
	return {"result": {"content": [{"type": "text", "text": encode(result)}]}}


class Session:
	def __init__(self, data, clock=time.monotonic):
		self.clock = clock
		self.updated = clock()
		self.tokens = 256.0
		self.data = data
		self.phase = "new"

	def admit_tool_call(self):
		now = self.clock()
		self.tokens = min(256.0, self.tokens + max(0.0, now - self.updated) * 120)
		self.updated = now
		if self.tokens < 1:
			return False
		self.tokens -= 1
		return True

	def dispatch(self, req):
		if not isinstance(req, dict) or req.get("jsonrpc") != "2.0" or not isinstance(req.get("method"), str):
			return self.reply(None, rpc_error(-32600, "Invalid request"))
		method = req["method"]
		ident = req.get("id")
		params = req.get("params", {})
		if "id" not in req:
			if method == "notifications/initialized" and self.phase == "starting" and isinstance(params, dict):
				self.phase = "ready"
			return None
		if type(ident) not in (int, str):
			return self.reply(None, rpc_error(-32600, "Invalid request ID"))
		if not isinstance(params, dict):
			body = rpc_error(-32602, "Invalid parameters")
		elif method == "ping":
			body = {"result": {}}
		elif method == "initialize" and self.phase == "new":
			client = params.get("clientInfo")
			if not (isinstance(params.get("protocolVersion"), str) and isinstance(params.get("capabilities"), dict)
					and isinstance(client, dict) and all(isinstance(client.get(key), str) for key in ("name", "version"))):
				body = rpc_error(-32602, "Invalid initialization parameters")
			else:
				self.phase = "starting"
				body = {"result": {"protocolVersion": VERSION, "capabilities": {"tools": {}},
					"serverInfo": {"name": "microproject-saved-snapshot", "version": "1.0.0"}}}
		elif method == "initialize":
			body = rpc_error(-32600, "Already initialized")
		elif self.phase != "ready":
			body = rpc_error(-32002, "Initialization incomplete")
		elif method in ("tools/list", "tools/call") and not self.admit_tool_call():
			body = rpc_error(-32000, "Too many tool requests; retry later")
		elif method == "tools/list":
			body = rpc_error(-32602, "Invalid cursor") if "cursor" in params else {"result": {"tools": catalog()}}
		elif method == "tools/call":
			body = call(self.data, params)
		else:
			body = rpc_error(-32601, "Method not found")
		return self.reply(ident, body)

	@staticmethod
	def reply(ident, body):
		return {"jsonrpc": "2.0", "id": ident, **body}


def unique(pairs):
	result = {}
	for key, val in pairs:
		require(key not in result)
		result[key] = val
	return result


def run(stream, out, data):
	session = Session(data)
	while raw := stream.readline(FRAME_MAX + 1):
		if len(raw) > FRAME_MAX:
			response = session.reply(None, rpc_error(-32600, "Request exceeds line limit"))
			out.write((encode(response) + "\n").encode())
			out.flush()
			return 2
		try:
			# Explicit UTF-8 (not JSON auto-detected UTF-16/32); prohibit lone
			# escaped surrogate code points in ids before writing UTF-8 output.
			req = json.loads(raw.decode("utf-8"), object_pairs_hook=unique,
				parse_constant=lambda _: require(False))
			if isinstance(req, dict) and isinstance(req.get("id"), str):
				require(len(req["id"].encode("utf-8")) <= 1024)
			response = session.dispatch(req)
		except (RecursionError, ValueError, UnicodeError):
			response = session.reply(None, rpc_error(-32700, "Parse error"))
		if response is not None:
			out.write((encode(response) + "\n").encode("utf-8"))
			out.flush()
	return 0


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument("--project", required=True, type=Path)
	args = parser.parse_args()
	try:
		data = load(args.project)
	except (OSError, KeyError, ValueError, EOFError, RuntimeError, struct.error, zipfile.BadZipFile,
			expat.ExpatError, zlib.error, IndexError):
		print("Cannot read this saved MPO: unsupported, invalid, or exceeds snapshot limits.", file=sys.stderr)
		return 2
	try:
		return run(sys.stdin.buffer, sys.stdout.buffer, data)
	except BrokenPipeError:
		return 0


if __name__ == "__main__":
	raise SystemExit(main())
