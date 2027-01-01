import tempfile
import unittest
from pathlib import Path

from backend import files


class FileTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.path = Path(folder.name) / "notes.txt"
        self.path.write_text("Начало", encoding="utf-8")

    def request(self, op, **options):
        return files(dict(op=op, path=str(self.path), **options))

    def test_stale_save(self):
        version = self.request("read")["version"]
        self.path.write_text("Внешнее изменение", encoding="utf-8")
        with self.assertRaises(ValueError):
            self.request("save", text="Редактор", version=version)
        self.assertEqual(self.request("read")["text"], "Внешнее изменение")

    def test_preserve_mode(self):
        self.path.chmod(0o640)
        self.request("save", text="Правка", version=self.request("read")["version"])
        self.assertEqual(self.request("stat")["mode"], "0640")
        self.assertEqual(self.request("read")["text"], "Правка")

    def test_no_overwrite_on_create(self):
        with self.assertRaises(FileExistsError):
            self.request("create", text="Другой файл")
        self.assertEqual(self.request("read")["text"], "Начало")

    def test_link_is_not_text(self):
        target = self.path.rename(self.path.with_suffix(".old"))
        self.path.symlink_to(target)
        with self.assertRaises(ValueError):
            self.request("read")

    def test_binary(self):
        self.path.write_bytes(b"sample\x00data")
        with self.assertRaises(ValueError):
            self.request("read")
