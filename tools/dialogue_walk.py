"""Walks every conversation of the NPCs given, the way a player would: takes each quest, hands it in, and asks around again.

    python tools/dialogue_walk.py npcs.json        (the same files as dialogue-check.py; give every NPC at once)

Errors, for any point on the way:
- an answer still leads to a quest that was already taken, or offers it again
- a line can leave the player without any answer but "Farewell."
- a circle of lines no answer leads out of
- a quest that can never be taken, or never be handed in
Warnings: a scene that opens by chance and can open again right away, and a quest that is only offered by luck.

Two walks are made: one takes every quest before it hands any in, the other hands each one in at once and picks them the other way round. What a player
carries, their reputation, a once-only answer and a chance can go either way, so a line counts as a dead end when it is
one for any of them. The thank-you after a hand-in is left out: it is only reached with the items and takes them.
"""
import importlib.util
import json
import sys
from pathlib import Path

LUCK = {"chance"}
MAYBE = {"has", "rep", "permission", "tag"}


def flags_of(actions):
    return {a["flag"].lower() for a in actions or [] if a.get("type") == "flag"}


def unflags_of(actions):
    return {a["flag"].lower() for a in actions or [] if a.get("type") == "unflag"}


def takes(option):
    return any(a.get("type") == "take" for a in option.get("do") or [])


def flags_pass(conditions, flags):
    return all((c["flag"].lower() in flags) == (c["type"] == "flag") for c in conditions or [] if c["type"] in ("flag", "noflag"))


def kinds(conditions):
    return {c["type"] for c in conditions or []}


class Talk:
    def __init__(self, npc, dialogue):
        self.npc, self.d, self.nodes = npc, dialogue, dialogue["nodes"]
        self.entries = dialogue.get("entries", [])
        self.root = self.entries[-1]["node"] if self.entries else None
        openers = next((e for e in reversed(self.entries) if e.get("also")), None)
        self.chat = ([openers["node"]] + openers["also"] if openers else []) + dialogue.get("chat", [])
        # node -> the quests its answers take on; the quest -> its accept answers
        self.offers = {}
        for k, n in self.nodes.items():
            for o in n.get("options", []):
                for f in flags_of(o.get("do")):
                    if "_q_" in f and f.endswith("_taken"):
                        self.offers.setdefault(k, set()).add(f)
        self._reads = None
        self.quests = set().union(*self.offers.values()) if self.offers else set()

    def reads(self):
        """the flags this dialogue asks about"""
        if self._reads is None:
            asks = [e.get("if") for e in self.entries] + [o.get("if") for n in self.nodes.values() for o in n.get("options", [])]
            self._reads = {c["flag"].lower() for lst in asks for c in lst or [] if c.get("flag")}
        return self._reads

    def starts(self, flags, luck):
        out = []
        for e in self.entries:
            if not flags_pass(e.get("if"), flags) or (not luck and kinds(e.get("if")) & LUCK):
                continue
            out += [e["node"]] + e.get("also", [])
            if not kinds(e.get("if")) & (LUCK | MAYBE):
                break
        return [n for n in out if n in self.nodes]

    def answers(self, node, flags, luck=True):
        """what may show"""
        return [o for o in self.nodes[node].get("options", []) if flags_pass(o.get("if"), flags) and (luck or not kinds(o.get("if")) & LUCK)]

    def sure(self, node, flags):
        """what shows whatever the player carries, was told before or is liked"""
        return [o for o in self.answers(node, flags) if not o.get("once") and not o.get("daily") and not kinds(o.get("if")) & (LUCK | MAYBE)]

    def after(self, option):
        n = option.get("next")
        return self.chat if n == "@chat" else [n] if n in self.nodes else []

    def reach(self, flags, luck=True):
        seen, stack = [], self.starts(flags, luck)
        known = set()
        while stack:
            k = stack.pop()
            if k in known:
                continue
            known.add(k)
            seen.append(k)
            for o in self.answers(k, flags, luck):
                stack += self.after(o)
        return seen

    def problems(self, flags):
        errs = set()
        seen = self.reach(flags)
        reached = set(seen)
        paid = {k for k, n in self.nodes.items() if any(takes(o) for o in n.get("options", []))}
        for k in seen:
            for o in self.answers(k, flags):
                for f in flags_of(o.get("do")):
                    if f in self.quests and f in flags:
                        errs.add(f"{k}/{o['id']}: offers {f[:-6]} again after it was taken")
                nxt = o.get("next")
                gone = self.offers.get(nxt, set())
                if gone and gone <= flags and self.offers.get(k) != gone:
                    errs.add(f"{k}/{o['id']}: still leads to {', '.join(sorted(q[:-6] for q in gone))} after it was taken")
            if self.nodes[k].get("options") and not self.sure(k, flags) and k not in paid:
                errs.add(f"{k}: every answer can be gone")
        # lines with a way out: an answer that closes the talk or goes to the hub or back to the main menu
        out = {k for k in reached if k == self.root or not self.nodes[k].get("options") or k in paid
               or any(o.get("next") in (None, "@hub", "@chat") for o in self.sure(k, flags))}
        grew = True
        while grew:
            grew = False
            for k in reached - out:
                if any(set(self.after(o)) & out for o in self.sure(k, flags)):
                    out.add(k); grew = True
        errs |= {f"{k}: no answer leads out of this circle" for k in reached - out if self.sure(k, flags)}
        return errs


