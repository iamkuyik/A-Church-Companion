#!/usr/bin/env python3
"""Local parity checker for paired repos iamkuyik/ACC and iamkuyik/A-Church-Companion.

Compares shared source, resources (excluding values/strings.xml), unit tests,
guard scripts, and docs against a local sibling clone. Optionally verifies parity
of shared Efik assets (`efik_hymns.json` and the `efi` column of `bible_bilingual.db`).

Deliberately kept SEPARATE from tools/verify_features.py and single-repo CI:
  - GitHub Actions checks out only one repository per workflow run.
  - Standalone contributors cloning only A-Church-Companion should not fail checks.
"""
from __future__ import annotations

import argparse
import hashlib
import sqlite3
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

SHARED_DIRS = (
    "app/src/main/java",
    "app/src/main/res",
    "app/src/test",
)
EXCLUDED_REL_PATHS = {
    "app/src/main/res/values/strings.xml",  # intentional app_name difference
}
SHARED_FILES = (
    "app/src/main/AndroidManifest.xml",
    "FEATURES.md",
    "tools/verify_features.py",
    "tools/check_parity.py",
)


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def collect_files(repo_root: Path) -> dict[str, Path]:
    found: dict[str, Path] = {}
    for rel_dir in SHARED_DIRS:
        base = repo_root / rel_dir
        if not base.is_dir():
            continue
        for p in sorted(base.rglob("*")):
            if not p.is_file():
                continue
            rel = p.relative_to(repo_root).as_posix()
            if rel in EXCLUDED_REL_PATHS:
                continue
            found[rel] = p
    for rel_file in SHARED_FILES:
        p = repo_root / rel_file
        if p.is_file():
            found[rel_file] = p
    return found


def find_default_peer(repo_root: Path) -> Path | None:
    parent = repo_root.parent
    candidate_name = "A-Church-Companion" if repo_root.name == "ACC" else "ACC"
    candidate = parent / candidate_name
    return candidate if (candidate / ".git").exists() else None


def check_efi_assets(repo_root: Path, peer_root: Path) -> list[str]:
    issues: list[str] = []
    efi_json_a = repo_root / "app/src/main/assets/efik_hymns.json"
    efi_json_b = peer_root / "app/src/main/assets/efik_hymns.json"
    if efi_json_a.is_file() and efi_json_b.is_file():
        if sha256(efi_json_a) != sha256(efi_json_b):
            issues.append("DIFFERS: app/src/main/assets/efik_hymns.json")

    db_a = repo_root / "app/src/main/assets/bible_bilingual.db"
    db_b = peer_root / "app/src/main/assets/bible_bilingual.db"
    if db_a.is_file() and db_b.is_file():
        con_a = sqlite3.connect(f"file:{db_a}?mode=ro", uri=True)
        con_b = sqlite3.connect(f"file:{db_b}?mode=ro", uri=True)
        try:
            rows_a = con_a.execute(
                "SELECT book, chapter, verse, efi FROM verses ORDER BY book, chapter, verse"
            ).fetchall()
            rows_b = con_b.execute(
                "SELECT book, chapter, verse, efi FROM verses ORDER BY book, chapter, verse"
            ).fetchall()
            if rows_a != rows_b:
                diff_cnt = sum(1 for a, b in zip(rows_a, rows_b) if a != b) + abs(len(rows_a) - len(rows_b))
                issues.append(f"DIFFERS: bible_bilingual.db efi column ({diff_cnt} row differences)")
        finally:
            con_a.close()
            con_b.close()
    return issues


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description="Verify shared-file parity between ACC and A-Church-Companion.")
    p.add_argument("--peer", type=Path, default=None, help="Path to sibling repo checkout.")
    p.add_argument("--check-efi", action="store_true", help="Also verify efik_hymns.json and Bible DB efi column.")
    args = p.parse_args(argv if argv is not None else sys.argv[1:])

    peer_root = args.peer.resolve() if args.peer else find_default_peer(ROOT)
    if peer_root is None or not peer_root.is_dir():
        print("SKIPPED: sibling repo not found locally (pass --peer <path> to run parity check).")
        return 0

    files_a = collect_files(ROOT)
    files_b = collect_files(peer_root)
    all_keys = sorted(set(files_a) | set(files_b))

    issues: list[str] = []
    for rel in all_keys:
        if rel not in files_b:
            issues.append(f"ONLY IN {ROOT.name}: {rel}")
        elif rel not in files_a:
            issues.append(f"ONLY IN {peer_root.name}: {rel}")
        elif sha256(files_a[rel]) != sha256(files_b[rel]):
            issues.append(f"DIFFERS: {rel}")

    if args.check_efi:
        issues.extend(check_efi_assets(ROOT, peer_root))

    if issues:
        print(f"PARITY CHECK FAILED ({ROOT.name} vs {peer_root.name}):", file=sys.stderr)
        for item in issues:
            print(f"  - {item}", file=sys.stderr)
        return 1

    extra = " + Efik assets" if args.check_efi else ""
    print(f"Parity OK: {len(all_keys)} shared files{extra} identical between {ROOT.name} and {peer_root.name}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
