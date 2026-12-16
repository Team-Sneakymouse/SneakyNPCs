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

## Who has a dialogue (2026-12-03)

- Carl the Kobold (small example).
- All 11 Jimmys (102-138 nodes each, 16-21 once-only item rewards each, 12-15 random openers each and several alternate greeting lines), written from the Jimmy quest sheet. They gossip about each other, and five rivalry groups share `jfeud_*` flags for multi-step arcs across two NPCs, each with a double-cross: Brickton / Slums / Royal, Darkvale / Magic School, Dwarven / Grove, Moonbay / Southshire, Goat Town / Sticky. Every Jimmy sets `jimmy_met_<district>` the first time you talk; Goat Town Jimmy's Great Jimmy Census rewards sets of five met Jimmys ("more than five is a waste").
- The 20 UR beach NPCs (Citizens 420-439, ids `Ur<Name>`, 2026-12-03): Unforgotten Realms characters on holiday in
  Thalassa, loyal to Monica's Grand Paladin Order; 12-14 quests and 118-169 nodes each, written from deep lore research on
  Rob's UR wiki. Research notes per character in the workspace `skins/quests/<slug>/lore.md`, overview
  `skins/quests/overview.html` (`build_overview.py`). Registered by talk-only `npc/Ur*.yml` on dev (`rootMenu: custom`),
  bound to their Citizens NPCs by `/npcsync apply ur_beach` (SneakyHoldover `click` key). Some files read each other's
  flags (Galen's Nisovin census, Templeton/Phinease medicine, Lann watching Sallazhar).
- `python tools/dialogue-check.py src/main/resources/dialogue/*.json [--layout]` checks every file (links, answers, page fit, unreachable nodes, once ids across files, item ids against `tools/dialogue-editor/known-items.txt`, takes without has, repeatable +rep, quests that can't be turned in) and can lay the trees out for the editor.
- The editor's playtest has a **Carrying** box (`item-goo x3, item-bowl`) for `has` checks; `take` removes from it. Actions have a **once** box.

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
- **Daily chat** (Rob, 2026-12-03): an entry with `also` picks a random chat from `also` only the first time a
  character talks to that NPC each day; after that the talk opens straight at the entry's own `node` (the Jimmys'
  main menu). The chats are still there through an answer whose `next` is **`@chat`** ("Let's chat", "How's life"):
  it picks one of the last `also` entry's nodes or of the file's **`chat`** list (`"chat": ["news"]`, the topic that
  answer used to lead to). Every Jimmy's main menu has a "Quests and Shop" answer (`@hub`, back to the NPC's hub).
- **alt** on a node: other ways to say its `text` (`"alt": ["...", "..."]`); each visit picks one at random. Good for
  the hub line you hear every time.
- **text**: `{name}` is the character's name (SneakyCharacterManager's `%sneakycharacters_character_name_noformat%`, falling back to the display name); PlaceholderAPI placeholders work; a newline starts a new line. Ten lines
  fit on a page (the first six beside the portrait).
- **options**: up to three show. An answer is skipped when its `if` fails or it is `once` and this character already
  picked it; the rest move up. With none left the NPC offers "Farewell." `next` is a node id, `@hub` (back to the hub),
  or left out (the window closes).
- **Quest answers**: an answer that sets a quest's taken flag the character doesn't have yet says "This will start a
  new quest!" in its tooltip (Rob, 2026-12-03).
- **Questing License** (Rob, 2026-12-04): answers that start or hand in a quest (they set a quest's taken or done
  flag) and the hub's Quests row need a carried Questing License (SneakyWishes type `questing`, read through
  `%sneakywishes_license_questing%`). Without one they show **[Need Questing License!]** in red and clicking plays
  `lom:fail_wrong`; pick another answer. Monica Rupert killing you voids the license.
- **once** on an answer: once per character (keyed by its `id`, so never reuse an id or change a shipped one).
  **once** on a node: its `do` actions run only the first time a character hears it.
