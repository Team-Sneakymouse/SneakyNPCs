# Handoff: NPC Screens (`/sneakynpcs opengui`, alias `opengui3`)

## What it is
The NPC windows. `NPCGui`, the old chest menu, is left only behind the tailor and external rows. Each screen is a 6-row chest whose **title draws the whole window** as font glyphs: art, portrait and live text. **opengui3** is the current one and copies SneakyRoamin's `/roamin` technique: smooth 4x art drawn as two title glyphs (top 128 px, bottom 100 px) covering both the chest and the player inventory, with items sitting in drawn sockets.

## Status (2027-01-02): tracked quests
A **Track** button beside the quest log's X (and `[ Track ]` in the Questing Journal, and a right-click on a row) puts up to five quests on the HUD with their counts. `talk/QuestTracker.kt` owns what is tracked and the wording, SneakyHud draws it (`docs/dialogue.md`, "Tracked quests"). New art: E506-E507 (the button, lit while tracked) and E508-E50C (a ribbon per row); the quest log's bottom lost its two studs. Preview `docs/npc3_quests_preview.png`. Untested in game.

## Status (2026-12-28): Monica's tab bills the character who took the thing
`cards/CardDues.kt` settles what is due. A bill keeps the id of its character, waits while another one is played and is paid once when that one is played again (`CardDuesTest`). A bill from before has no character and is paid by whoever is played. Untested in game.

## Status (2026-12-24): buying Dragon Coin items, and the drawn list
Buying a Dragon Coin item asks whom it is for, then confirms with a picture (`docs/integrations.md`, "Dragon Coin items"; previews `docs/npc3_dragoncoin_*_preview.png`, mock-ups of the game's own pop-ups). The wrapping papers are a drawn list, ten to a page by picture and name (`Npc3List`, `Npc3Papers`, previews `docs/npc3_papers_preview*.png`). New art: E3F3 (the list's top, tiles E600-E617; its bottom is E20E) and E640-E645 (a rim per row that the text colour tints, and a close box). **SneakyDragonCoins draws `/dcitems` with the same glyphs**, so keep those codes. It has their widths in `npc3_list.txt`, written by `npc3_art.py ... --dragoncoins <file>`: run that again when the text fonts change. `list_preview` in the tool draws the previews (item pictures from the workspace's `work/chaos-library`). Untested in game.

The tool also writes `models/item/npc3/icon_*.json`; the pack's `icon_quests.json` was slimmed by hand since, so don't commit the tool's version of it.

## Status (2026-12-23): NPC content in the database
Everything about one NPC (names, portrait, rows, shops, quests, conversation) is its document in PostgreSQL: [npc-content.md](npc-content.md). The code: `content/` (`NpcDocumentParser` reads a document, `NpcResolver` looks up its items and currencies, `NpcContent` loads and swaps `NpcSnapshot`).

The old files and the jar's old content are stored by hand, once per database, with `./gradlew npcImportSql` on the branch `tool/npc-import`, which is never merged. Until a database has its NPCs, its servers have none. Untested on a server.

## Status (2026-12-23): special notes in the wallet
The wallet page has tabs for the coins and five kinds of special notes (`Npc3Money.page`, `bank/NotePages.kt`, previews `docs/npc3_wallet_<kind>_preview.png`). Needs the SneakyEconomy with `SneakyEconomy.notes()`. New art: E3F0-E3F2 (the pages' tops) and E500-E505 (the open tab's rim, the large notes); E20F, the wallet's top without tabs, is only for jars from before and can go once live has this build. The text "Drop money here to put it in." is now "Drop" beside the slot. Rules: `docs/integrations.md`. Untested in game.

## Status (2026-12-16): bank and wallet pages
One window, two pages (`screens3/Npc3Money.kt`, art E20D-E20F, previews `docs/npc3_bank_preview.png` and `docs/npc3_wallet_preview.png`): the bank page behind an NPC's bank row, and the wallet page, opened from `/char` (SneakyCharacterManager) and from purses (SneakyWishes) through the `WalletScreen` service this plugin registers. On both pages: click a coin or note to take one out (shift-click: a stack), shift-click money in your own inventory to put it in. Neither has a back button (Esc goes back). The bank page has an arrow between bank (left) and wallet (right): right-click turns it, left-click asks in DaniDipp's dialog (`Npc3BankDialog`) how much to move that way; it starts pointing left, wallet to bank. The wallet page shows only the wallet and has one empty slot (bottom left) to drop money on; every other slot holds a blank without a tooltip. Clicks redraw the open window (`Npc3Mask.retitleOpen`), so the mouse stays put. They are the only NPC Screens that show the player's real inventory: the lower half of the art is just sockets behind it. The board runs on unbroken from top to bottom with a brass rule between, and has no grey strap: the pack blanks the client's "Inventory" label (`container.inventory` in `resources/base`, the four English languages). The art is solid over the whole 176 x 222 window, so no interface pack shows through. Hover text on money is two lines in its own coin: a click ("1,000 pennies") and Shift + click ("99,000 pennies", or what money and room allow). Rules and reasons: `docs/integrations.md` ("Bank and wallet pages"). Untested in game.

## Status (2026-12-15): Ursa Arkadios, Arch Duke of the Highbears
Portrait `ursa` (a picture, `tools/npc3_art/ursa.png`, since he has no player skin). He sells SneakyBrewing's kegs (Rob's prices: 15,000 / 150,000 / 1,500,000 gold, all over the 555 gold sell cap) and empty bottles at 6 pennies (shops pay 5). He isn't a Citizens NPC: the MythicMobs mob `SA_UrsaArkadios` in craftengine-resources wears the ModelEngine model and its right click runs `sneakynpcs opengui UrsaArkadios <player>`. The model is drawn by `models/ursa_arkadios/build.py` in the workspace. Not placed yet, untested in game.

