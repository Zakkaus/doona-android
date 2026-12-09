"""A sparse checkout of one pinned upstream commit, shared by the module generators; each selects its own paths."""

import os
import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[3]


def git(work, *args):
    env = dict(os.environ, GIT_TERMINAL_PROMPT="0")
    done = subprocess.run(["git", "-C", str(work), *args], capture_output=True, text=True, env=env)
    if done.returncode:
        sys.exit("git %s failed:\n%s" % (" ".join(args[:2]), done.stderr.strip()))
    return done.stdout


def fetch(work, repo, commit):
    """Fetches commit without its history or blobs into work/src; returns that directory."""
    work = work.resolve()
    if work == REPO_ROOT or REPO_ROOT in work.parents:
        sys.exit("--work must be outside the repository")
    if work.exists() and any(work.iterdir()):
        sys.exit("--work must be a new, empty directory")
    src = work / "src"
    src.mkdir(parents=True, exist_ok=True)
    git(src, "init", "-q")
    git(src, "remote", "add", "origin", repo)
    git(src, "fetch", "-q", "--depth", "1", "--filter=blob:none", "origin", commit)
    head = git(src, "rev-parse", "FETCH_HEAD").strip()
    if head != commit:
        sys.exit("fetched %s, expected %s" % (head, commit))
    return src


def checkout(src, patterns):
    """Checks out the fetched commit's files that match the sparse-checkout patterns."""
    git(src, "sparse-checkout", "init", "--no-cone")
    (src / ".git" / "info" / "sparse-checkout").write_text("".join(p + "\n" for p in patterns))
    git(src, "checkout", "-q", "FETCH_HEAD")
