"""Require the Geo verifier to use the same honk sources as the app."""

import tomllib
from pathlib import Path


tools = Path(__file__).resolve().parent
core = tomllib.loads((tools.parent / "Cargo.toml").read_text())["dependencies"]
verifier = tomllib.loads((tools / "geo-check/Cargo.toml").read_text())["dependencies"]
for name in ("honk-config", "honk-core"):
    for key in ("git", "rev"):
        if verifier[name][key] != core["honk-core"][key] or core[name][key] != core["honk-core"][key]:
            raise SystemExit(f"geo-check and doona-core must use one honk {key} ({name})")
