"""Tests for scripts/diagnostics/css_search_check.py: beta access headers (GOU-2050, GOU-3902, GOU-3905)."""

from __future__ import annotations

import importlib.util
import sys
import unittest
import unittest.mock
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "diagnostics" / "css_search_check.py"
spec = importlib.util.spec_from_file_location("css_search_check", SCRIPT)
check = importlib.util.module_from_spec(spec)
assert spec.loader is not None
sys.modules[spec.name] = check
spec.loader.exec_module(check)


class BetaAccessTest(unittest.TestCase):
    def test_header_absent_without_variable(self) -> None:
        with unittest.mock.patch.dict("os.environ", {}, clear=True):
            opener, _ = check.build_opener()
        self.assertNotIn("Authorization", [name for name, _ in opener.addheaders])
        self.assertNotIn("X-Nudger-Beta-Access", [name for name, _ in opener.addheaders])

    def test_access_token_header_present_when_variable_is_set(self) -> None:
        with unittest.mock.patch.dict("os.environ", {"BETA_ACCESS_TOKEN": "tok-123"}, clear=True):
            opener, _ = check.build_opener()
        self.assertIn(("X-Nudger-Beta-Access", "tok-123"), opener.addheaders)
        self.assertNotIn("Authorization", [name for name, _ in opener.addheaders])

    def test_basic_auth_is_no_longer_sent(self) -> None:
        env = {"BETA_ACCESS_TOKEN": "tok-123", "BETA_BASIC_AUTH": "qa:secret"}
        with unittest.mock.patch.dict("os.environ", env, clear=True):
            opener, _ = check.build_opener()
        self.assertIn(("X-Nudger-Beta-Access", "tok-123"), opener.addheaders)
        self.assertNotIn("Authorization", [name for name, _ in opener.addheaders])


if __name__ == "__main__":
    unittest.main()
