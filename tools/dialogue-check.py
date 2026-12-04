"""Checks dialogue files the way the plugin reads them, and can lay out their trees for the editor.

    python tools/dialogue-check.py src/main/resources/dialogue/jimmy*.json [--layout]

Errors: bad JSON, links to missing nodes, more than 3 answers, repeated once ids (in a file or across the files given),
item ids not in tools/dialogue-editor/known-items.txt, answers or speech that don't fit, unreachable nodes, non-ASCII,
answers that take items without checking for them (has), repeatable +rep (rep farming), and quests (a flag ending in
_taken) that nothing ever reads, so they can't be turned in. Also the quest log's `quests` block (a title and summary
per quest that fit its rows), and its cross-NPC steps (entries with `taken`): their flags must be set in some file
given, their `at` NPC's file must be given too, and their hand-in node(s) must exist there.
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
COND = {"flag", "noflag", "rep", "permission", "tag", "chance", "has"}
ACT = {"item", "take", "rep", "flag", "unflag", "command", "sound"}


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
            if a.get("type") in ("item", "take") and a.get("item") not in KNOWN:
                errs.append(f"{where}: unknown item {a.get('item')}")
    def conds(where, lst):
        for c in lst or []:
            if c.get("type") not in COND:
                errs.append(f"{where}: unknown condition {c.get('type')}")
            if c.get("type") == "has" and c.get("item") not in KNOWN:
                errs.append(f"{where}: unknown item {c.get('item')}")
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
        if any(a.get("type") == "take" for a in n.get("do", [])):
            errs.append(f"{nid}: take on a node (put it on the answer, next to a has check)")
        if not n.get("once") and any(a.get("type") == "rep" and (a.get("amount") or 0) > 0 and not a.get("once") for a in n.get("do", [])):
            errs.append(f"{nid}: +rep every time the node is shown (make the node once-only)")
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
            if o.get("next") and o["next"] not in ("@hub", "@chat") and o["next"] not in nodes:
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
            has = {}
            for c in o.get("if", []) or []:
                if c.get("type") == "has":
                    has[c.get("item")] = has.get(c.get("item"), 0) + (c.get("amount") or 1)
            takes = {}
            for a in o.get("do", []) or []:
                if a.get("type") == "take":
                    takes[a.get("item")] = takes.get(a.get("item"), 0) + (a.get("amount") or 1)
            for item, amount in takes.items():
                if has.get(item, 0) < amount:
                    errs.append(f"{where}: takes {amount}x {item} but only checks for {has.get(item, 0)} (add a has condition)")
            for a in o.get("do", []) or []:
                f = a.get("flag") or ""
                if a.get("type") == "flag" and "_q_" in f and f.endswith("_done") and not takes:
                    errs.append(f"{where}: completes quest {f[:-5]} without taking anything (add has + take)")
            if not o.get("once") and any(a.get("type") == "rep" and (a.get("amount") or 0) > 0 and not a.get("once") for a in o.get("do", [])):
                errs.append(f"{where}: +rep on a repeatable answer (rep farming; make the answer or the rep action once-only)")
            if any(a.get("type") in ("item", "command") and not a.get("once") for a in o.get("do", [])) and not o.get("once") and not o.get("daily"):
                warns.append(f"{where}: gives an item but isn't once-only (repeatable reward)")
    # quests: every <x>_taken flag set somewhere must be read by a condition (the turn-in)
    flags_set, flags_read = set(), set()
    def scan(lst, into):
        for x in lst or []:
            if x.get("type") in ("flag",) and x.get("flag"):
                into.add(x["flag"])
    for e in entries:
        scan(e.get("if"), flags_read)
    for n in nodes.values():
        scan(n.get("do"), flags_set)
        for o in n.get("options", []):
            scan(o.get("do"), flags_set)
            scan(o.get("if"), flags_read)
    for f in sorted(flags_set):
        if f.endswith("_taken") and f not in flags_read:
            errs.append(f"quest flag {f} is never checked: the quest can't be turned in")
    # the quest log's titles and summaries (Npc3QuestLog): one per quest, short enough for its rows and details
    quests = {f[:-len("_taken")] for f in flags_set if f.endswith("_taken")}
    meta = d.get("quests") or {}
    steps = {q for q, m in meta.items() if isinstance(m, dict) and "taken" in m and q not in quests}
    for q in sorted(quests | steps):
        m = meta.get(q)
        if not m:
            (errs if meta else warns).append(f"quest {q} has no title/summary in the quests block (the quest log shows its id)")
            continue
        if width(m.get("title", "")) > 84:
            errs.append(f"quest {q}: title '{m.get('title')}' is too wide for the quest log row (84 px)")
        if not m.get("summary"):
            warns.append(f"quest {q}: no summary")
        elif len(pages_of(m["summary"], 156)) > 3:
            errs.append(f"quest {q}: summary runs past 3 lines in the quest log")
        for k in ("title", "summary"):
            if not str(m.get(k, "")).isascii():
                errs.append(f"quest {q}: {k} isn't plain ASCII")
    for q in sorted(set(meta) - quests - steps):
        warns.append(f"quests block names {q}, which no answer sets _taken for")
    # @chat picks a daily opener (the last entry with "also") or a node from the file's "chat" list
    openers = next((e for e in reversed(entries) if e.get("also")), None)
    chat_pool = ([openers["node"]] + openers["also"] if openers else []) + d.get("chat", [])
    for c in d.get("chat", []):
        if c not in nodes:
            errs.append(f"chat list names missing node {c}")
    if any(o.get("next") == "@chat" for n in nodes.values() for o in n.get("options", [])) and not chat_pool:
        errs.append("an answer leads to @chat but there are no openers or chat nodes to pick from")
    # reachability
    seen, stack = set(), list(pool)
    while stack:
        i = stack.pop()
        if i in seen or i not in nodes:
            continue
        seen.add(i)
        for o in nodes[i].get("options", []):
            if o.get("next") == "@chat":
                stack += chat_pool
            elif o.get("next") and o["next"] != "@hub":
                stack.append(o["next"])
    for nid in nodes:
        if nid not in seen:
            errs.append(f"{nid}: unreachable")
    return d, errs, warns


def pages_of(text, room):
    """Word-wraps like Npc3TalkLayout.cardWrap (without its line limit)."""
    lines, line = [], ""
    for word in text.split(" "):
        cand = word if not line else line + " " + word
        if width(cand) <= room or not line:
            line = cand
        else:
            lines.append(line)
            line = word
    return lines + [line]


def layout(d):
    nodes = d["nodes"]
    depth, order, queue = {}, [], [(e["node"], 0) for e in d.get("entries", [])]
    while queue:
        i, k = queue.pop(0)
        if i not in nodes or i in depth:
            continue
        depth[i] = k; order.append(i)
        queue += [(o["next"], k + 1) for o in nodes[i].get("options", []) if o.get("next") and o["next"] not in ("@hub", "@chat")]
    for i in nodes:
        if i not in depth:
            depth[i] = max(depth.values(), default=0) + 1; order.append(i)
    rows = {}
    for i in order:
        r = rows[depth[i]] = rows.get(depth[i], -1) + 1
        nodes[i]["editor"] = {"x": 40 + depth[i] * 370, "y": 40 + r * 250}


def as_list(v):
    return [v] if isinstance(v, str) else list(v or [])


def check_steps(docs):
    """Cross-NPC quest steps (a `quests` entry with `taken`, see docs/dialogue.md "Quest log and Quests row"). Returns
    {path: [errors]}: flags nobody sets, a hand-in NPC whose file wasn't given, hand-in nodes that don't exist there."""
    by_npc = {d.get("npc", Path(p).stem).lower(): (p, d) for p, d in docs.items()}
    by_npc.update({Path(p).stem.lower(): (p, d) for p, d in docs.items()})
    flags_set = set()
    for d in docs.values():
        for n in d.get("nodes", {}).values():
            for lst in [n.get("do")] + [o.get("do") for o in n.get("options", [])]:
                flags_set |= {a["flag"] for a in lst or [] if a.get("type") == "flag" and a.get("flag")}
    out = {}
    for path, d in docs.items():
        errs = out.setdefault(path, [])
        for q, m in (d.get("quests") or {}).items():
            if not isinstance(m, dict) or "taken" not in m:
                continue
            taken, done = as_list(m.get("taken")), as_list(m.get("done")) or [q + "_done"]
            if not taken:
                errs.append(f"quest {q}: empty taken list")
            for f in taken + done:
                if f not in flags_set:
                    errs.append(f"quest {q}: flag {f} is never set in the files given")
            at = m.get("at") or d.get("npc") or Path(path).stem
            if at.lower() not in by_npc:
                errs.append(f"quest {q}: hand-in NPC {at} isn't among the files given"); continue
            tp, td = by_npc[at.lower()]
            nodes = as_list(m.get("node")) or [e["node"] for e in td.get("entries", []) if all({"type": "flag", "flag": f} in (e.get("if") or []) for f in taken)]
            if not nodes:
                errs.append(f"quest {q}: no hand-in at {at} (no entry there opens on {', '.join(taken)}; name one with node)")
            for n in nodes:
                if n not in td.get("nodes", {}):
                    errs.append(f"quest {q}: hand-in node {n} doesn't exist in {Path(tp).name}")
    return out


if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    seen_once, bad = {}, 0
    docs = {}
    for path in args:
        try:
            docs[path] = json.loads(Path(path).read_text(encoding="utf-8"))
        except Exception:
            pass
    step_errs = check_steps(docs)
    for path in args:
        try:
            d, errs, warns = check(path, seen_once)
        except Exception as ex:
            print(f"{path}: ERROR {ex}"); bad += 1; continue
        errs += step_errs.get(path, [])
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
