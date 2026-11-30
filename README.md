# SneakyNPCs

NPC menus for Lords of Minecraft: shops, quests, tailor, taxes, bank, and NPC Screens 3 (`/sneakynpcs opengui <npc>`),
plus NPC conversations (Talk). See `docs/HANDOFF.md` for the NPC Screens and `docs/dialogue.md` for dialogue.

## Chronicle events

| Type | Actor | Target | Details | Text |
|---|---|---|---|---|
| `sneakynpcs.talk_choice` | the player | `npc:<npc id>` | `node`, `option` (answer id), `once` | the answer the player picked |
