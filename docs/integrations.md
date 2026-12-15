# NPC integrations

## Money: SneakyEconomy

Every price, payout, bank balance and cash item goes through [SneakyEconomy](https://github.com/Team-Sneakymouse/SneakyEconomy), a required dependency; `money/NpcMoney.kt` is the one place that calls it. SneakyNPCs reads no money variables and makes or removes no coin, note or gold-bar item itself. Its world accounts and reasons:

| Flow | From | To | Reason |
| --- | --- | --- | --- |
| Buying at a shop or the tailor | carried cash, then the worn character's wallet (a player currency: the bank) | `world/sneakynpcs:buy` | `sneakynpcs:buy` |
| Selling to an NPC | `world/sneakynpcs:sell` | the worn character's wallet | `sneakynpcs:sell` |
| Bank deposit | carried coins and notes (all of them, or an amount), or the wallet | `bank/<player>` | `sneakynpcs:bank-deposit` |
| Bank withdrawal | `bank/<player>` | coins or notes in hand, or the wallet | `sneakynpcs:bank-withdraw` |
| Cash into the wallet, at the bank | carried coins and notes | the worn character's wallet | `sneakynpcs:cash-to-wallet` |
| Wallet into cash, at the bank | the worn character's wallet | coins or notes in hand | `sneakynpcs:wallet-to-cash` |
| Quest and dialogue cash, money-variable rewards | `world/sneakynpcs:quest` | items in hand; the wallet (coin) or the bank (Dragon Coins, Street Cred, medals) | `sneakynpcs:quest` |
| Quest and dialogue cash costs | carried cash items | `world/sneakynpcs:quest-cost` | `sneakynpcs:quest-cost` |

Prices and item stored values (`store_value_currency`) name a unit of an economy currency (`penny`, `silver`, `gold`, `dragoncoins`, `streetcred`, `medals`, `goldbar`). `holywrit` (and, on Dev, `red_gems`) stays an item price outside the economy: the shop takes those items (`ShopPrices.ITEM_PRICES`). Only items priced in coin can be sold. An NPC's `wallet.currency` is a coin unit; an NPC whose till is in anything else (SneakySneakymon's `red_gems`) loads with a warning and buys nothing from players. `currencies.yml` is gone; a copy left in the data folder is not read. A shop menu's `bankDisplay` key is accepted and ignored.

**Money rewards** are typed: a currency id (for coin, also a unit) and a whole amount, or a cash item id and a count. They load without a warning and are paid from `world/sneakynpcs:quest`, coin into the wallet of the character worn and Dragon Coins, Street Cred and medals into the player's bank; a cash item is issued and handed over.

| | Quest reward (NPC YAML) | Dialogue action (JSON) |
| --- | --- | --- |
| Coin | `- currency: coin`<br>`  unit: gold`<br>`  amount: 5` | `{"type": "money", "currency": "coin", "unit": "gold", "amount": 5}` |
| Dragon Coins, Street Cred, medals | `- currency: dragoncoins`<br>`  amount: 300` | `{"type": "money", "currency": "dragoncoins", "amount": 300}` |
| A cash item | `- item: money-gold`<br>`  amount: 3` | `{"type": "item", "item": "money-gold", "amount": 3}` |

Coin units are `penny`, `silver` and `gold`; the player currencies are `dragoncoins`, `streetcred` and `medals`.

The old form keeps working, paid exactly like the typed form: quest rewards `variable: bankPenny|bankSilver|bankGold|bankDragonCoin|bankStreetCred|leaderboardMedals, operation: add` with a whole amount above zero. A reload logs one info line for all of them, saying how many rewards in how many NPC files still name an old money variable and how the typed form is written. One that is a `set` or `subtract`, or adds zero, a negative or a fractional amount, is skipped alone, with a warning for its NPC file. A console command in a quest reward or dialogue runs as written, whatever it names. A shop requirement on one of those variables reads the player's bank in that unit.

## Commands and placeholders

`ExternalMenu` is configured with exactly one of `magicspell` or `command`:

- `magicspell: <id>` invokes `ms cast as <Minecraft player name> <id>` as console. The spell is looked up on each click: if MagicSpells doesn't have it, the player is told the option is unavailable and nothing is dispatched. At reload an unknown id is a warning (listed in the reload summary as "has warnings"), not an error, so the NPC and its other options still load.
- `command: "<command>"` dispatches the command as console after expanding PlaceholderAPI placeholders, for example `command: "nadiyaslots open %player_name%"`. There is no `asConsole` option: external commands always run from the console. Without PlaceholderAPI, a command that contains placeholders is not dispatched and the player is told to report it.

