"""Run the portable test suites and, on Linux, the filesystem tests."""
import shutil
import subprocess
import sys
from pathlib import Path


def main():
    if sys.version_info < (3, 10):
        sys.exit("Требуется Python 3.10 или новее.")
    node = shutil.which("node")
    if not node:
        sys.exit("Установите Node.js 18 или новее.")
    root = Path(__file__).resolve().parent
    projects = ["airrouter", "operations", "tv", "web/drevo"]
    if sys.platform.startswith("linux"):
        projects.append("airpanel")
    else:
        print("Пропуск airpanel — файловые операции требуют Linux.", flush=True)
    for project in projects:
        print(f"\n{project}", flush=True)
        subprocess.run(
            [sys.executable, "-B", "-m", "unittest", "discover", "-s", project, "-v"],
            cwd=root, check=True,
        )
    subprocess.run([node, "--test", "web/decorx/motion.test.mjs"], cwd=root, check=True)
    for directory in ("airpanel/demo", "airpanel/aircommands", "aircloud/aircloud_ui/js"):
        for script in sorted((root / directory).glob("*.js")):
            subprocess.run([node, "--check", str(script)], cwd=root, check=True)


if __name__ == "__main__":
    main()