def walk(talks, hand_in_first, luck=True, last=False):
    """Plays every quest of every NPC to the end; [last]: takes the last one offered first. Returns ({npc: errors}, flags at the end)."""
    flags, errs, checked = set(), {t.npc: set() for t in talks}, {}
    moved = True
    while moved:
        moved = False
        for t in talks:
            while True:
                mine = frozenset(flags & t.reads())
                if mine not in checked.setdefault(t.npc, set()):
                    checked[t.npc].add(mine)
                    errs[t.npc] |= t.problems(flags)
                seen = t.reach(flags, luck)
                picks = [o for k in seen for o in t.answers(k, flags, luck)][::-1 if last else 1]
                take = next((o for o in picks if (flags_of(o.get("do")) & t.quests) - flags), None)
                give = next((o for o in picks if takes(o) and any(f.endswith("_done") for f in flags_of(o.get("do")) - flags)), None)
                pick = (give or take) if hand_in_first else (take or give)
                if pick:
                    new = flags_of(pick.get("do"))
                else:
                    # nothing left to take or hand in: hear and answer everything else once
                    new = set().union(set(), *(flags_of(t.nodes[k].get("do")) for k in seen), *(flags_of(o.get("do")) for o in picks))
                if not new - flags:
                    break
                flags |= new
                moved = True
    return errs, flags


def again(t):
    """Scenes that open by chance and don't close themselves: the roll holds all day, so they open every talk that day."""
    for e in t.entries:
        if not kinds(e.get("if")) & LUCK or e["node"] not in t.nodes:
            continue
        sets, clears = flags_of(t.nodes[e["node"]].get("do")), unflags_of(t.nodes[e["node"]].get("do"))
        if flags_pass(e.get("if"), (({c["flag"].lower() for c in e["if"] if c["type"] == "flag"}) | sets) - clears):
            yield f"entry {e['node']}: opens by chance and nothing keeps it from opening again (the plugin shows it once a day)"


def report(docs):
    """{npc: (errors, warnings)} for the dialogues given."""
    talks = [Talk(npc, d) for npc, d in docs.items()]
    out = {t.npc: (set(), list(again(t))) for t in talks}
    ever = set()
    for hand_in_first, last in ((False, False), (True, True)):
        errs, flags = walk(talks, hand_in_first, last=last)
        ever |= flags
        for t in talks:
            out[t.npc][0].update(errs[t.npc])
            for f in t.quests & flags:
                if f[:-6] + "_done" not in flags:
                    out[t.npc][0].add(f"{f[:-6]}: can be taken but never handed in")
    # quests that shut each other out are fine as long as each can be taken in one of the walks
    for t in talks:
        for f in t.quests - ever:
            out[t.npc][0].add(f"{f[:-6]}: can never be taken")
    sober = set().union(*(walk(talks, True, luck=False, last=last)[1] for last in (False, True)))
    for t in talks:
        for f in sorted(t.quests - sober):
            if not any(f[:-6] in e for e in out[t.npc][0]):
                out[t.npc][1].append(f"{f[:-6]}: only offered by luck")
    return {npc: (sorted(e), w) for npc, (e, w) in out.items()}


def main(paths):
    spec = importlib.util.spec_from_file_location("dialogue_check", Path(__file__).with_name("dialogue-check.py"))
    check = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(check)
    docs = {}
    for path in paths:
        docs.update(check.dialogues(path, json.loads(Path(path).read_text(encoding="utf-8"))))
    bad = 0
    for npc, (errs, warns) in report(docs).items():
        print(f"{npc}: {len(errs)} errors, {len(warns)} warnings")
        for e in errs:
            print("  ERROR", e)
        for w in warns:
            print("  warn ", w)
        bad += len(errs)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