## Status (2026-12-15): Jessebelle Bellini, the Grove's florist
Jessebelle sells SneakyGardening's plots, can and scythe (Rob's prices: 500 / 12,000 / 87,000 / 300 / 1,000 gold) and seeds at 10 pennies. Those items have no stored value, so no shop buys them back. The skin is drawn by `skins/npc/jessebelle_bellini.py` in the workspace. Not placed in game yet, untested.

## Status (2026-12-03, polish round): Quest Complete, cross-Jimmy steps, book polish
Rob's round: finishing a quest in talk plays a **Quest Complete** totem pop (`screens3/QuestComplete.kt`, model `lom:quest_complete`, sound `lom:questcomplete`, technique from SneakyLeveling `LevelUpFx`) when the talk window closes. Cross-Jimmy arc steps (`jfeud_*` etc., 60 `xq_*` steps in the 11 Jimmy files) are real quests now: a `quests` entry may name its own `taken`/`done` flags and hand-in NPC (`at`), see `docs/dialogue.md`. Book redrawn, quest names light green / gold when ready, no "X of N", softer 50% grey text shadow on every npc3 screen (also fixes stray dots over letters), talk numbers drawn on the badges, "Quests and Shop" always answer 1. Untested in game.

## Status (2026-12-03, latest): Questing Journal
Every NPC's first shop now ends with a **Questing Journal** (5 gold), a 3D book (`lom:questing_journal`, SneakyItems magic item `item-questing-journal`). Right-click opens `screens3/Npc3Journal.kt`, the quest log drawn as an open book (art E20B-E20C, preview `docs/npc3_journal_preview.png`). Read only. Details in `docs/dialogue.md` ("Questing Journal"). Untested in game.

## Status (2026-12-03, later): hub order, daily chat, icons
Hub rows are now Talk, Quests, Browse wares (no Work row, no Farewell, spare rows empty) with new brass icons (`lom:npc3_icon_*`). A Jimmy's random chat opener plays only on the first talk of the day; after that Talk opens his main menu, where "Let's chat" (`@chat`) picks a chat and "Quests and Shop" goes to the hub. The quest log says "Royal Jimmy" etc. See `docs/dialogue.md`. Untested in game.

