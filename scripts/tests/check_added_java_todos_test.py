"""Tests for scripts/github/check_added_java_todos.py (GOU-5093), on a real git repository."""

from __future__ import annotations

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "github" / "check_added_java_todos.py"
OLD = "class A {\n    // TODO old one\n    int a;\n    int b;\n    int c;\n    int d;\n}\n"


class CheckAddedJavaTodosTest(unittest.TestCase):

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.repo = Path(directory.name)
        self.git("init", "-q")
        self.commit({"A.java": OLD})

    def git(self, *args: str) -> None:
        subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.org", "-c", "commit.gpgsign=false",
                        "-c", "core.hooksPath=/dev/null", *args], cwd=self.repo, check=True, capture_output=True)

    def commit(self, files: dict[str, str]) -> None:
        for name, text in files.items():
            (self.repo / name).parent.mkdir(parents=True, exist_ok=True)
            (self.repo / name).write_text(text, encoding="utf-8")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "c")

    def check(self) -> subprocess.CompletedProcess:
        return subprocess.run([sys.executable, str(SCRIPT), "HEAD^1", "HEAD"], cwd=self.repo, capture_output=True,
                              text=True, check=False)

    def test_added_markers_fail_with_file_and_line(self):
        self.commit({"A.java": OLD.replace("    int c;\n", "    int c; // FIXME later\n"),
                     "p/É b.java": "class B {\n++ b/x\n    // TODO: new\n}\n"})
        result = self.check()
        self.assertEqual(1, result.returncode, result.stderr)
        self.assertEqual(["A.java:5: int c; // FIXME later", "p/É b.java:3: // TODO: new"],
                         [line for line in result.stdout.splitlines() if not line.startswith("::")])
        self.assertIn("::error file=A.java,line=5::", result.stdout)

    def test_marker_already_on_the_base_passes(self):
        self.commit({"A.java": "// one more line\n" + OLD.replace("int d", "int e")})
        self.assertEqual(0, self.check().returncode)
        self.git("mv", "A.java", "B.java")
        self.commit({})
        self.assertEqual(0, self.check().returncode)

    def test_removed_marker_other_words_and_other_files_pass(self):
        self.commit({"A.java": OLD.replace("TODO old one", "mastodon, TODOS"), "notes.md": "TODO\n"})
        self.assertEqual(0, self.check().returncode)

    def test_unknown_base_is_an_error(self):
        result = subprocess.run([sys.executable, str(SCRIPT), "0" * 40], cwd=self.repo, capture_output=True, check=False)
        self.assertNotEqual(0, result.returncode)


if __name__ == "__main__":
    unittest.main()
