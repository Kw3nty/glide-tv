#!/usr/bin/env python3
"""
Собирает app/src/main/assets/debloat_db.json из списков проекта CleanYourTV (MIT License,
https://github.com/Gathin23/cleanyourtv): examples/<модель>/debloat.txt + tv.json.

    git clone --depth 1 https://github.com/Gathin23/cleanyourtv /tmp/cyt
    python3 tools/gen_debloat_db.py /tmp/cyt

Формат строк debloat.txt:
    com.vendor.pkg            # заметка      -> пакет отключён на этой модели (active)
    # com.vendor.pkg          # заметка      -> оставлен по выбору владельца (commented)
"""
import argparse
import hashlib
import json
import re
import subprocess
from collections import Counter, defaultdict
from pathlib import Path

PKG = r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+"
ACTIVE_RE = re.compile(rf"^\s*({PKG})\s*(?:#\s*(.*))?$")
COMMENTED_RE = re.compile(rf"^\s*#\s*({PKG})\s*(?:#\s*(.*))?$")

STOP = {
    "android", "google", "smart", "model", "codename", "device", "board", "firmware", "build", "unit",
    "inch", "series", "streaming", "stick", "box", "projector", "and", "the", "with", "sdk", "ram",
    "realtek", "mediatek", "amlogic", "allwinner", "rockchip", "hisilicon", "india", "brazil", "germany",
    "russia", "usa", "us", "uk", "eu", "gen", "1st", "2nd", "3rd", "4th", "edition", "tv",
}


def tokens(text: str) -> set[str]:
    out = set()
    for group in re.findall(r"\(([^)]*)\)", text):
        for t in re.split(r"[,;/\s]+", group):
            t = t.strip().strip(".:").lower()
            if len(t) >= 3 and t not in STOP and re.fullmatch(r"[a-z0-9][a-z0-9_\-]*", t) and not t.isdigit():
                out.add(t)
    return out


PROJECT = Path(__file__).resolve().parents[1]
ASSETS = PROJECT / 'app/src/main/assets'


def main(repo: Path, out: Path, feed: bool = False) -> None:
    license_file = repo / 'LICENSE'
    expected = (ASSETS / 'licenses/CleanYourTV-LICENSE.txt').read_text(encoding='utf-8').strip()
    if license_file.is_symlink() or license_file.read_text(encoding='utf-8').strip() != expected:
        raise ValueError('CleanYourTV license changed; review before publishing')
    examples = repo / "examples"
    if examples.is_symlink():
        raise ValueError('Expected a directory of examples')
    profiles = []
    stats: dict[str, Counter] = defaultdict(Counter)
    notes: dict[str, Counter] = defaultdict(Counter)

    for folder in sorted(p for p in examples.iterdir() if p.is_dir()):
        lst = folder / "debloat.txt"
        if folder.is_symlink() or lst.is_symlink() or (folder / 'tv.json').is_symlink():
            raise ValueError('Unexpected symlink in examples')
        if not lst.exists():
            continue
        meta = {}
        if (folder / 'tv.json').exists():
            meta = json.loads((folder / 'tv.json').read_text(encoding='utf-8'))
        lines = lst.read_text(encoding='utf-8').splitlines()
        header = lines[0] if lines else ""
        pkgs = []
        seen = set()
        for line in lines:
            m = ACTIVE_RE.match(line)
            state = 1
            if not m:
                m = COMMENTED_RE.match(line)
                state = 0
            if not m:
                continue
            pkg, note = m.group(1), (m.group(2) or "").strip()
            # отсекаем домены/пути из прозы заголовка
            if pkg in seen or pkg.count(".") < 1 or pkg.split(".")[0] in {"www", "http"}:
                continue
            seen.add(pkg)
            pkgs.append([pkg, state, note[:160]])
            stats[pkg]["a" if state else "c"] += 1
            if note:
                notes[pkg][note[:160]] += 1
        if not pkgs:
            continue
        keys = tokens(meta.get("tv", "")) | tokens(header)
        brand = meta.get("brand") or folder.name.split("-")[0]
        if len(pkgs) > 1500 or len(keys) > 100 or any(len(pkg) > 255 for pkg in seen):
            raise ValueError(f'Unexpected profile size in {folder.name}; review before publishing')
        # Some titles contain hundreds of characters of regional aliases. Match on
        # the complete text above, but keep the TV heading short enough to display.
        title = ' '.join(meta.get('tv', '').split()) or folder.name
        profiles.append({
            "id": folder.name,
            "title": title if len(title) <= 160 else title[:159].rstrip() + '…',
            "os": meta.get("os", ""),
            "brand": brand.lower(),
            "keys": sorted(keys),
            "pkgs": pkgs,
        })

    packages = {
        pkg: {"a": c["a"], "c": c["c"], "n": (notes[pkg].most_common(1)[0][0] if notes[pkg] else "")}
        for pkg, c in stats.items()
    }
    commit, timestamp = subprocess.check_output(
        ['git', '-C', str(repo), 'show', '-s', '--format=%H %ct', 'HEAD'], text=True).split()
    rev = commit[:7]
    db = {
        "source": "CleanYourTV (MIT License) https://github.com/Gathin23/cleanyourtv",
        "revision": rev,
        "profiles": profiles,
        "packages": packages,
    }
    encoded = json.dumps(db, ensure_ascii=False, separators=(",", ":")).encode('utf-8')
    if not 400 <= len(profiles) <= 2500 or not 1500 <= len(packages) <= 20000 or len(encoded) > 3 * 1024 * 1024:
        raise ValueError('Unexpected dataset size; review before publishing')
    manifest = dict(schema=1, revision=rev, timestamp=int(timestamp), profiles=len(profiles),
                    packages=len(packages), size=len(encoded), sha256=hashlib.sha256(encoded).hexdigest())
    metadata = out.with_name('debloat_manifest.json')
    if feed and out.exists():
        previous = json.loads(out.read_bytes())
        prior = json.loads(metadata.read_bytes())
        if previous['profiles'] == profiles and previous['packages'] == packages:
            print('No changes to the recommendations.')
            return
        if int(timestamp) <= prior['timestamp'] or any(manifest[k] < prior[k] * .9 for k in ('profiles', 'packages')):
            raise ValueError('Older or substantially smaller database; manual review required')
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(encoded)
    metadata.write_bytes((json.dumps(manifest, separators=(',', ':')) + '\n').encode())
    print(f"{len(profiles)} профилей, {len(packages)} пакетов -> {out} ({out.stat().st_size // 1024} KB)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('repo', type=Path)
    parser.add_argument('out', nargs='?', type=Path, default=ASSETS / 'debloat_db.json')
    parser.add_argument('--feed', action='store_true', help='Only publish changed recommendations')
    args = parser.parse_args()
    main(args.repo, args.out, args.feed)
