"""python tools/test_dialogue_walk.py"""
import copy
import unittest

import dialogue_walk as w


def ask(oid, nxt=None, **more):
    return {"id": oid, "text": oid, **({"next": nxt} if nxt else {}), **more}


def flag(name, kind="flag"):
    return {"type": kind, "flag": name}


GOOD = {
    "entries": [
        {"node": "crab", "if": [{"type": "chance", "percent": 6}, flag("a_crab", "noflag")]},
        {"node": "bones_tin", "if": [flag("a_q_bones_taken"), flag("a_q_bones_done", "noflag"), {"type": "has", "item": "bone"}]},
        {"node": "greet"},
    ],
    "nodes": {
        "crab": {"text": "", "do": [flag("a_crab")], "options": [ask("snap", "crab2")]},
        "crab2": {"text": "", "options": [ask("thanks", "greet", once=True), ask("bye", "greet")]},
        "greet": {"text": "", "options": [ask("work", "jobs"), ask("bye2")]},
        "jobs": {"text": "", "options": [ask("bones", "q_bones", **{"if": [flag("a_q_bones_taken", "noflag")]}), ask("back", "greet")]},
        "q_bones": {"text": "", "options": [ask("yes", "greet", do=[flag("a_q_bones_taken")]), ask("no", "greet")]},
        "bones_tin": {"text": "", "options": [ask("give", "paid"), ask("later", "greet")]},
        "paid": {"text": "", "options": [ask("pay", "greet", once=True, **{
            "if": [{"type": "has", "item": "bone"}], "do": [{"type": "take", "item": "bone"}, flag("a_q_bones_done")]})]},
    },
}


class WalkTest(unittest.TestCase):
    def walk(self, change=lambda n, d: None):
        d = copy.deepcopy(GOOD)
        change(d["nodes"], d)
        return w.report({"A": d})["A"]

    def assertFinds(self, text, change):
        errors, warnings = self.walk(change)
        self.assertTrue(any(text in e for e in errors + warnings), (errors, warnings))

    def test_a_good_talk_has_nothing_to_report(self):
        self.assertEqual(([], []), self.walk())

    def test_an_offer_that_stays_after_it_was_taken(self):
        self.assertFinds("still leads to a_q_bones", lambda n, d: n["jobs"]["options"][0].pop("if"))

    def test_a_scene_left_with_a_spent_answer(self):
        self.assertFinds("crab2: every answer can be gone", lambda n, d: n["crab2"]["options"].pop())

    def test_a_circle(self):
        def circle(n, d):
            n["crab2"]["options"] = [ask("again", "crab")]
        self.assertFinds("crab2: no answer leads out", circle)

    def test_a_scene_that_opens_again_the_same_day(self):
        self.assertFinds("opens by chance", lambda n, d: n["crab"].pop("do"))

    def test_quests_that_cannot_be_taken_or_handed_in(self):
        self.assertFinds("a_q_bones: can never be taken", lambda n, d: n["jobs"]["options"].pop(0))
        self.assertFinds("a_q_bones: can be taken but never handed in", lambda n, d: d["entries"].pop(1))

    def test_a_quest_only_offered_by_luck(self):
        def luck(n, d):
            n["jobs"]["options"].pop(0)
            n["crab"]["options"] = [ask("dig", "q_bones", **{"if": [flag("a_q_bones_taken", "noflag")]}), ask("snap", "crab2")]
        self.assertFinds("a_q_bones: only offered by luck", luck)


if __name__ == "__main__":
    unittest.main()
