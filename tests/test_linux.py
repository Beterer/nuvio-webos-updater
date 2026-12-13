import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch

from tools.update_linux import APP, PairedTV, update


class InstallerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.key = self.directory / "fixture.key"
        self.key.write_bytes(os.urandom(32))
        self.key.chmod(0o600)
        self.raw = json.dumps(dict(app=APP, profile="fixture", signedIn=True,
                                   values={"playerSettings": "sample-setting-value"})).encode()
        self.data = b"fixture-ipk"
        self.meta = {"version": "1.5.9", "id": APP,
                     "digest": "sha256:" + hashlib.sha256(self.data).hexdigest()}
        self.tv = Mock(spec=PairedTV)
        self.tv.installed.side_effect = ["1.4.6", "1.4.6", "1.5.9"]
        self.tv.running.side_effect = [[], [APP]]
        self.tv.settings.side_effect = [self.raw, b'{"missing":[],"signedIn":true}']

    def run_update(self, approved="1.5.9"):
        return update(self.tv, self.meta, self.data, approved, self.key, self.directory)

    def test_in_place(self):
        def confirm_backup(path):
            self.assertEqual(self.data, path.read_bytes())
            saved, = self.directory.glob("*.aes")
            self.assertNotIn(b"sample-setting-value", saved.read_bytes())
            self.tv.close.assert_called_once()
        self.tv.install.side_effect = confirm_backup
        self.assertEqual(self.run_update()["result"], "installed")
        self.assertEqual(self.tv.launch.call_count, 2)
        self.tv.settings.assert_called_with("compare", self.raw)

    def test_bad_digest(self):
        self.data = b"wrong"
        with self.assertRaises(ValueError):
            self.run_update()
        self.tv.connect.assert_not_called()

    def test_stale_approval(self):
        with self.assertRaises(ValueError):
            self.run_update("1.5.8")
        self.tv.connect.assert_not_called()

    def test_current(self):
        self.tv.installed.side_effect = ["1.5.9"]
        self.assertEqual(self.run_update()["result"], "current")
        self.tv.launch.assert_not_called()

    def test_busy(self):
        self.tv.running.side_effect = [[APP]]
        self.assertEqual(self.run_update()["result"], "busy")
        self.tv.launch.assert_not_called()

    def test_failed_backup(self):
        with patch("tools.update_linux.backup", side_effect=OSError):
            with self.assertRaises(OSError):
                self.run_update()
        self.tv.close.assert_not_called()
        self.tv.install.assert_not_called()

    def test_changed_device_state(self):
        self.tv.running.side_effect = [[], ["another.app"]]
        with self.assertRaises(RuntimeError):
            self.run_update()
        self.tv.close.assert_not_called()

    def test_version_readback(self):
        self.tv.installed.side_effect = ["1.4.6"] * 3
        with self.assertRaises(RuntimeError):
            self.run_update()
        self.tv.install.assert_called_once()
