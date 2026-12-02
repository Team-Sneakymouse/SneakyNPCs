# NPC dialogue (Talk)

An NPC with a dialogue file gets a **Talk** row at the top of its NPC Screens hub. Talking opens the talk screen: the
NPC's portrait, their words typing out beside it with a little voice blip every few letters, and then two or three
answers. Two answers show as side-by-side cards, three as stacked numbered bars, one as a single bar. A click skips the
typing; long speech runs onto pages with "Click to continue". Esc goes back to the hub, the X leaves.

![talk screen](npc3_preview.png) (the two right-hand panels)

## Making a dialogue

1. Open `tools/dialogue-editor/index.html` in Chrome or Edge (double-click it, or serve the folder with
   `python -m http.server -d tools/dialogue-editor` if your browser blocks local files).
2. **Open dialogue folder** and pick `src/main/resources/dialogue` in this checkout. Every `*.json` there loads.
   **New dialogue** asks for the NPC id (as in `npc/<id>.yml`); the file is `<id in lower case>.json`.
3. Build the tree: drag a node's header to move it, drag an answer's dot onto a node to link it (drop on empty space
   for a new node), scroll to zoom, drag the background to pan. Edit the selected node on the right.
4. The preview on the right is the real screen: the same art, portraits, font widths, wrapping and timing as the
   plugin. **Play node** types the node out with its voice. **Playtest** walks the whole conversation as a character
   would, with flags, once-only answers and rewards remembered until **Reset memory**.
5. **Save** (Ctrl+S) writes the file. Commit and push SneakyNPCs; the file ships in the jar (no config on the server),
   so it's live on dev after the next restart.

`/sneakynpcs talk <npc> [player]` opens a conversation directly; `/sneakynpcs talkreset [player] [npc]` forgets the
current character's once-only answers and heard nodes (and, without an npc, their flags) for testing.

## Who has a dialogue (2026-11-30)

- Carl the Kobold (small example).
- All 11 Jimmys (102-138 nodes each, 16-21 once-only item rewards each, 12-15 random openers each and several alternate greeting lines), written from the Jimmy quest sheet. They gossip about each other, and five rivalry groups share `jfeud_*` flags for multi-step arcs across two NPCs, each with a double-cross: Brickton / Slums / Royal, Darkvale / Magic School, Dwarven / Grove, Moonbay / Southshire, Goat Town / Sticky. Every Jimmy sets `jimmy_met_<district>` the first time you talk; Goat Town Jimmy's Great Jimmy Census rewards sets of five met Jimmys ("more than five is a waste").
- `python tools/dialogue-check.py src/main/resources/dialogue/*.json [--layout]` checks every file (links, answers, page fit, unreachable nodes, once ids across files, item ids against `tools/dialogue-editor/known-items.txt`) and can lay the trees out for the editor.

## File format

```json
{
  "npc": "CarlTheKobold",
  "label": "Talk", "hint": "Have a word with Carl",
  "voice": { "sound": "minecraft:block.note_block.bit", "pitch": 1.45, "variance": 0.18, "volume": 0.45, "every": 2 },
  "speed": 1,
  "entries": [ { "node": "first_meeting", "if": [ { "type": "noflag", "flag": "carl_met" } ] }, { "node": "greet" } ],
  "nodes": {
    "greet": {
      "text": "Back again! ...",
      "do": [],
      "once": false,
      "options": [
        { "id": "gr_gift", "text": "Got anything for me?", "next": "gift", "once": true,
          "if": [ { "type": "rep", "min": 10 } ], "do": [ { "type": "item", "item": "item-spellThread-dirty", "amount": 1 } ] }
      ],
      "editor": { "x": 800, "y": 100 }
    }
  }
}
```

- **entries**: the conversation starts at the first entry whose `if` passes. An entry with `"also": ["node2", "node3"]`
  picks one of `node` + `also` at random each time (never the same one twice in a row for a player), so an NPC can open
  with a different topic each visit.
- **alt** on a node: other ways to say its `text` (`"alt": ["...", "..."]`); each visit picks one at random. Good for
  the hub line you hear every time.
- **text**: `{name}` is the character's name (SneakyCharacterManager's `%sneakycharacters_character_name_noformat%`, falling back to the display name); PlaceholderAPI placeholders work; a newline starts a new line. Ten lines
  fit on a page (the first six beside the portrait).
- **options**: up to three show. An answer is skipped when its `if` fails or it is `once` and this character already
  picked it; the rest move up. With none left the NPC offers "Farewell." `next` is a node id, `@hub` (back to the hub),
  or left out (the window closes).
- **once** on an answer: once per character (keyed by its `id`, so never reuse an id or change a shipped one).
  **once** on a node: its `do` actions run only the first time a character hears it.
- **if** conditions: `flag` / `noflag` (`flag`), `rep` (`min`, `max`, reputation with this NPC), `permission`,
  `tag` (a `/chartag` key, `not: true` to invert), `chance` (`percent`).
- **do** actions: `item` (`item`: MagicItem id, `amount`), `rep` (`amount`), `flag` / `unflag` (`flag`),
  `command` (`command`, `%player%` and placeholders filled in, `console`: default true), `sound` (`sound`, `pitch`, `volume`).
- **voice**: blip sound, base pitch and random spread, volume, and a blip every `every` letters. **speed**: letters
  per tick (1 = 20 a second). Text pauses after `. ! ?` and `, ; :`.
- **editor**: node positions for the editor; the plugin ignores them.

The NPC's name, title and portrait come from `src/main/resources/npc3/screens.yml`, as on the hub.

## Memory

Kept on the player per character (`sneakynpcs:talk/<character uuid>`, see `talk/DialogueMemory.kt`): flags (shared by
every NPC, so one NPC's talk can unlock another's), once-only answers picked and once-only nodes heard.

## Chronicle

Each answer picked is reported as `sneakynpcs.talk_choice`: actor the player, target `npc:<id>`, details `node`,
`option` and `once`, and the answer's words as `text` (in-character speech).

## Code

- `talk/Dialogue.kt`: file model and loader (checks broken links, too many answers, repeated once ids; warnings in the console).
- `talk/DialogueMemory.kt`: per-character memory.
- `screens3/Npc3Talk.kt`: the screen, typewriter, voice, clicks, conditions and actions. It grows the text by retitling
  the open window (`Npc3Mask.retitle`, from SneakyBirds), so the cursor never recentres.
- `screens3/Npc3TalkLayout.kt`: layout numbers and wrapping, in step with `tools/npc3_art.py` (`TALK_*`, `talk_wrap`)
  and the editor (which reads the numbers from `npc3-assets.js`).
- Art: `tools/npc3_art.py` draws the talk window (`talk_top`, `talk_bottom_0..3` = typing, 1, 2, 3 answers; glyphs
  E204-E208) and writes `tools/dialogue-editor/npc3-assets.js`. Rerun it after art or font changes.
