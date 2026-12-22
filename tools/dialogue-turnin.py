"""Adds quest turn-ins to an NPC's dialogue from a small spec, so a quest you took (flag <quest>_taken) can be handed in.

    psql ... -Atc "SELECT document FROM sneakynpcs.npcs WHERE id = 'JimmySlums'" > JimmySlums.json
    python tools/dialogue-turnin.py JimmySlums.json spec.json

It rewrites the file (an NPC document, docs/npc-content.md, or a bare dialogue); check it with dialogue-check.py, then
save it with save_npc.

The spec is a JSON list, one object per quest:

    {"quest": "slums_q_bread",                     flags slums_q_bread_taken / slums_q_bread_done
     "items": [["item-goo", 3]],                    what the quest asks for: checked (has) and taken (take)
     "notice": "Is that GOO? For my bread?",        Jimmy spots the items (the turn-in opener)
     "give": "Here's your goo.",                    answer that hands them over
     "later": "Not yet, Jimmy.",                    optional; answer that keeps them (default "Not yet.")
     "done": "Muk bread! Here, take this.",         thanks line (new quests)
     "thanks": "Enjoy, Jimmy.",                     answer that collects the reward
     "reward": [["item-holyWrit", 2]], "rep": 2}    once-only reward (rep is optional)

What it adds for a new quest: an entry (taken, not done, carries the items) to a notice node with give/later answers;
give leads to a thanks node whose once-only answer takes the items, pays the reward and sets <quest>_done.

For a quest that already has a payoff node, give "existing": "<node id>" instead of done/thanks/reward: the notice's
give answer leads there, and every answer in that node that sets <quest>_done or gives an item gets the has checks and
take actions (and sets <quest>_done if it didn't). Answers elsewhere that read <quest>_taken and lead to that node get
the has checks too. With "entry": true there's no notice node: the existing entry that opens on <quest>_taken gets the
has checks instead (for payoff scenes that already open the talk).
"""
import json
import sys
from pathlib import Path


def short(quest):
    return quest.replace("_q_", "_")


def run(path, spec):
    content = json.loads(Path(path).read_text(encoding="utf-8"))
    d = content["dialogue"] if "format" in content else content
    nodes, entries = d["nodes"], d["entries"]
    hub = entries[-1]["node"]
    done_log = []
    for q in spec:
        quest = q["quest"]
        taken, done = f"{quest}_taken", f"{quest}_done"
        items = [(i, int(n)) for i, n in q["items"]]
        has = [{"type": "has", "item": i, "amount": n} for i, n in items]
        take = [{"type": "take", "item": i, "amount": n} for i, n in items]
        gate = [{"type": "flag", "flag": taken}, {"type": "noflag", "flag": done}]
        tin = f"{short(quest)}_tin"
        target = q.get("existing")
        if target:
            if target not in nodes:
                sys.exit(f"{quest}: existing node {target} not found")
            for o in nodes[target].get("options", []):
                pays = any(a.get("type") == "item" for a in o.get("do", []))
                sets = any(a.get("type") == "flag" and a.get("flag") == done for a in o.get("do", []))
                if not (pays or sets) or any(c.get("type") == "has" for c in o.get("if", [])):
                    continue
                o.setdefault("if", []).extend(json.loads(json.dumps(has)))
                o["do"] = json.loads(json.dumps(take)) + o.get("do", [])
                if not sets:
                    o["do"].append({"type": "flag", "flag": done})
            for n in nodes.values():
                for o in n.get("options", []):
                    reads = any(c.get("type") == "flag" and c.get("flag") == taken for c in o.get("if", []))
                    if reads and o.get("next") == target and not any(c.get("type") == "has" for c in o["if"]):
                        o["if"].extend(json.loads(json.dumps(has)))
            if q.get("entry"):
                hit = [e for e in entries if e.get("node") == target or any(c.get("flag") == taken for c in e.get("if", []))]
                if not hit:
                    sys.exit(f"{quest}: no entry opens on {taken}")
                for e in hit:
                    if not any(c.get("type") == "has" for c in e.get("if", [])):
                        e.setdefault("if", []).extend(json.loads(json.dumps(has)))
                done_log.append(f"{quest}: existing payoff {target} (entry) now needs and takes {items}")
                continue
            give_next = target
        else:
            give_next = f"{short(quest)}_tdone"
            if give_next in nodes:
                sys.exit(f"{quest}: {give_next} already exists")
            reward = [{"type": "item", "item": i, "amount": int(n)} for i, n in q.get("reward", [])]
            if q.get("rep"):
                reward.append({"type": "rep", "amount": q["rep"]})
            nodes[give_next] = {
                "text": q["done"],
                "options": [{"id": f"{quest}_tdone_paid", "text": q["thanks"], "next": hub, "once": True,
                             "if": json.loads(json.dumps(has)),
                             "do": take + reward + [{"type": "flag", "flag": done}]}],
            }
        if tin in nodes:
            sys.exit(f"{quest}: {tin} already exists")
        nodes[tin] = {
            "text": q["notice"],
            "options": [
                {"id": f"{quest}_tin_give", "text": q["give"], "next": give_next, "if": json.loads(json.dumps(has))},
                {"id": f"{quest}_tin_later", "text": q.get("later", "Not yet."), "next": hub},
            ],
        }
        # before the first entry that can always (or by chance) pass: the catch-all greeting or a chance check-in
        at = next(i for i, e in enumerate(entries) if not e.get("if") or any(c.get("type") == "chance" for c in e["if"]))
        entries.insert(at, {"node": tin, "if": gate + json.loads(json.dumps(has))})
        done_log.append(f"{quest}: {tin} -> {give_next} needs and takes {items}")
    Path(path).write_text(json.dumps(content, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print("\n".join(done_log))


if __name__ == "__main__":
    run(sys.argv[1], json.loads(Path(sys.argv[2]).read_text(encoding="utf-8")))
