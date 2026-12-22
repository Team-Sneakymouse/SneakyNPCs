# NPC integrations

## Money: SneakyEconomy

Every price, payout, bank balance and cash item goes through [SneakyEconomy](https://github.com/Team-Sneakymouse/SneakyEconomy), a required dependency; `money/NpcMoney.kt` is the one place that calls it. SneakyNPCs reads no money variables and makes or removes no coin, note or gold-bar item itself. Its world accounts and reasons:

| Flow | From | To | Reason |
| --- | --- | --- | --- |
| Buying at a shop or the tailor | carried cash, then the worn character's wallet (a player currency: the bank) | `world/sneakynpcs:buy` | `sneakynpcs:buy` |
| Selling to an NPC | `world/sneakynpcs:sell` | the worn character's wallet | `sneakynpcs:sell` |
| Money put in on the bank page | a carried stack of coins or notes | `bank/<player>` | `sneakynpcs:bank-deposit` |
| Money taken out on the bank page | `bank/<player>`, then the worn character's wallet | coins or notes in hand | `sneakynpcs:bank-withdraw` |
| The bank page's arrow, wallet to bank | the worn character's wallet | `bank/<player>` | `sneakynpcs:bank-deposit` |
| The bank page's arrow, bank to wallet | `bank/<player>` | the worn character's wallet | `sneakynpcs:bank-withdraw` |
| Money put in on the wallet page | a carried stack of coins or notes | the worn character's wallet | `sneakynpcs:cash-to-wallet` |
| Money taken out on the wallet page | the worn character's wallet | coins or notes in hand | `sneakynpcs:wallet-to-cash` |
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

## Bank and wallet pages

Two pages of one window (`screens3/Npc3Money.kt`, art and fonts from `tools/npc3_art.py`). The bank page opens from an NPC's `type: bank` row. The wallet page opens from any plugin through SneakyCharacterManager's `WalletScreen` service (`net.sneakycharactermanager.paper.api.wallet`), which this plugin registers: the wallet row of `/char` and the purses of SneakyWishes use it. Both move money through [SneakyEconomy](https://github.com/Team-Sneakymouse/SneakyEconomy) and read no variables. The bank page shows what the bank and the worn character's wallet hold, short (`MoneyText.compactString`) with the exact amount in the hover text. The wallet page shows only the wallet, exact while it fits.

- **Out:** a click on a picture takes one of that coin or note out (the coin, or a note of 1k, 10k, 100k or 1m, in pennies, silver or gold). A shift-click takes a stack, or as much of one as the money and the room allow. The wallet page takes it from the wallet. The bank page takes it from the bank, and what the bank is short of from the wallet, in one transfer. Nothing moves unless all of it is paid for and fits in the inventory.
- **In:** a shift-click on a stack of coins or notes in the player's own inventory puts that stack into the bank (bank page) or the wallet (wallet page). On the wallet page, money dropped on the empty slot goes in too: left-click the whole stack, right-click one, a number key that hotbar stack. The stack is removed, booked with `Counter.retire` and put back at once when the economy refuses it; it never lies in the slot. Every other item stays where it is, also special money (casino dollars, checks, gold bars).
- **Between bank and wallet:** the arrow between the two balances of the bank page points where the money goes: right into the wallet (how it starts), left into the bank. A right-click turns it, a left-click opens a dialog (`Npc3BankDialog`) for the amount: a number of gold, "2g 30s", or all. It is one transfer between the two accounts, all of it or nothing, and only for the character worn when the dialog opened. Cancel, Esc and every answer open the bank page again with the arrow as it was; closing the game moves nothing.
- A coin or note counts in its own coin everywhere on both pages: "1,000 pennies", never 20 silver. Its hover text has two lines: what a click hands out, and what a shift-click does ("Shift +" and the left-click symbol, "99,000 pennies"), which is the number the money and the room allow at that moment.
- The inventory below is the player's own and works as usual. The upper part holds only pictures and blanks: nothing can be placed in, dragged across or collected from it. A click another plugin has cancelled moves no money.
- What happened stands on the page, never in the chat. Esc goes back to where the page was opened from.

An old `gates:` or `noteDepositRegion:` key on a bank menu still loads and is ignored. The coin and note items are SneakyEconomy's cash items.

## Pony credit cards

Shop purchases priced in coin go on a pony credit card the player carries that takes the whole price, before carried cash or the wallet are touched, the same order as a SneakyHorses auction bid. The cards are [SneakyHorses](https://github.com/Team-Sneakymouse/SneakyHorses) items; the debt is kept in [SneakyMobile](https://github.com/Team-Sneakymouse/SneakyMobile)'s one debt ledger (since 2026-12-06), where it's paid off through the Banking app. `shop/CreditCardPayments.kt` calls `com.sneakymouse.sneakymobile.api.DebtApi` (`charge`, `refund`, `cardName`). The ledger counts whole gold, so a price that isn't whole gold rounds up. SneakyMobile is an optional dependency joined to the classpath; without it no card pays. A card purchase that can't be delivered has its charge credited back to the card and what arrived taken back. A purchase paid with cash or the wallet (or Holy Writ) that can't be delivered keeps the payment and what arrived, as before the economy. The tailor doesn't use cards.

## Dragon Coin items (SneakyDragonCoins, optional)

An offer whose item is marked `pdc-permanent.dragon_coin_item` (SneakyDragonCoins' Dragon Coin items, Rob 2026-12-18)
sells differently (`shop/DragonCoinItems.kt`, called from `ShopTransactionService.purchase`):

- left-click, not unlocked: after an "Are you sure?" the shop price unlocks it for the account and SneakyDragonCoins
  hands over its one working copy (`DragonCoinsApi.unlock`). No room is no reason to refuse: the copy waits there.
- left-click, unlocked: opens the Dragon Coin inventory (`/dcitems`), where the copy is called back.
- right-click: buys it as a gift (`screens3/Npc3Gift.kt`): pick a wrapping paper, write To and From, say yes. The result
  is a sealed SneakyChristmas present (`SneakyWrappingPaperApi.dragonCoinGift`) with a one-time gift id
  (`DragonCoinsApi.newGift`). It unlocks the item for whoever unwraps it, not for the buyer.
- without SneakyDragonCoins (or while it can't read its unlocks) marked items aren't sold; without SneakyChristmas there
  are no gifts.

`DragonCoinsApi` is called by reflection (`ReflectiveDragonCoinUnlocks`), like the presents (`ReflectiveGiftWrap`). Mr. Chapeau's Magical Goods lead with the
Clicky Pen and the Pop-It Pad at 2,500 Dragon Coins each, then SneakyMobile's Princess Flip at 55,555
(`screens3/JarOffers.kt`).
