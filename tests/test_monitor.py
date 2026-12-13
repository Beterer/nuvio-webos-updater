import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

from monitor.watch_release import poll, check_once


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        self.package = dict(id="space.nuvio.webos", version="1.2.3",
                            digest="sha256:example", asset="NuvioTV-webOS-1.2.3.ipk")
        self.release = dict(tag_name="1.2.3", draft=False, prerelease=False,
                            assets=[dict(name=self.package["asset"], digest=self.package["digest"])])

    def test_skip_repeat(self):
        check = Mock(return_value=self.package)
        first = poll({}, self.release, check)
        second = poll(first, self.release, check)
        self.assertEqual(second["verified"], first["verified"])
        check.assert_called_once()

    def test_reject_replacement(self):
        old = {"verified": self.package}
        self.release["assets"][0]["digest"] = "different"
        with self.assertRaises(ValueError):
            poll(old, self.release)

    def test_reject_race(self):
        with self.assertRaises(ValueError):
            poll({}, self.release, lambda: {**self.package, "version": "2.0.0"})

    def test_keep_previous_on_failure(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "status.json"
            path.write_text(json.dumps({"verified": self.package}))
            with patch("urllib.request.urlopen", side_effect=TimeoutError):
                self.assertFalse(check_once(path))
            self.assertEqual(json.loads(path.read_text())["verified"], self.package)
