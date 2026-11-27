#!/usr/bin/env python3
"""Brand extras for phones (Bloatless 1.2.0): UAD-ng's list, turned into phone-extras.tsv.

Reads Universal Android Debloater Next Generation's resources/assets/uad_lists.json (GPL-3.0-or-later,
like Bloatless since 1.2.0) and writes the tab-separated file the app bundles in :core:spec:

    # uad-ng <commit> schema 1
    package<TAB>tier<TAB>group<TAB>name<TAB>neededBy<TAB>description

tier: R (Recommended) or A (Advanced); Expert and Unsafe entries are dropped. group: ADS when our
facts.tsv says ads/tracking or the description talks about ads, analytics, telemetry or tracking;
else BRAND (UAD Oem), PARTNER (Misc), GOOGLE, CARRIER or AOSP. name: names.tsv, else a short first
line of the description, else the package id's last part.

    python3 -I tools/bloatless-extras/make.py uad_lists.json facts.tsv names.tsv out.tsv --commit SHA --careful careful.tsv

Stdlib only. See README.md beside this file for refreshing the list.
"""
import argparse
import json
import re
import sys

PKG_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$")
ADS_RE = re.compile(r"\b(ads?|advert\w*|analytics|telemetry|tracking|tracker\w*|usage data|data collection)\b", re.I)
URL_IN_PARENS = re.compile(r"\s*\(\s*https?://[^)]*\)")
URL = re.compile(r"https?://\S+")
TIERS = {"Recommended": "R", "Advanced": "A"}
GROUPS = {"Oem": "BRAND", "Misc": "PARTNER", "Google": "GOOGLE", "Carrier": "CARRIER", "Aosp": "AOSP"}


def clean(text):
    return " ".join(text.replace("\t", " ").split())


def shorten(text, limit=160):
    text = clean(URL.sub("", URL_IN_PARENS.sub("", text)))
    if len(text) <= limit:
        return text
    m = re.search(r"[.!?](\s|$)", text[40:limit])
    if m:
        return text[: 40 + m.start() + 1]
    return text[: limit - 1].rstrip() + "…"


GENERIC = {"api", "app", "apps", "service", "services", "overlay", "provider", "providers", "ui", "core", "android", "google",
           "com", "org", "net", "global", "res", "resources", "client", "plugin", "stub", "base", "system"}


def name_from_id(pkg):
    """A readable name from the package id: 'com.google.android.adservices.api' -> 'Adservices',
    'com.android.systemui.auto_generated_rro_product__' -> 'Systemui overlay'."""
    segs = pkg.split(".")
    last = segs[-1]
    if "rro" in last.lower():
        base = next((x for x in reversed(segs[:-1]) if x.lower() not in GENERIC), segs[0])
        return f"{base.replace('_', ' ').strip().capitalize()} overlay"
    meaningful = [x for x in segs if x.lower() not in GENERIC] or [last]
    words = meaningful[-1].replace("_", " ").strip()
    return (words[:1].upper() + words[1:]) if words else last


def read_tsv(path, fields):
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            if not line.strip() or line.startswith("#"):
                continue
            parts = line.rstrip("\n").split("\t")
            if len(parts) != fields:
                sys.exit(f"{path}: expected {fields} fields: {line!r}")
            out[parts[0]] = parts[1:]
    return out


def row(pkg, entry, categories, names):
    lines = [l.strip() for l in entry.get("description", "").splitlines() if l.strip()]
    first = clean(URL_IN_PARENS.sub("", lines[0])) if lines else ""
    # A short first line is the app's name, unless it reads as a sentence ("Hidden menu that only shows:").
    titled = bool(first) and len(first) <= 40 and not first.endswith(":") and len(first.split()) <= 5
    rest = lines[1:] if titled and len(lines) > 1 else lines
    head = re.split(r" \(| - | -- |\. |: | is | are ", first)[0].strip(" .,") if first else ""
    good_head = 3 <= len(head) <= 40 and not head.endswith(":") and len(head.split()) <= 5
    name = names.get(pkg) or (first.strip(' ."') if titled else head.strip(' ."') if good_head else name_from_id(pkg))
    description = shorten(" ".join(rest)) or name
    whole = " ".join(lines)
    if categories.get(pkg) in ("ads", "tracking") or ADS_RE.search(whole):
        group = "ADS"
    else:
        group = GROUPS[entry["list"]]
    needed = ",".join(p for p in entry.get("neededBy", []) if PKG_RE.match(p))
    return [pkg, TIERS[entry["removal"]], group, clean(name), needed, description]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("uad")
    ap.add_argument("facts")
    ap.add_argument("names")
    ap.add_argument("out")
    ap.add_argument("--careful", default=None, help="careful.tsv: Recommended packages shown unticked (Advanced)")
    ap.add_argument("--commit", required=True)
    a = ap.parse_args()
    if not re.fullmatch(r"[0-9a-f]{7,40}", a.commit):
        sys.exit("--commit must be a git sha")
    with open(a.uad, encoding="utf-8") as f:
        uad = json.load(f)
    categories = {k: v[2] for k, v in read_tsv(a.facts, 4).items()}
    names = {k: v[0] for k, v in read_tsv(a.names, 2).items()}
    careful = set(read_tsv(a.careful, 2)) if a.careful else set()
    rows, dropped = [], 0
    for pkg in sorted(uad):
        e = uad[pkg]
        if e.get("removal") not in TIERS or e.get("list") not in GROUPS:
            continue
        if not PKG_RE.match(pkg):
            dropped += 1
            print(f"warning: not a package id: {pkg!r}", file=sys.stderr)
            continue
        r = row(pkg, e, categories, names)
        if pkg in careful:
            r[1] = "A"   # Bloatless's own safety overlay: never ticked by default
        rows.append(r)
    with open(a.out, "w", encoding="utf-8") as f:
        f.write(f"# uad-ng {a.commit[:7]} schema 1\n")
        for r in rows:
            f.write("\t".join(r) + "\n")
    print(f"{len(rows)} packages written, {dropped} dropped", file=sys.stderr)


if __name__ == "__main__":
    main()
