# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Save local evidence and show a bounded Markdown handoff."""
import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
FIELDS = ("decision", "remaining", "command", "result", "evidence")


def git(root, *args):
	return subprocess.check_output(["git", *args], cwd=root, stderr=subprocess.DEVNULL)


def snapshot(root, base, paths):
	def rev(ref):
		return git(root, "rev-parse", "--verify", "--end-of-options", ref + "^{commit}").decode().strip()

	def diff(*args):
		return sha256(git(root, "diff", "--binary", "--no-ext-diff", "--no-textconv", *args, "--")).hexdigest()

	untracked = sha256()
	for name in sorted(git(root, "--literal-pathspecs", "ls-files", "--others", "--exclude-standard",
			"-z", "--", *paths).split(b"\0")):
		if name:
			path = root / os.fsdecode(name)
			untracked.update(name + b"\0")
			if path.is_symlink():
				untracked.update(sha256(os.fsencode(os.readlink(path))).digest())
			else:
				with path.open("rb") as stream:
					digest = sha256()
					for chunk in iter(lambda: stream.read(65536), b""):
						digest.update(chunk)
					untracked.update(digest.digest())
	return dict(head=rev("HEAD"), base=rev(base), staged=diff("--cached"),
		unstaged=diff(), untracked=untracked.hexdigest())


def brief(value):
	line = value.splitlines()[0] if value else ""
	line = re.sub(r"(?i)(?:[a-z]:)?[/\\](?:users|home)[/\\][^/\\\s]+|/root\b", "~", line)
	line = re.sub(r"\S+@\S+|(?i:github_pat_|ghp_|sk-)\S+|https?://\S+@", "[redacted]", line)
	line = re.sub(r"(?i)(?:authorization|bearer|password|token|secret|api.key)\s*[:= ]+.*", "[redacted]", line)
	line = re.sub(r"(https?://[^\s?#]+)\?\S+", r"\1", line)
	return " ".join(line.split()).replace("<", "&lt;").replace(">", "&gt;")[:200]


def render(data, now):
	then = data["snapshot"]
	changed = [key for key in now if then[key] != now[key]]
	lines = [f"### #{data['issue']} 作業再開", "過去の証跡・再検証が必要 (" + ", ".join(changed) + ")"
		if changed else "保存時と一致", "CI・レビューは現在の状態を別途確認。"]
	for field, label in zip(FIELDS, ["決定事項", "未完了", "次の検証", "過去の結果" if changed else "結果", "証跡"]):
		items = data[field]
		if not isinstance(items, list) or not all(isinstance(item, str) for item in items):
			raise ValueError()
		text = " / ".join(brief(item) for item in items) or "未記録"
		lines.append(f"- {label}：{text[:210]}" + ("…" if len(text) > 210 else ""))
	paths = ", ".join(brief(path) for path in data["paths"])
	lines.extend([("- 再検証対象：" if changed else "- 対象：") + paths[:160],
		f"- base {then['base'][:12]} / HEAD {then['head'][:12]}"])
	return "\n".join(lines)[:1499]


def run(args, root):
	file = root / "build/audit/work" / f"{args.issue}.json"
	if args.action == "save":
		data = {field: [brief(item) for item in getattr(args, field)] for field in FIELDS}
		data.update(issue=args.issue, base_ref=args.base, paths=sorted(set(args.path)))
	else:
		data = json.loads(file.read_text(encoding="utf-8"))
	if data["issue"] != args.issue or not isinstance(data["base_ref"], str) or not isinstance(data["paths"], list):
		raise ValueError()
	if not data["paths"]:
		raise ValueError()
	for path in data["paths"]:
		if not isinstance(path, str) or not path or Path(path).anchor or ".." in Path(path).parts:
			raise ValueError()
		(root / path).resolve().relative_to(root)
	now = snapshot(root, data["base_ref"], data["paths"])
	if args.action == "save":
		data["snapshot"] = now
		file.parent.mkdir(parents=True, exist_ok=True)
		temp = file.with_suffix(".tmp")
		temp.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
		temp.replace(file)
	return render(data, now)


def main(argv=None, root=ROOT):
	parser = argparse.ArgumentParser(description=__doc__)
	commands = parser.add_subparsers(dest="action", required=True)
	for action in ("save", "show"):
		sub = commands.add_parser(action)
		sub.add_argument("issue", type=int)
		if action == "save":
			sub.add_argument("--base", default="origin/master")
			sub.add_argument("--path", action="append", required=True)
			for field in FIELDS:
				sub.add_argument("--" + field, action="append", default=[])
	args = parser.parse_args(argv)
	try:
		print(run(args, root))
	except (OSError, ValueError, KeyError, TypeError, subprocess.CalledProcessError):
		print("再開情報を確認できません。再検証が必要です。")
		return int(args.action == "save")
	return 0


if __name__ == "__main__":
	raise SystemExit(main())