## Status (2026-12-03): Quests row and quest log
Rob asked for a quest log in the NPC window style and for Sell goods to become the way to your quests. (A craft screen came with it and was removed the same day: Rob doesn't want players crafting, only collecting items and bringing them to NPCs.) Done: the hub's Sell goods row is now **Quests** (goes straight to that NPC's turn-in when one is ready, else the quest log), a quest log screen (`screens3/Npc3QuestLog.kt`, `/questlog`, `/sneakynpcs quests [player]`). Quests are found in the NPCs' dialogues (`Dialogue.quests`, `talk/QuestBook.kt`); every Jimmy file has a `quests` block with titles and summaries. New art E209-E20A in craftengine-resources `plugins/sneakynpcs/`; preview `docs/npc3_quests_preview.png`. Details in `docs/dialogue.md` ("Quest log"). Untested in game.

## Status (2026-12-02): Talk gaps fixed
Quest turn-ins are real now: new `has` condition and `take` action (plugin, editor playtest "Carrying" box, checker), and all 123 Jimmy sheet quests ask for items and take them (a Jimmy opens with "is that my...?" when you carry them; `tools/dialogue-turnin.py` + `tools/turnin-specs/`). Positive rep is once-only everywhere (new per-action `"once": true`, so the answers stay). Chance conditions roll once per character, spot and day (`DialogueMemory.roll`). No Citizens NPC opened a Jimmy; `docs/dialogue.md` lists the bind commands for the 8 dev Citizens Jimmys (440 Brickton, 441 Royal, 442 Grove) and the 8 Jimmys with no NPC. Untested in game.

## Status (2026-11-30): Talk (dialogue trees) added
Rob changed his mind on typewriter text and dialogue trees (2026-11-30): an NPC with a dialogue has a **Talk** row on its hub, opening a talk screen (typewriter speech with voice blips beside the portrait, 1/2/3 answer layouts, per-character once-only answers and flags, item/rep/command rewards). Trees are made on the Dashboard's NPCs page (graph + exact in-game preview + playtest). Everything is in `docs/dialogue.md`. Untested in game; check that the retitle typewriter doesn't flicker and that the cursor stays put.

## Status (2026-11-27): every NPC is on opengui3
**Per-NPC portraits (2026-11-27):** `tools/npc3_art.py` renders every portrait from the knowledge base's Citizens skins (`knowledge/world/reference/npc-skins`, `PORTRAITS` maps name -> Citizens id; slim arms supported in `npc2_render.py`). 17 portraits plus default; every NPC with a Citizens skin has one, and all Jimmys use the orange-armour Jimmy (Citizens 23). No skin yet: DouglassWinechester, JackTimbers, RayCobbler, professoroakley, shop (default silhouette). Portrait glyphs moved to 0xE400+ (E210/E211 kept as aliases for older jars). The npc3 art now lives in craftengine-resources `plugins/sneakynpcs/`, so regenerate into that folder. Contact sheet: `docs/npc3_portraits.png`. Untested in game.
**Cleanup (2026-11-27, Rob: "we are set on using 3"):** opengui1 (old root/selection and shop chest menus) and opengui2 (`screens2/`, `npc2/*.yml`, its pack fonts) are deleted. `ShopMenu` is data only. `NPCGui` stays for the tailor and external rows. The "last bought" memory moved to `screens3/Npc3Memory.kt` and keeps its `npc2/` PDC key. `tools/npc2_render.py` and `tools/npc2_art/` stay because `npc3_art.py` reads them. The old art in craftengine-resources `resources/base` (`lom:npcs/*`, per-NPC `gui-<style>`) is still used by live's old SneakyNPCs and `gui-<style>` by the tailor menu, so it stays; the selection `main` art, the taxes and quest art (`quest-<style>`, `questbox`), `tradewindow`, `pagecount`, `progressbar-gold/-reputation` and `friendship` can go once this build is on live.
Rob confirmed opengui3 works in game ("really good"), so the MythicHUD tile fix (TODO 0) is done. **`/sneakynpcs opengui <npc>` now opens opengui3 for every loaded NPC** (Citizens, SneakySneakymon and anything else that calls it); `opengui3` is an alias.
- The tailor row opens its chest menu (`NPCGui(start, onExit)`); backing out of it (Esc or a click outside) reopens the hub. An external row runs its spell or command. The bank row opens the bank page.
- Still to do: every NPC uses the Goat Town palette, and the tailor still looks like the old menu.

## Status (2026-11-03)
**Fix for the art boxes is pushed and waiting for a restart (2026-11-03 ~06:30).** With MythicHUD on dev, the big art glyphs showed as missing-glyph boxes and the text drifted left. This hit both opengui3 and `/roamin`; see TODO 0 for the cause. The fix tiles the art: craftengine-resources `d4864c2fa` (npc3) and `58e50a830` (roamin), SneakyNPCs `b57da80`, SneakyRoamin `5944d7c`. Rob's later `/roamin` shot (https://fast.rawb.tv/Fdg3k.png) still showed one box. It was taken before the deploy: `sneakyroamin-2026.11.03-5944d7cb8cd1.jar` was still in `~/dev-main/.update/`, and the "Build and activate dev candidate" run was still queued. The next step is Rob's re-test after a restart and the pack build. If it still breaks, check that the live pack's `lom/font/sneakyroamin/art.json` lists `_0_0`-style tile files and that the player rejoined to get the new pack. Rounds 1-3 visuals are still unverified behind this.
- **Hub**: name/title header; mirrored 3/4 Carl portrait in one brass frame with the standing under it; 4 option sockets (shop, sell, leave; the 4th is blank on purpose, "for future design use"); reputation `N / 100` with a gold bar in a track (fills over 0..100); an iron strap at y 126.5-138; a ledger over the hidden player inventory (`Npc3Mask`):
  - "Your Wallet" with Penny (copper), Silver (light grey) and Gold (gold) by default, via `COIN_COLOURS`; per NPC the document's `wallet` (up to 3);
  - "<FirstName>'s Wallet" as a green 24-segment bar of balance / `wallet.max`. Its numbers, gold per hour and "Full again in 3h 20m" are on the hover tooltip (`walletLore`, `NpcWalletService.fill`);
  - "You last bought X here"; close X on hotbar col 4.
- **Shop**: 36 product sockets; a "Wallet … Till …" line; back (col 0), prev (2), page, next (4), glowing sell box (col 8). The player inventory isn't masked: shift-click and drag-to-sell work, and double-click is blocked.
- **Rob's feedback rounds, all pushed** (latest SneakyNPCs `ba771f6`, craftengine-resources `acffc564c`):
  - Round 1: fixed alignment (name-font space width), mirrored portrait, ledger contents, thousands separators, drag-to-sell.
  - Round 2: removed every nested panel ("extra boxes … look AI like"), so only sockets and the outer frame remain. The window is drawn as one board, so no seam. The iron strap hides the vanilla "Inventory" label.
  - Round 3: Your Wallet with coloured coins, the NPC wallet bar with hover details, reputation out of 100. Style reference: https://fast.rawb.tv/sBTWY.jpg.
- **Not started** (Rob's picks, rough priority): haggling needle minigame; friendship hearts and gifts dropped on the portrait; gossip (rep leaking within a district); animated portraits; a 3D offer on a counter; page-flip catalog with ribbon categories; phone/computer contacts. Also more district themes, and a tailor screen.
- **Rejected by Rob** (typewriter text, NPC talk and dialogue trees were later wanted after all, 2026-11-30): moods/mood prices, live market, shoplifting, daily deal, diaries, letters, receipts, jobs board, heist/casino, haunted, caravans, player-run shops, strikes, birthdays.

## Key files
- `screens3/Npc3Screen.kt`: holder and listener, hub/shop titles and items, buy/sell, wallet bar/lore, `STANDINGS`, `MAX_REP`, `COIN_COLOURS`, `PURSE_CURRENCIES`.
- `screens3/Npc3Text.kt`: title text builder (`text/right/center/art`, `fit`, widths from `npc3_font.txt`) and `Npc3Layout` (pixel layout and colours).
- `screens3/Npc3Mask.kt`: packet mask that shows fake items over the player's inventory (copied from SneakyRoamin).
- `commands/OpenGUI3Command.kt`: `/sneakynpcs opengui3 <npc> [player]`.
- `shop/NpcWalletService.kt`: wallet restock; `fill()` gives the fraction and the time it's full again.
- `tools/npc3_art.py`: draws all art, fonts and the preview, and writes `src/main/resources/npc3_font.txt`. The palette dict `GOATTOWN` and layout constants are at the top.
- `docs/npc3_preview.png`: the latest preview (hub left, shop right).
- `talk/QuestTracker.kt`: the tracked quests and when their list on the HUD is made again.
- `screens3/Npc3QuestLog.kt`: the quest log (masked bottom, retitled in place); `talk/QuestBook.kt` (active quests, carry/take/give).
- `NPC.kt` (`HubRow`) and `content/NpcResolver.kt`: the hub's rows, and what a row shows when its document doesn't say.

## Decisions and why
- **Title-font art** instead of item-model glyphs: much less machinery. The cost is that changing text means reopening, which recentres the mouse, so per-click data lives in tooltips.
- **No panels inside panels**: Rob's explicit dislike. Put things straight on the board; a rule or a bar track is fine.
- **One board**: `window()` draws the full 228 px height once and `split()` cuts it at 128. Two separately drawn halves gave a visible band.
- **"Inventory" label**: the client draws it after the title, so art can't cover it. The strap's face is exactly `#404040`, the label's colour, and the label has no shadow, so it vanishes. A lang override or shader would hide it on every chest, so that was rejected.
- **Reputation out of 100** up to Confidant. The stored rep is uncapped and offers may need more, so from 100 the bar runs to
  the next offer it opens (`shop/ReputationBar.kt`); with none left it's full and shows only the number.
- Commit straight to `main` in both repos (Rob: "dani wont mind").

## Gotchas
- Regenerate: `uv run --no-project --with pillow python tools/npc3_art.py ../craftengine-resources docs/npc3_preview.png`, then commit both repos. Without the skin sources (another checkout or a worktree) the portraits already in the pack are kept.
- Layout numbers live in both `npc3_art.py` and `Npc3Layout`; change them together. Slot math: chest rows y 18+18r, player rows 139+18r, hotbar 197. Glyph ascent = 13 - y.
- Text fonts `lom:npc3/line_<y>` (y 5..222) and `lom:npc3/name` (y 4). Every glyph is followed by KERN (-1). ASCII 32-126 plus `BAR`, and in the line fonts from y 6 SneakyEconomy's money symbols (its PNGs, one pixel above the text, drawn white by `Npc3Text.money`).
- **Widths gotcha**: if a font's space advance in `npc3_font.txt` differs from the provider's `space` advance, every later glyph drifts. That caused round 1's misalignment.
- The preview font bakes a shadow, so the stand-in "Inventory" shows faintly in the preview only.
- The title root colour must be white, or the art gets tinted.
- `./gradlew check` works on Windows here (no publishPreflight).
- craftengine-resources may hold other sessions' uncommitted work (e.g. `sneakyfishing_lure.bbmodel`); use `git pull --rebase --autostash` and stage only `assets/lom`.

## Open TODOs and known bugs
0. MythicHUD breakage: **fixed 2026-11-03, awaiting Rob's re-test.** Cause, from Rob's client log: ImmediatelyFast logs "Resource pack … is not compatible with font atlas resizing" for the MythicHUD pack (it overrides core text shaders) and turns resizing off. Vanilla's 256×256 font atlas page can't hold a 704 px glyph, so it showed the missing glyph. Players without ImmediatelyFast always saw that. Fix: window halves are cut into 128 px tiles (`TILE`/`TILE_BASE` 0xE220 in `npc3_art.py`, `tile` lines in `npc3_font.txt`, `Npc3Text.art` places them). SneakyRoamin got the same fix (`roamin_font.py`, `MenuText.art`). Rule: never make one font glyph bigger than 256 px. Earlier notes: **netty is ruled out:** MythicHUD 1.3.5's `ChannelDuplexHandlerImpl` touches only BossEvent, Bundle, SetExperience, SetHealth and UpdateAttributes packets, never OpenScreen, so `disable-netty-injection` can't change titles. Its pack (separate `packs/mythichud/…zip`) has fonts only in `mythichud:`, `minecraft/textures/font/*` overrides, `gui/bars.png`, and text shaders that just discard alpha < 0.1. Only the single 704×512 / 704×400 glyphs fail (the small 52 px portrait and line fonts work), and the advance falls back to the missing glyph's, so the client fails to load or bake those glyphs. Next: Rob's client `logs/latest.log` (lines with `font`, `glyph`, `npc3`, `sneakyroamin`, `atlas`, or errors after the pack reload), plus whether his client or mods changed. If the log shows a bake/atlas failure, cut the art into ≤256×256 tiles (art.py + `Npc3Text.art`, and SneakyRoamin's `art.json` too).
1. Rob's in-game re-test of rounds 1-3; act on his screenshots. Check: the strap really hides "Inventory", the bars line up with their tracks, and the wallet tooltip shows on hover over the ledger's right half.
2. Then his wish list above, ported to opengui3 style, as he picks.
3. Other districts need their own palette dict and art glyphs.

## How to test
After Rob restarts: `/sneakynpcs opengui CarlTheKobold` (any NPC id works).
- Hub: hover the right ledger for the wallet details; the options open the shop, sell or close.
- Shop: buy, sell (sell box, shift-click, drag across the sell box), pages, back. Esc or a click outside returns to the hub.
