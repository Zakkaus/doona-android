#!/usr/bin/env python3
"""Build the README overview images from the light screenshot goldens.

From android/doona-android:
    uv run --no-project --with pillow python -I tools/readme_overview.py
"""

from pathlib import Path

from PIL import Image

APP = Path(__file__).resolve().parents[1]
GOLDENS = APP / "app/src/test/screenshots"
OUTPUT = APP.parents[1] / "doc/images"

# Row-major order; use the first phone viewport of goldens that capture a whole scrollable page.
PAGES = (
    "app-rv-activity",
    "app-rv-policy",
    "app-rv-connections",
    "app-rv-stats",
    "app-rv-settings",
    "app-rv-node-detail",
)
SUFFIXES = {"en": "-en-light", "zh-TW": "-light"}
VIEWPORT = (824, 1830)
TILE_WIDTH = 968
GUTTER = 24
COLS, ROWS = 3, 2


def main() -> None:
    width = TILE_WIDTH
    src_width, src_height = VIEWPORT
    height = round(src_height * width / src_width)
    for locale, suffix in SUFFIXES.items():
        size = (COLS * width + (COLS + 1) * GUTTER, ROWS * height + (ROWS + 1) * GUTTER)
        with Image.new("RGB", size, "white") as overview:
            for index, page in enumerate(PAGES):
                with Image.open(GOLDENS / f"{page}{suffix}.png") as golden:
                    if golden.width != src_width or golden.height < src_height:
                        raise ValueError(
                            f"{golden.filename} does not contain a {src_width}x{src_height} viewport"
                        )
                    tile = golden.resize(
                        (width, height), Image.Resampling.LANCZOS, box=(0, 0, *VIEWPORT)
                    )
                row, col = divmod(index, COLS)
                x = GUTTER + col * (width + GUTTER)
                y = GUTTER + row * (height + GUTTER)
                overview.paste(tile, (x, y))
            overview.save(OUTPUT / f"overview-{locale}.webp", quality=85)


if __name__ == "__main__":
    main()