`QuestMenu` invokes the `questcomplete` spell through the same command form after completing a Quest. These depend on the corresponding deployed MagicSpells definitions.

Configured Quest command rewards choose console or player execution through `asConsole` and expand placeholders through PlaceholderAPI when available. Without PlaceholderAPI, the command is dispatched unchanged and unresolved placeholders produce a warning; there is no separate `%player%` replacement in SneakyNPCs.

`TailorMenu` depends on [SneakyMannequins](https://github.com/Team-Sneakymouse/SneakyMannequins): it reads `%sneakymannequins_skin_session_uid%` and invokes `sneakymannequins:mannequin item shirt`, `pants`, or `shirt pants` as the player. Missing mannequin/item permissions are granted temporarily around dispatch and removed afterward. The external and tailor handoffs close the Menu before dispatching on the next tick. The tailor's price is kept when the player goes offline before that tick or the command can't be dispatched, as before the economy.

## Bank

The bank menu (`type: bank`) is a row on the NPC's hub that opens the bank page (`screens3/Npc3Bank.kt`, art and fonts from `tools/npc3_art.py`). It moves money through [SneakyEconomy](https://github.com/Team-Sneakymouse/SneakyEconomy) and reads no variables. The page shows what is in the bank, what the player carries in coins and notes, the worn character's wallet and the bank's Dragon Coins (which can't be moved here), each short (`MoneyText.compactString`) with the exact amount in its hover text. Its six buttons each ask how much in a dialog (`Npc3BankDialog.kt`): a bare whole number is gold, `all` is everything the source holds, anything else is read by `Currencies.parse` (`2g 30s`, `5 gold`). Beside each button for the typed amount the dialog has one that moves everything without typing.

- **Deposit** cash: everything carried (`Counter.takeCash` of every coin and note), or an amount, which the counter takes from carried cash (`Counter.charge` into `bank/<player>` without the wallet): a coin worth more than what is left is broken and its change comes back as coins; a note's change goes into the wallet. Reason `sneakynpcs:bank-deposit`.
- **Withdraw** cash: as coins (`Currencies.coinsFor`), or as bank notes: of each coin typed (`10000g 10000s 10000p`), its whole thousands come out as the fewest notes of that coin (gold, silver or penny notes, 1k to 1m), and what is left of all parts as the fewest coins; a bare number and Everything as notes are gold. Made with `Counter.issue` from the bank in the player's name. Nothing moves unless all of it fits in the inventory. A coin's notes start at 1,000 of it. Reason `sneakynpcs:bank-withdraw`.
- **Deposit** and **Withdraw** on the wallet side move any amount between the worn character's wallet and the bank (`Books.post`, the same two reasons).
- **Cash into wallet** puts carried coins and notes, all or an amount, into the worn character's wallet without the bank (reason `sneakynpcs:cash-to-wallet`).
- **Wallet into cash** takes an amount (or all) of the worn character's wallet out as coins or notes, exactly as **Withdraw** cash but made with `Counter.issue` from the wallet, without the bank (reason `sneakynpcs:wallet-to-cash`).

There are no hidden keys (no Q, no Shift, no right-click meaning) and right-clicking a note no longer deposits it anywhere. An old `gates:` or `noteDepositRegion:` key still loads and is ignored. The coin and note items are SneakyEconomy's cash items.

## Pony credit cards

Shop purchases priced in coin go on a pony credit card the player carries that takes the whole price, before carried cash or the wallet are touched, the same order as a SneakyHorses auction bid. The cards are [SneakyHorses](https://github.com/Team-Sneakymouse/SneakyHorses) items; the debt is kept in [SneakyMobile](https://github.com/Team-Sneakymouse/SneakyMobile)'s one debt ledger (since 2026-12-06), where it's paid off through the Banking app. `shop/CreditCardPayments.kt` calls `com.sneakymouse.sneakymobile.api.DebtApi` (`charge`, `refund`, `cardName`). The ledger counts whole gold, so a price that isn't whole gold rounds up. SneakyMobile is an optional dependency joined to the classpath; without it no card pays. A card purchase that can't be delivered has its charge credited back to the card and what arrived taken back. A purchase paid with cash or the wallet (or Holy Writ) that can't be delivered keeps the payment and what arrived, as before the economy. The tailor doesn't use cards.