- **daily** on an answer (`"daily": 5`, Rob, 2026-12-04): picked at most that many times per character per day,
  then it's gone until tomorrow; the tooltip says how many are left today. Counts reset with **Reset memory**.
  Cecilia Briggs' SEXY ball uses it (5 a day).
- **if** conditions: `flag` / `noflag` (`flag`), `rep` (`min`, `max`, reputation with this NPC), `permission`,
  `tag` (a `/chartag` key, `not: true` to invert), `chance` (`percent`), `has` (`item`: MagicItem id, `amount`:
  the character carries at least that many).
- **chance** is rolled once per character, NPC, spot (that entry or answer, and the condition's place in its list) and
  day, then remembered, so closing and reopening the talk doesn't re-roll it. A new roll comes the next day.
- **Reputation stops at 0** (Rob, 2026-12-03): penalties can't push it below 0, and older negative saves read as 0.
- **do** actions: `item` (`item`: MagicItem id, `amount`), `take` (`item`, `amount`: removes them; logged to CoreProtect
  like gifts), `rep` (`amount`), `flag` / `unflag` (`flag`), `command` (`command`, `%player%` and placeholders filled
  in, `console`: default true), `sound` (`sound`, `pitch`, `volume`).
  `money` (`currency`, `unit` for coin, `amount`) pays through the economy: `{"type": "money", "currency": "coin", "unit": "gold", "amount": 5}`
  into the wallet, `{"type": "money", "currency": "dragoncoins", "amount": 300}` into the bank (see docs/integrations.md).
  A coin, bank note or gold bar (`money-*`, `item-*Note*`, `item-goldbar`) is cash of SneakyEconomy: `item` still hands
  it over, made by the economy from `world/sneakynpcs:quest`, and `take` gives it to the economy
  (`world/sneakynpcs:quest-cost`). `has` counts what the player carries. An answer's cash is given to the economy
  before the answer's other actions; if the economy refuses, the answer goes as when its items are missing: the node
  the player came from is shown again and its actions run again (unless it is a `once` node). A node's `take` of cash
  runs in its place like any other `take`: it takes what the player carries, up to the amount, and a shortfall or a
  refusal is logged while the node's other actions run and the talk goes on.
- **once** on an action (`{"type": "rep", "amount": 2, "once": true}`): that action runs only the first time this
  character picks the answer (or hears the node); the answer itself stays. Keyed by the answer id and the action's
  place in the list, so don't reorder a shipped answer's actions. Every positive `rep` is once-only, on the answer or
  the action (the checker refuses repeatable +rep); penalties may repeat.
- **Turn-ins**: an answer that takes items must check for them with `has` for at least the same amount (the checker
  insists). When it's picked the plugin checks again; if the items are gone the node just reopens without the answer.
- **voice**: blip sound, base pitch and random spread, volume, and a blip every `every` letters. **speed**: letters
  per tick (1 = 20 a second). Text pauses after `. ! ?` and `, ; :`.
- **editor**: node positions for the editor; the plugin ignores them.
- **quests**: titles and summaries for the quest log (see "Quest log" below).

The NPC's name, title and portrait come from `src/main/resources/npc3/screens.yml`, as on the hub.

## Quests and turn-ins

Jimmy quests set `<npc>_q_<quest>_taken` when accepted and `<npc>_q_<quest>_done` when handed in. Every quest asks for
real items: when a character comes back **carrying** them, that Jimmy opens with a "Is that my...?" line (an entry
gated on taken, not done and `has`), and handing them over leads to a once-only answer that takes the items, pays the
reward and sets `_done`. Older payoffs (the Slums/Brickton/Royal check-ins, Goat Town's lawn and wine, Moonbay's snail
and birthday, Southshire's casino, Sticky's cheese and love letter, Darkvale's tapes, Dwarven's doll) also need and
take the items now. `python tools/dialogue-turnin.py <file> <spec.json>` adds turn-ins from a short spec (see its
docstring); the specs used for the Jimmys are in `tools/turnin-specs/`. The checker errors on a `_taken` flag
that nothing reads and on an answer that sets a quest `_done` without taking anything.

## Quest log and Quests row (2026-12-03)

Rob (2026-12-03): the hub's **Sell goods** row is now **Quests** (selling stays in Browse wares). Hub order: **Talk,
Quests, Browse wares**, then tailor/bank/external rows ("Pay taxes" is never shown). The old "Work" row (the legacy quest menu) is gone and
spare rows stay empty (no Farewell; the X closes). Talk, Quests and Browse wares have their own icons
(`lom:npc3_icon_talk/quests/wares`, drawn by `tools/npc3_art.py` `hub_icons`, sheet `docs/npc3_hub_icons.png`); a
`screens.yml` `icons` entry (e.g. a district crest) still wins. Quests shows for NPCs with a shop or with quests in
their dialogue. The quest log names an NPC by title + name when the name is shared ("Royal Jimmy").

- **Quests row**: if this NPC has a quest the character can hand in now (taken, not done, carries every `has` item of
  its turn-in), the talk opens straight at the turn-in node. Otherwise it opens the quest log. Its hint line says
  "Hand in: <title>" (green) or how many quests are on the go.
- **Quest log** (`screens3/Npc3QuestLog.kt`, `/questlog` for anyone, `/sneakynpcs quests [player]` for staff): every
  quest the current character accepted and hasn't finished, five a page, with what each asks for and how much of it
  they carry; the chosen quest's summary and status below. From an NPC's hub that NPC's quests come first, a second
  click on a ready one of theirs hands it in, and Esc goes back to the hub.
- **Where quests come from** (`talk/Dialogue.kt` `findQuests`, `talk/QuestBook.kt`): any action that sets
  `<quest>_taken` makes a quest. Its turn-in is the entry that opens on `<quest>_taken` with `has` checks (the
  `<short>_tin` notice or an older payoff scene), else the answer that checks `has` and sets `<quest>_done`. Its items
  are those `has` checks.
- **Cross-NPC quests** (Rob, 2026-12-03: "if a jimmy says to go get an item from another jimmy, there should be a quest
  log for it and it should be hand inable"): the rivalry arcs run on plain flags (`jfeud_*` and a few others), so a
  `quests` entry can name its own flags: `"xq_book_carry": { "title", "summary", "taken": "jfeud_book_carry", "done":
  "jfeud_book_ms", "at": "JimmyMagicSchool" }`. `taken` (one flag or a list) must all be set, any `done` flag finishes
  it, `at` is the NPC it's handed in at (default the file's own), `node` (optional, one or a list) the hand-in node there;
  by default the `at` file's entries that open on every `taken` flag, and the first whose flags pass for the character
  wins. These go in `Dialogue.steps` (not `quests`); `QuestBook.active` lists them under the hand-in NPC, so the log says
  "Magic School Jimmy" and that Jimmy's Quests row opens the arrival scene. Without `has` checks a step is ready as soon
  as it's taken (talking to the NPC is the hand-in). The arc's flags are untouched, so its scenes work as before. 60
  steps across the 11 Jimmys (ids `xq_*`); the checker verifies their flags are set somewhere and their hand-in exists.
- **Titles**: each file's optional `quests` block, `"quests": { "<quest id>": { "title": "...", "summary": "..." } }`.
  All 124 Jimmy quests have one. Titles must fit 84 px (about 22 letters), summaries 3 lines of 156 px (about 120
  letters); the checker enforces both and errors on a quest missing from a file that has the block. Without a title the
  log shows the id ("brick_q_lunch" -> "Lunch"). The editor keeps the block when it saves.
- **No crafting** (Rob, 2026-12-03): players collect the items and bring them to the NPC. A craft screen was built and
  removed the same day.
- Art: `tools/npc3_art.py` `questlog()` (glyphs E209-E20A, appended after the talk art); preview
  `docs/npc3_quests_preview.png`.

## Questing Journal (2026-12-03)

Rob: a quest item every NPC sells, a 3D book that opens a book-style quest log.

- **Item**: SneakyItems magic item `item-questing-journal` (`screens3/QuestingJournal.kt`), registered from code on
  enable (PAPER, `item_model` `lom:questing_journal`, max stack 1, PDC namespace `magicspells`). Model: craftengine-resources
  `resources/quests/blueprint/questing_journal.bbmodel` + `configuration/questing_journal.yml`, generated by
  `tools/authoring/questing_journal/build_model.py` there.
- **Sold by every NPC**: `Npc3Screen.visibleOffers()` adds a hard-coded offer (5 gold, no stock limit) at the end of
  the NPC's **first** shop, unless that shop already lists the item. It goes through the normal
  `ShopTransactionService.purchase`. NPCs without a shop don't sell it.
- **Using it**: right-click (not on an entity, so NPCs still open their hub) opens `screens3/Npc3Journal.kt`: the
  quest log drawn as an open book in the opengui3 title-art style (chest title glyphs + `Npc3Mask`, like
  `Npc3QuestLog`). Left page: five quests a page (ready ones first), giver and progress; the page corners (row 5,
  cols 0 and 8) flip pages. Right page: the chosen quest's giver, title and summary. Below the binding strap: what it
  asks for (item, have / need) and where to take it. Read only; no hand-in from the book.
- **Why title art, not a CraftEngine GUI**: CraftEngine has no player-facing inventory GUI API we use, and the house
  rule is not to call its API from plugins (team-development-policy `paper-items.md`). The opengui3 technique is the
  house style and already does masking and in-place retitling.
- Art: `tools/npc3_art.py` `journal()` (glyphs E20B-E20C, appended after the quest log; dark inks `Npc3Layout.INK*`);
  preview `docs/npc3_journal_preview.png`.
- **Polish pass (Rob, 2026-12-03)**: book redrawn (leather frame, page stacks, soft crease, inked round page arrows
  centred on their slots, need boxes with a 1 px gap, a red wax seal on the hotbar's last slot closes it instead of the
  gutter X). Quest names are light green and turn gold when ready (`QUEST_GREEN/QUEST_GOLD` on parchment,
  `READY_GREEN/GOLD` in the quest log); the selected one has a `>`. No "ready!", no "X of N" in the book, the quest log
  or tooltips (each item's have / need stays). The "Ask around: Jimmys always need something" line is gone.
- **Every npc3 screen**: the text drop shadow is a soft grey at 50% (was near-black, and `ImageChops.offset` wrapped
  descenders round to the cell top, which drew stray dots over letters). Talk answer numbers are drawn on the badges
  in the art (centred), and an answer going to `@hub` ("Quests and Shop") is always answer 1.

## Which Citizens NPC opens which Jimmy (dev, 2026-12-02)

No Citizens NPC opened a Jimmy's hub. Dev has 8 Citizens NPCs named Jimmy (ids 440-447, Sentinel guards, no command):
440 stands in Brickton (5376, 58, 5038); 441, 443-447 stand together in Royal east of the townsquare (5156-5162,
5001-5032); 442 is at 5188, 61, 5054, where Royal and Grove overlap. Bind them in game (Rob runs these):

```
/npc select 440
/npc command add sneakynpcs opengui JimmyBrickton <p>
/npc select 441
/npc command add sneakynpcs opengui JimmyRoyal <p>
/npc select 442
/npc command add sneakynpcs opengui JimmyGrove <p>
```

443-447 are the rest of the Royal guard squad; leave them as guards (or move one to a district below and bind it).
No Citizens NPC yet for: Darkvale, Dwarven, Goat Town, Magic School, Moonbay, Slums, Southshire, Sticky. The old
district Jimmys listed in `knowledge/world/NPC_SKINS.md` (ids 23-73) are gone from dev since the world swap.

## Memory

Kept on the player per character (`sneakynpcs:talk/<character uuid>`, see `talk/DialogueMemory.kt`): flags (shared by
every NPC, so one NPC's talk can unlock another's), once-only answers picked (and once-only actions, `do/...`),
once-only nodes heard and today's chance rolls. Memory is per character on purpose: an alt can redo a Jimmy's quests.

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
