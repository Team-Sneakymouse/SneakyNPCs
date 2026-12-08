# SneakyNPCs

NPC menus for Lords of Minecraft: shops, quests, tailor, taxes, bank, and NPC Screens 3 (`/sneakynpcs opengui <npc>`),
plus NPC conversations (Talk). See `docs/HANDOFF.md` for the NPC Screens and `docs/dialogue.md` for dialogue.

## Money

All money goes through SneakyEconomy; see [integrations](docs/integrations.md) for the accounts and reasons. Before the release, note:

- `bankDiamond`, `bankMythril`, `bankHolyWrit` and `bankTax` are not brought into the economy, and the bank counter no longer shows or pays them out. Someone has to check Live for values above zero before the release.
- A shop requirement on `bankGold` now counts the player's whole coin balance in gold, silver and pennies included (and `bankSilver` likewise in silver).
- When a cost in two currencies (coins and gold bars) is refused at the second, the first comes back as it was paid back by the economy: coins as wallet money, not as the items; gold bars as the items.
- A quest reward or dialogue command that ran `ms variable modify <bank variable> …` or `ms magicitem <cash item> …` is not run as a command: a plain add or give to the talking player becomes the matching economy payment, anything else (another named player, a set, a subtract) is skipped, and the reload warns once per file, naming the typed money reward to write instead (see [integrations](docs/integrations.md)).

## Chronicle events

| Type | Actor | Target | Details | Text |
|---|---|---|---|---|
| `sneakynpcs.talk_choice` | the player | `npc:<npc id>` | `node`, `option` (answer id), `once` | the answer the player picked |
