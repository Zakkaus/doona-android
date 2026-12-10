"""Build the app's Noto Sans SC and TC subsets from doona's font packages.

Usage: python -I tools/fonts.py <doona checkout> <app/src/main dir> [--family sc|tc] [--add <files>...]
Requires fontTools and brotli. Each face keeps printable ASCII, its own Chinese catalogue and common source
characters. Both @fontsource-variable packages (5.3.0, SIL OFL 1.1) use the metrics from doona's fonts-sc.css
and fonts-tc.css: ascent 100 %, descent 20 %, line gap 0.

With --add, the files keep the characters they hold and gain those of the files named, and nothing else: a full
rebuild also takes in every character the sources gained since the last one, which the screens drew in a fallback face
until then, so their goldens change. A rebuild keeps the bounding box of the files it replaces (keep_bounds).
"""

import argparse
import io
import re
import sys
import tempfile
from pathlib import Path

from fontTools.merge import Merger
from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

WEIGHTS = [400, 500, 600, 700, 800]
DROP = ["vhea", "vmtx", "BASE", "STAT", "HVAR", "VORG"]


def source_files(main, region):
    for root in (main, main.parent / "debug"):
        for values in ("values", f"values-zh-r{region}"):
            yield from (root / "res" / values).glob("strings*.xml")
        yield from (root / "kotlin").rglob("*.kt")


def used_chars(paths):
    chars = {chr(c) for c in range(0x20, 0x7F)}
    for path in paths:
        chars.update(ch for ch in path.read_text() if ord(ch) > 0x7F)
    return chars


def slices(package):
    css = (package / "index.css").read_text()
    for block in re.findall(r"@font-face\s*{(.*?)}", css, re.S):
        src = re.search(r"url\(\./files/([^)]+)\)", block).group(1)
        ranges = []
        for part in re.search(r"unicode-range:\s*([^;]+);", block).group(1).split(","):
            lo, _, hi = part.strip()[2:].partition("-")
            ranges.append((int(lo, 16), int(hi or lo, 16)))
        yield package / "files" / src, ranges


def keep_bounds(data, previous):
    """[data], a built file, with the bounding box of the file it replaces: a character that reaches higher or lower
    than the others would otherwise widen the box, and Android places text by it, so every line in the app would move.
    A rebuild changes which characters the files hold and nothing else (tools/font_metrics.py compares two sets)."""
    # Opened without recalculation, so saving keeps the box set here; the build's save computed everything else.
    font = TTFont(io.BytesIO(data), recalcBBoxes=False)
    head, old = font["head"], previous["head"]
    head.xMin, head.yMin, head.xMax, head.yMax = old.xMin, old.yMin, old.xMax, old.yMax
    buffer = io.BytesIO()
    font.save(buffer)
    return buffer.getvalue()


def build(doona, main_dir, family, region, added):
    package = doona / f"node_modules/@fontsource-variable/noto-sans-{family}"
    prefix = f"noto_sans_{family}_w"
    paths = source_files(main_dir, region)
    if added is None:
        wanted = used_chars(paths)
    else:
        wanted = used_chars(p for p in paths if p.resolve() in added)
        wanted.update(chr(c) for c in TTFont(main_dir / f"res/font/{prefix}400.ttf").getBestCmap())
    plan = {}
    for path, ranges in slices(package):
        hits = {ch for ch in wanted if any(lo <= ord(ch) <= hi for lo, hi in ranges)}
        if not hits:
            continue
        cmap = TTFont(path).getBestCmap()
        hits = {ch for ch in hits if ord(ch) in cmap}
        if hits:
            plan[path] = hits
            wanted -= hits
    missing = sorted(ch for ch in wanted if not ch.isspace() or ch == " ")
    if missing:
        print(f"not in Noto Sans {family.upper()}:", " ".join("U+%04X" % ord(ch) for ch in missing), file=sys.stderr)
    out_dir = main_dir / "res/font"
    out_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for weight in WEIGHTS:
            parts = []
            for i, (path, chars) in enumerate(plan.items()):
                font = TTFont(path)
                options = Options()
                options.layout_features = ["kern", "tnum", "ccmp", "locl", "mark", "mkmk"]
                options.name_IDs = ["*"]
                subsetter = Subsetter(options)
                subsetter.populate(unicodes=[ord(ch) for ch in chars])
                subsetter.subset(font)
                font = instancer.instantiateVariableFont(font, {"wght": weight})
                for tag in DROP:
                    if tag in font:
                        del font[tag]
                part = Path(tmp) / ("%d-%d.ttf" % (weight, i))
                font.save(part)
                parts.append(str(part))
            merged = Merger().merge(parts) if len(parts) > 1 else TTFont(parts[0])
            hhea, os2 = merged["hhea"], merged["OS/2"]
            hhea.ascent, hhea.descent, hhea.lineGap = 1000, -200, 0
            os2.sTypoAscender, os2.sTypoDescender, os2.sTypoLineGap = 1000, -200, 0
            os2.usWinAscent, os2.usWinDescent = 1000, 200
            os2.fsSelection |= 1 << 7
            os2.usWeightClass = weight
            buffer = io.BytesIO()
            merged.save(buffer)
            out = out_dir / f"{prefix}{weight}.ttf"
            data = keep_bounds(buffer.getvalue(), TTFont(out)) if out.exists() else buffer.getvalue()
            out.write_bytes(data)
    print("slices:", ", ".join(p.name for p in plan), "| chars:", sum(len(c) for c in plan.values()))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("doona", type=Path)
    parser.add_argument("main", type=Path)
    parser.add_argument("--family", choices=("sc", "tc"))
    parser.add_argument("--add", nargs="+", type=Path)
    args = parser.parse_args()
    added = None if args.add is None else {path.resolve() for path in args.add}
    for family, region in (("sc", "CN"), ("tc", "TW")):
        if args.family is None or args.family == family:
            build(args.doona, args.main, family, region, added)


if __name__ == "__main__":
    main()
