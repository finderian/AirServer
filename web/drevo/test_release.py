import unittest

from release import missing_files


class ReleaseTests(unittest.TestCase):
    def test_requires_index(self):
        with self.assertRaises(ValueError):
            missing_files({"old.html": b""})

    def test_ignores_external_links_and_fragments(self):
        page = b'<a href="https://example.org/a.js"></a><a href="#about"></a>'
        self.assertEqual(missing_files({"index.html": page}), [])

    def test_local_references(self):
        page = b'<img src="/drevo/assets/demo.webp?v=2"><link href="./app.css#main">'
        files = {"index.html": page, "app.css": b"body {}"}
        self.assertEqual(missing_files(files), [("index.html", "assets/demo.webp")])

    def test_each_page_is_checked(self):
        files = {"index.html": b"<html></html>", "second.html": b'<script src="bundle.js"></script>'}
        self.assertEqual(missing_files(files), [("second.html", "bundle.js")])
