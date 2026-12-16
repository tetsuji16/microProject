import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import find_commented_code as detector  # noqa: E402


class IsCodeTest(unittest.TestCase):
    def test_statements_and_declarations_are_code(self):
        for text in (
            "dump();",
            "return true;",
            "hasKey.setNew(isNew);",
            "protected String name;",
            "public void add(Node parent,Node child,int actionType);",
            "if (index2!=-1)",
            "} else",
            "} catch (CloneNotSupportedException e) {}",
            "else if (origin == 0) // for bars",
            "selection, false));",
            "@XmlAttribute(name=\"name\")",
            "}",
        ):
            with self.subTest(text=text):
                self.assertTrue(detector.is_code(text))

    def test_prose_is_not_code(self):
        for text in (
            "remapped in the target project. Keep the unresolved placeholder;",
            "Assignment-only (or other non-task) nodes leave the task structure unchanged;",
            "for free jobs (queued==false)",
            "this is actually normal if overriding with another xml file",
            "TODO check the units",
            "class containing the dictionary:",
            "",
        ):
            with self.subTest(text=text):
                self.assertFalse(detector.is_code(text))


class ScanTest(unittest.TestCase):
    def test_commented_out_javadoc_and_split_statements_go_with_the_run(self):
        lines = [
            "//\t/**",
            "//\t * Returns the cache.",
            "//\t */",
            "//\tpublic Cache getCache() {",
            "//\t\t// the cache is shared",
            "//\t\treturn new Cache(\"a,b\",",
            "//\t\t\t\"c\");",
            "//\t}",
            "\tint a;",
        ]
        self.assertEqual(list(range(8)), detector.scan_lines(lines))


    def test_block_comments_are_ignored(self):
        lines = ["/*", "// dump();", "*/", "// dump();"]
        self.assertEqual([3], detector.scan_lines(lines))

    def test_continuation_and_empty_comment_lines_go_with_the_run(self):
        lines = [
            "\tint a;",
            "//",
            "//\tSelectFrom clause = SelectFrom.getInstance();",
            "//\tQuery.getInstance().selectFrom(clause)",
            "//\t.action(visitor)",
            "//\t.execute();",
            "\treturn a;",
        ]
        self.assertEqual([1, 2, 3, 4, 5], detector.scan_lines(lines))

    def test_delete_keeps_line_endings_and_one_blank_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            source = repo / "modules/microproject_core/src/main/java/A.java"
            source.parent.mkdir(parents=True)
            source.write_bytes(b"class A {\r\n\tint a;\r\n\r\n//\tdump();\r\n\r\n\tint b;\r\n}\r\n")
            self.assertEqual(2, detector.delete(repo, ["microproject_core"]))
            self.assertEqual(b"class A {\r\n\tint a;\r\n\r\n\tint b;\r\n}\r\n", source.read_bytes())

    def test_excluded_paths_are_skipped(self):
        self.assertTrue(detector.excluded(Path("modules/microproject_exchange/src/main/java/com/microproject/exchange/serialize/Serializer.java")))
        self.assertTrue(detector.excluded(Path("modules/microproject_contrib/src/main/java/A.java")))
        self.assertFalse(detector.excluded(Path("modules/microproject_core/src/main/java/A.java")))


if __name__ == "__main__":
    unittest.main()
