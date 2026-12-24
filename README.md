# SneakyNPCs

NPC menus for Lords of Minecraft: shops, quests, tailor, bank, and NPC Screens 3 (`/sneakynpcs opengui <npc>`),
plus NPC conversations (Talk). See `docs/HANDOFF.md` for the NPC Screens and `docs/dialogue.md` for dialogue.

What each NPC is, sells and says is in the database, not in this repository: [NPC content](docs/npc-content.md).
`/sneakynpcs reload` reads all of it again and lists what is wrong with it.

## Permissions

| Permission | Commands |
| --- | --- |
| `sneakynpcs` | every `/sneakynpcs` subcommand but the one below |
| `sneakynpcs.dragoncoinshops` | `/sneakynpcs dragoncoinshops [status\|on\|off\|toggle]`: [closes and opens all Dragon Coin shops](docs/integrations.md#closing-the-dragon-coin-shops); works without `sneakynpcs` |

## Database

SneakyDB runs `src/main/resources/db/migrations` at startup. Before the first start on a database, its owner creates the
schema for the role in the servers' SneakyDB config:

```sql
create schema sneakynpcs;
grant usage, create on schema sneakynpcs to <role>;
```

What another role needs to read and save NPCs (the Dashboard, a person) is at the top of `V001__npcs.sql`.

## Money

All money goes through SneakyEconomy; see [integrations](docs/integrations.md) for the accounts and reasons. Before the release, note:

- `bankDiamond`, `bankMythril`, `bankHolyWrit` and `bankTax` are not brought into the economy, and the bank counter no longer shows or pays them out. Someone has to check Live for values above zero before the release.
- A shop requirement on `bankGold` now counts the player's whole coin balance in gold, silver and pennies included (and `bankSilver` likewise in silver).
- A shop or tailor purchase the economy refuses (the economy stopped, an account away or full; not a player short of money) logs a warning naming the player, the price and the economy's answer.
- A shop or tailor purchase refused because the player is short says what is missing, what they carry and what their wallet holds and, when their bank could cover it, that they can take it out at the bank counter (SneakyEconomy's `ShortfallText`). A dialogue cost in cash adds the bank counter line. A sale is paid into the wallet, and the shop says so.
- When a cost in two currencies (coins and gold bars) is refused at the second, the first comes back: coins as wallet money (not as the items), gold bars as the items.

## Chronicle events

| Type | Actor | Target | Details | Text |
|---|---|---|---|---|
| `sneakynpcs.talk_choice` | the player | `npc:<npc id>` | `node`, `option` (answer id), `once` | the answer the player picked |

## Events

Other plugins can listen to SneakyNPCs events by compiling against the published `SneakyNPCs` artifact (`compileOnly`); SneakyNPCs depends on no listener. The events live in `com.danidipp.sneakynpcs.api`.

### `ShopPurchaseEvent`

Fired on the server thread, once per completed shop purchase, after the money is taken and the bought items are in the player's inventory. It is not cancellable. It is not fired when the purchase fails or is taken back (a pony credit card purchase whose items don't fit is undone). If only part of the purchase fit, the rest is dropped at the player's feet and the event covers only what landed in the inventory; if nothing landed, there is no event.

It carries `player`, `npcId` (the NPC's id), `shopItemId` (the shop item's SneakyItems id), `item` (a copy of the item as sold, amount 1), `quantity` (items that landed) and `slots`: player inventory slot (0 to 35) to the number of purchased items added to it. When items merged into a partial stack the player already had, that slot is listed with only the amount this purchase added; the stack in the slot is larger and includes the player's earlier identical items.
