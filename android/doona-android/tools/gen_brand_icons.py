"""Simple Icons SVG -> Android vector drawables for 新增服務規則 (owner-fix4 item 32).

usage: python3 -I tools/gen_brand_icons.py <simple-icons package dir> app/src/main/res/drawable

The package dir is the unpacked npm tarball (simple-icons-<version>.tgz, its package/ folder).

Each 24-unit Simple Icons glyph is placed in a 28.8-unit viewport, so it draws 20 dp of the 24 dp box, as the GitHub
mark (rv_sym_github) and the Material Symbols glyphs beside it do. Numbers are re-emitted with separators (Simple
Icons writes arc flags run together, "01.5"), so every Android path parser reads the data; the fill is white and
the row tints it, as the other row glyphs.
"""

import json
import re
import sys
from pathlib import Path

sys.path.append(str(Path(__file__).resolve().parent))  # -I leaves the script's directory out
import svgpath

# slug -> drawable name; GitHub reuses rv_sym_github (the same mark, already in the app).
SLUGS = [
    "steam", "epicgames", "playstation", "ea", "ubisoft", "riotgames",
    "youtube", "netflix", "hbo", "twitch", "spotify", "tiktok", "bilibili",
    "telegram", "discord", "x", "facebook", "instagram", "whatsapp", "line",
    "anthropic", "googlegemini",
    "docker", "google", "apple",
    "battledotnet",
]


def normalise(d: str, where: object) -> str:
    """Re-emit SVG path data with every number separated: arc flags written as "01.5" become "0 1 .5"."""
    try:
        commands = svgpath.parse(d, where)
    except ValueError as error:
        raise SystemExit(str(error))
    return "".join(command + "".join(" ".join(group) + " " for group in groups) for command, groups in commands).strip()


def path_data(svg_file: Path) -> tuple[str, str]:
    text = svg_file.read_text()
    title = text.split("<title>")[1].split("</title>")[0]
    ds = re.findall(r'<path d="([^"]+)"', text)
    assert len(ds) == 1, svg_file
    return title, normalise(ds[0], svg_file)


def main() -> None:
    pkg, res = Path(sys.argv[1]), Path(sys.argv[2])
    version = json.loads((pkg / "package.json").read_text())["version"]
    for slug in SLUGS:
        title, d = path_data(pkg / "icons" / f"{slug}.svg")
        (res / f"rv_brand_{slug}.xml").write_text(TEMPLATE.format(version=version, title=title, slug=slug, d=d))
        print(slug, title, len(d))


TEMPLATE = """<?xml version="1.0" encoding="utf-8"?>
<!-- Simple Icons {version} "{title}" (icons/{slug}.svg, CC0 1.0; see app/src/main/BRAND_ICONS.md). The 24-unit glyph sits in a
     28.8-unit box, so it draws 20 dp in the 24 dp glyph, as the Material Symbols glyphs beside it do; tinted as they are. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="28.8"
    android:viewportHeight="28.8">
  <group
      android:translateX="2.4"
      android:translateY="2.4">
    <path
        android:fillColor="@android:color/white"
        android:pathData="{d}" />
  </group>
</vector>
"""


if __name__ == "__main__":
    main()
