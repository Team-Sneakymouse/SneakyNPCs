"""Checks dialogue files the way the plugin reads them, and can lay out their trees for the editor.

    python tools/dialogue-check.py src/main/resources/dialogue/jimmy*.json [--layout]

Errors: bad JSON, links to missing nodes, more than 3 answers, repeated once ids (in a file or across the files given),
item ids not in tools/dialogue-editor/known-items.txt, answers or speech that don't fit, unreachable nodes, non-ASCII.
--layout rewrites each node's editor x/y as a left-to-right tree (what the editor's Auto layout does).
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
W = {}
for line in (ROOT / "src/main/resources/npc3_font.txt").read_text(encoding="utf-8").splitlines():
    p = line.split()
    if p and p[0].isdigit():
        W[int(p[0])] = int(p[1])
KNOWN = {l.strip() for l in (ROOT / "tools/dialogue-editor/known-items.txt").read_text().splitlines() if l.strip() and not l.startswith("#")}
COND = {"flag", "noflag", "rep", "permission", "tag", "chance"}
ACT = {"item", "rep", "flag", "unflag", "command", "sound"}


def width(t):
    return sum(W.get(ord(c) if 32 <= ord(c) <= 126 else 63, 0) for c in t)


def clean(t):
    for a, b in (("‘", "'"), ("’", "'"), ("“", '"'), ("”", '"'), ("…", "..."), ("–", "-"), ("—", "-")):
        t = t.replace(a, b)
    return t


def pages(text):
    room = lambda i: 168 - (64 if i < 6 else 10)
    out, lines = [], []
    def push(l):
        nonlocal lines
        lines.append(l)
        if len(lines) == 10:
            out.append(lines); lines = []
    for para in text.split("\n"):
        line = ""
        for word in para.split(" "):
            cand = word if not line else line + " " + word
            if width(cand) <= room(len(lines)):
                line = cand; continue
            if line:
                push(line)
            line = word
            while width(line) > room(len(lines)):
                cut = line
                while len(cut) > 1 and width(cut) > room(len(lines)):
                    cut = cut[:-1]
                push(cut); line = line[len(cut):]
        push(line)
    if lines:
        out.append(lines)
    return out


def check(path, seen_once):
    errs, warns = [], []
    d = json.loads(Path(path).read_text(encoding="utf-8"))
    nodes = d.get("nodes", {})
    entries = d.get("entries", [])
    if not entries:
        errs.append("no entries")
    pool = [n for e in entries for n in [e.get("node")] + list(e.get("also", []))]
    for n in pool:
        if n not in nodes:
            errs.append(f"entry -> missing node {n}")
    def acts(where, lst):
        for a in lst or []:
            if a.get("type") not in ACT:
                errs.append(f"{where}: unknown action {a.get('type')}")
            if a.get("type") == "item" and a.get("item") not in KNOWN:
                errs.append(f"{where}: unknown item {a.get('item')}")
    def conds(where, lst):
        for c in lst or []:
            if c.get("type") not in COND:
                errs.append(f"{where}: unknown condition {c.get('type')}")
    for e in entries:
        conds("entry", e.get("if"))
    for nid, n in nodes.items():
        for k, raw in enumerate([n.get("text", "")] + list(n.get("alt", []))):
            text = clean(raw)
            tag = nid if k == 0 else f"{nid} alt {k}"
            if not text.strip():
                errs.append(f"{tag}: empty speech")
            if any(ord(c) > 126 for c in text):
                warns.append(f"{tag}: non-ASCII characters show as '?'")
            p = pages(text.replace("{name}", "Bartholomew"))
            if len(p) > 1:
                warns.append(f"{tag}: speech runs to {len(p)} pages")
        acts(nid, n.get("do"))
        opts = n.get("options", [])
        if len(opts) > 3:
            errs.append(f"{nid}: {len(opts)} answers (max 3)")
        if not opts:
            warns.append(f"{nid}: no answers (NPC offers 'Farewell.')")
        for o in opts:
            oid = o.get("id")
            where = f"{nid}/{oid}"
            if not oid:
                errs.append(f"{nid}: answer without id")
            if o.get("next") and o["next"] != "@hub" and o["next"] not in nodes:
                errs.append(f"{where}: -> missing node {o['next']}")
            t = clean(o.get("text", "")).replace("{name}", "Bartholomew")
            if not t:
                errs.append(f"{where}: empty answer")
            if width(t) > 141:
                warns.append(f"{where}: answer is {width(t)}px; cut at 141px in a 3-answer layout")
            if o.get("once"):
                if oid in seen_once:
                    errs.append(f"{where}: once id also used in {seen_once[oid]}")
                seen_once[oid] = path
            conds(where, o.get("if"))
            acts(where, o.get("do"))
            if any(a.get("type") in ("item", "command") for a in o.get("do", [])) and not o.get("once"):
                warns.append(f"{where}: gives an item but isn't once-only (repeatable reward)")
    # reachability
    seen, stack = set(), list(pool)
    while stack:
        i = stack.pop()
        if i in seen or i not in nodes:
            continue
        seen.add(i)
        stack += [o["next"] for o in nodes[i].get("options", []) if o.get("next") and o["next"] != "@hub"]
    for nid in nodes:
        if nid not in seen:
            errs.append(f"{nid}: unreachable")
    return d, errs, warns


def layout(d):
    nodes = d["nodes"]
    depth, order, queue = {}, [], [(e["node"], 0) for e in d.get("entries", [])]
    while queue:
        i, k = queue.pop(0)
        if i not in nodes or i in depth:
            continue
        depth[i] = k; order.append(i)
        queue += [(o["next"], k + 1) for o in nodes[i].get("options", []) if o.get("next") and o["next"] != "@hub"]
    for i in nodes:
        if i not in depth:
            depth[i] = max(depth.values(), default=0) + 1; order.append(i)
    rows = {}
    for i in order:
        r = rows[depth[i]] = rows.get(depth[i], -1) + 1
        nodes[i]["editor"] = {"x": 40 + depth[i] * 370, "y": 40 + r * 250}


if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    seen_once, bad = {}, 0
    for path in args:
        try:
            d, errs, warns = check(path, seen_once)
        except Exception as ex:
            print(f"{path}: ERROR {ex}"); bad += 1; continue
        gifts = sum(1 for n in d["nodes"].values() for o in n.get("options", []) for a in o.get("do", []) if a.get("type") == "item")
        print(f"{path}: {len(d['nodes'])} nodes, {gifts} item rewards, {len(errs)} errors, {len(warns)} warnings")
        for e in errs:
            print("  ERROR", e)
        for w in warns:
            print("  warn ", w)
        bad += len(errs)
        if "--layout" in sys.argv and not errs:
            layout(d)
            Path(path).write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    sys.exit(1 if bad else 0)
