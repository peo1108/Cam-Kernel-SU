"""Build `cam patch.exe` (PyInstaller, one file) into /dist and copy it to the Desktop.

    python -X utf8 scripts/cam_patch/build_exe.py [--no-copy]
"""

import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
NAME = "cam patch"


def main(argv=None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    dist = REPO / "dist"
    with tempfile.TemporaryDirectory(prefix="cam-patch-build-") as work:
        subprocess.run(
            [
                sys.executable, "-m", "PyInstaller",
                "--noconfirm", "--clean", "--onefile", "--console",
                "--name", NAME,
                "--paths", str(REPO / "gki"),
                "--add-data", f"{REPO / 'gki' / 'targets.json'}{';' if sys.platform == 'win32' else ':'}.",
                "--distpath", str(dist),
                "--workpath", str(Path(work) / "build"),
                "--specpath", work,
                str(HERE / "cam_patch.py"),
            ],
            check=True,
        )
    exe = dist / f"{NAME}.exe"
    print(f"built {exe}")
    if "--no-copy" not in argv:
        desktop = Path.home() / "Desktop"
        shutil.copy2(exe, desktop / exe.name)
        print(f"copied to {desktop / exe.name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
