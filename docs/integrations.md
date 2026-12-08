# NPC integrations

## Money: SneakyEconomy

Every price, payout, bank balance and cash item goes through [SneakyEconomy](https://github.com/Team-Sneakymouse/SneakyEconomy), a required dependency; `money/NpcMoney.kt` is the one place that calls it. SneakyNPCs reads no money variables and makes or removes no coin, note or gold-bar item itself. Its world accounts and reasons:

| Flow | From | To | Reason |
| --- | --- | --- | --- |
| Buying at a shop or the tailor | carried cash, then the worn character's wallet (a player currency: the bank) | `world/sneakynpcs:buy` | `sneakynpcs:buy` (a refund: `sneakynpcs:delivery-failed`) |
| Selling to an NPC | `world/sneakynpcs:sell` | the worn character's wallet | `sneakynpcs:sell` |
| Bank deposit | carried coins and notes, or the wallet | `bank/<player>` | `sneakynpcs:bank-deposit` |
| Bank withdrawal | `bank/<player>` | coins or notes in hand, or the wallet | `sneakynpcs:bank-withdraw` |
| Quest and dialogue cash, money-variable rewards | `world/sneakynpcs:quest` | items in hand; the wallet (coin) or the bank (Dragon Coins, Street Cred, medals) | `sneakynpcs:quest` |
| Quest and dialogue cash costs | carried cash items | `world/sneakynpcs:quest-cost` | `sneakynpcs:quest-cost` |

Prices and item stored values (`store_value_currency`) name a unit of an economy currency (`penny`, `silver`, `gold`, `dragoncoins`, `streetcred`, `medals`, `goldbar`). `holywrit` (and, on Dev, `red_gems`) stays an item price outside the economy: the shop takes those items (`ShopPrices.ITEM_PRICES`). Only items priced in coin can be sold. An NPC's `wallet.currency` is a coin unit; an NPC whose till is in anything else (SneakySneakymon's `red_gems`) loads with a warning and buys nothing from players. `currencies.yml` is gone; a copy left in the data folder is not read. A shop menu's `bankDisplay` key is accepted and ignored.

Quest rewards that still name `bankPenny`, `bankSilver`, `bankGold` (paid into the wallet) or `bankDragonCoin`, `bankStreetCred`, `leaderboardMedals` (paid into the bank) keep working, can only `add` whole amounts, and make the reload report one warning per NPC file. A shop requirement on one of them reads the player's bank in that unit.

## Commands and placeholders

`ExternalMenu` is configured with exactly one of `magicspell` or `command`:

- `magicspell: <id>` invokes `ms cast as <Minecraft player name> <id>` as console. The spell is looked up on each click: if MagicSpells doesn't have it, the player is told the option is unavailable and nothing is dispatched. At reload an unknown id is a warning (listed in the reload summary as "has warnings"), not an error, so the NPC and its other options still load.
- `command: "<command>"` dispatches the command as console after expanding PlaceholderAPI placeholders, for example `command: "nadiyaslots open %player_name%"`. There is no `asConsole` option: external commands always run from the console. Without PlaceholderAPI, a command that contains placeholders is not dispatched and the player is told to report it.

`QuestMenu` invokes the `questcomplete` spell through the same command form after completing a Quest. These depend on the corresponding deployed MagicSpells definitions.

Configured Quest command rewards choose console or player execution through `asConsole` and expand placeholders through PlaceholderAPI when available. Without PlaceholderAPI, the command is dispatched unchanged and unresolved placeholders produce a warning; there is no separate `%player%` replacement in SneakyNPCs.

`TailorMenu` depends on [SneakyMannequins](https://github.com/Team-Sneakymouse/SneakyMannequins): it reads `%sneakymannequins_skin_session_uid%` and invokes `sneakymannequins:mannequin item shirt`, `pants`, or `shirt pants` as the player. Missing mannequin/item permissions are granted temporarily around dispatch and removed afterward. The external and tailor handoffs close the Menu before dispatching on the next tick.

## Bank

The bank menu (`type: bank`) moves money through [SneakyEconomy](https://github.com/Team-Sneakymouse/SneakyEconomy) and reads no variables. Deposits take exactly the carried coins and notes the player picks (`Counter.takeCash` into `bank/<player>`, reason `sneakynpcs:bank-deposit`); withdrawals hand out the coins or notes the player names (`Counter.issue` from the bank, reason `sneakynpcs:bank-withdraw`); the wallet button moves wallet money of the character worn into the bank and back (`Books.post`, the same two reasons). Nothing at the bank is unlocked by a skill; an old `gates:` key still loads and is ignored. The coin and note items are SneakyEconomy's cash items.

Right-clicking a bank note deposits it while the player stands in the WorldGuard region named by the first loaded bank menu's `noteDepositRegion` (default `world:bank`). It goes through SneakyItems' `MagicItemClickEvent`. Without WorldGuard, notes are only deposited from the menu.

## Pony credit cards

Shop purchases priced in coin go on a pony credit card the player carries that takes the whole price, before carried cash or the wallet are touched, the same order as a SneakyHorses auction bid. The cards are [SneakyHorses](https://github.com/Team-Sneakymouse/SneakyHorses) items; the debt is kept in [SneakyMobile](https://github.com/Team-Sneakymouse/SneakyMobile)'s one debt ledger (since 2026-12-06), where it's paid off through the Banking app. `shop/CreditCardPayments.kt` calls `com.sneakymouse.sneakymobile.api.DebtApi` (`charge`, `refund`, `cardName`). The ledger counts whole gold, so a price that isn't whole gold rounds up. SneakyMobile is an optional dependency joined to the classpath; without it no card pays. A purchase that can't be delivered is refunded off the card, or its charge refunded. The tailor doesn't use cards.
