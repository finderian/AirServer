"""Предварительная проверка списка файлов перед публикацией ДРЕВО."""

import re
from html.parser import HTMLParser
from urllib.parse import urlsplit


class References(HTMLParser):
    def __init__(self):
        super().__init__()
        self.files = set()

    def handle_starttag(self, tag, attrs):
        for attribute, value in attrs:
            if attribute not in {"href", "src"} or not value:
                continue
            url = urlsplit(value)
            if url.scheme or url.netloc:
                continue
            path = url.path.removeprefix("/drevo/").removeprefix("./")
            if re.fullmatch(r"(?:assets/)?[\w.-]+\.\w+", path):
                self.files.add(path)


def missing_files(snapshot: dict[str, bytes]) -> list[tuple[str, str]]:
    """Проверяем те же байты, которые попадут в каталог новой версии."""
    if "index.html" not in snapshot:
        raise ValueError("Нет точки входа index.html")
    missing = []
    for path, data in snapshot.items():
        if path.endswith(".html"):
            refs = References()
            refs.feed(data.decode("utf-8"))
            refs.close()
            missing.extend((path, item) for item in refs.files.difference(snapshot))
    return sorted(missing)


if __name__ == "__main__":
    files = {
        "index.html": b'<script src="./gallery.js?v=2"></script><img src="assets/demo.webp">',
        "gallery.js": b"export const version = 2",
    }
    print(missing_files(files))
