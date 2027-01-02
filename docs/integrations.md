# NPC integrations

## Database: SneakyDB

NPC content is in PostgreSQL ([npc-content.md](npc-content.md)), reached through SneakyDB, a required dependency. The schema is `src/main/resources/db/migrations`, run at startup; when that fails there are no NPCs until a restart, and the rest of the plugin (bank and wallet pages) works. Player data stays in `players/*.yaml`.

`dev-main`, `staging` and `live` (SneakyUtils' `ServerUtil.getServerId()`) also write `npc_status` and `catalogue`; the other servers on their databases only read.

## Money: SneakyEconomy

Every price, payout, bank balance and cash item goes through [SneakyEconomy](https://github.com/Team-Sneakymouse/SneakyEconomy), a required dependency; `money/NpcMoney.kt` is the one place that calls it. SneakyNPCs reads no money variables and makes or removes no coin, note or gold-bar item itself. Its world accounts and reasons:

| Flow | From | To | Reason |
| --- | --- | --- | --- |
| Buying at a shop or the tailor | carried cash, then the worn character's wallet (a player currency: the bank); or the world account of a payer (SneakyEconomy statement 102) | `world/sneakynpcs:buy` | `sneakynpcs:buy` |
| Selling to an NPC | `world/sneakynpcs:sell` | the worn character's wallet | `sneakynpcs:sell` |
| Money put in on the bank page | a carried stack of coins or notes | `bank/<player>` | `sneakynpcs:bank-deposit` |
| Money taken out on the bank page | `bank/<player>`, then the worn character's wallet | coins or notes in hand | `sneakynpcs:bank-withdraw` |
| The bank page's arrow, wallet to bank | the worn character's wallet | `bank/<player>` | `sneakynpcs:bank-deposit` |
| The bank page's arrow, bank to wallet | `bank/<player>` | the worn character's wallet | `sneakynpcs:bank-withdraw` |
| Money put in on the wallet page | a carried stack of coins or notes | the worn character's wallet | `sneakynpcs:cash-to-wallet` |
| Money taken out on the wallet page | the worn character's wallet | coins or notes in hand | `sneakynpcs:wallet-to-cash` |
| Special notes put in on the wallet page | `world/sneakyeconomy:special-notes` | `sneakyeconomy:notes/<character>` | `sneakyeconomy:notes-in` |
| Special notes taken out on the wallet page | `sneakyeconomy:notes/<character>`, over `sneakyeconomy:notes-moving` | notes in hand | `sneakyeconomy:notes-out`, `sneakyeconomy:notes-arrived` |
| Dialogue cash and money | `world/sneakynpcs:quest` | items in hand; the wallet (coin) or the bank (Dragon Coins, Street Cred, medals) | `sneakynpcs:quest` |
| Card bonuses that pay (Three-Fifty, the Slums pickpocket) | `world/sneakynpcs:card-bonus` | the wallet | `sneakynpcs:card-bonus` |
| Card bonuses that cost (Three-Fifty, Monica's tab) | carried cash, the wallet; the tab also the bank | `world/sneakynpcs:card-bonus` | `sneakynpcs:card-bonus` |
| Dialogue cash costs | carried cash items | `world/sneakynpcs:quest-cost` | `sneakynpcs:quest-cost` |

Prices and item stored values (`store_value_currency`) name a unit of an economy currency (`penny`, `silver`, `gold`, `dragoncoins`, `streetcred`, `medals`, `goldbar`). `holywrit` (and, on Dev, `red_gems`) stays an item price outside the economy: the shop takes those items (`ShopPrices.ITEM_PRICES`). Only items priced in coin can be sold. An NPC's `till.currency` is a coin unit; an NPC whose till is in anything else (SneakySneakymon's `red_gems`) buys nothing from players.

**Money rewards** are typed: a currency id (for coin, also a unit) and a whole amount, or a cash item id and a count. They are paid from `world/sneakynpcs:quest`, coin into the wallet of the character worn and Dragon Coins, Street Cred and medals into the player's bank; a cash item is issued and handed over.

| | Dialogue action |
| --- | --- |
| Coin | `{"type": "money", "currency": "coin", "unit": "gold", "amount": 5}` |
| Dragon Coins, Street Cred, medals | `{"type": "money", "currency": "dragoncoins", "amount": 300}` |
| A cash item | `{"type": "item", "item": "money-gold", "amount": 3}` |

Coin units are `penny`, `silver` and `gold`; the player currencies are `dragoncoins`, `streetcred` and `medals`.

A shop requirement may name an old money variable (`bankPenny`, `bankSilver`, `bankGold`, `bankDragonCoin`, `bankStreetCred`, `leaderboardMedals`): it reads the player's bank in that unit.

## Commands and placeholders

An `external` row has exactly one of `spell` or `command`:

- `"spell": "<id>"` invokes `ms cast as <Minecraft player name> <id>` as console. The spell is looked up on each click: if MagicSpells doesn't have it, the player is told the option is unavailable and nothing is dispatched. An unknown id is only reported when the NPC loads.
- `"command": "<command>"` dispatches the command as console after expanding PlaceholderAPI placeholders, for example `"command": "nadiyaslots open %player_name%"`. External commands always run from the console. Without PlaceholderAPI, a command that contains placeholders is not dispatched and the player is told to report it.

`sneakynpcs backissues <npc> <player>` opens the shop page of that NPC with Gossip Girl's past issues, and `sneakynpcs weedseeds <npc> <player>` with the weed seeds of the day, both for an `external` row (below).

`TailorMenu` depends on [SneakyMannequins](https://github.com/Team-Sneakymouse/SneakyMannequins): it reads `%sneakymannequins_skin_session_uid%` and invokes `sneakymannequins:mannequin item shirt`, `pants`, or `shirt pants` as the player. Missing mannequin/item permissions are granted temporarily around dispatch and removed afterward. The external and tailor handoffs close the Menu before dispatching on the next tick. The tailor's price is kept when the player goes offline before that tick or the command can't be dispatched, as before the economy.

## Bank and wallet pages

Two pages of one window (`screens3/Npc3Money.kt`, art and fonts from `tools/npc3_art.py`). The bank page opens from an NPC's `bank` row. The wallet page opens from any plugin through SneakyCharacterManager's `WalletScreen` service (`net.sneakycharactermanager.paper.api.wallet`), which this plugin registers: the wallet row of `/char` and the purses of SneakyWishes use it. Both move money through [SneakyEconomy](https://github.com/Team-Sneakymouse/SneakyEconomy) and read no variables. The bank page shows what the bank and the worn character's wallet hold, short (`MoneyText.compactString`) with the exact amount in the hover text. The wallet page shows only the wallet, exact while it fits.

- **Out:** a click on a picture takes one of that coin or note out (the coin, or a note of 1k, 10k, 100k or 1m, in pennies, silver or gold). A shift-click takes a stack, or as much of one as the money and the room allow. The wallet page takes it from the wallet. The bank page takes it from the bank, and what the bank is short of from the wallet, in one transfer. Nothing moves unless all of it is paid for and fits in the inventory.
- **In:** a shift-click on a stack of coins or notes in the player's own inventory puts that stack into the bank (bank page) or the wallet (wallet page). On the wallet page, money dropped on the empty slot goes in too: left-click the whole stack, right-click one, a number key that hotbar stack. The stack is removed, booked with `Counter.retire` and put back at once when the economy refuses it; it never lies in the slot. Every other item stays where it is, also special money (casino dollars, checks, gold bars); the wallet's other pages take the special notes.
- **Between bank and wallet:** the arrow between the two balances of the bank page points where the money goes: right into the wallet (how it starts), left into the bank. A right-click turns it, a left-click opens a dialog (`Npc3BankDialog`) for the amount: a number of gold, "2g 30s", or all; a number may be in thousands or millions ("100k", "1.5m g"). It is one transfer between the two accounts, all of it or nothing, and only for the character worn when the dialog opened. Cancel, Esc and every answer open the bank page again with the arrow as it was; closing the game moves nothing.
- A coin or note counts in its own coin everywhere on both pages: "1,000 pennies", never 20 silver. Its hover text has two lines: what a click hands out, and what a shift-click does ("Shift +" and the left-click symbol, "99,000 pennies"), which is the number the money and the room allow at that moment.
- The inventory below is the player's own and works as usual. The upper part holds only pictures and blanks: nothing can be placed in, dragged across or collected from it. A click another plugin has cancelled moves no money.
- **Special notes:** the wallet page has six tabs in its last row: the coins, and Space Vegas, Lacka, Princess, Mice Bucks (SneakyWishes' Cash notes) and Radical. Each shows that kind's own balance and hands out its own notes, one with a click and a stack with a shift-click. Notes go in with a shift-click on a stack, on the empty slot, or all that is carried with "Put in all you carry"; a page takes only its own kind. The balances are SneakyEconomy's (`SneakyEconomy.notes()`, statement 103), which moves the items itself and answers a few ticks later, when they are safe. A click before that does nothing. No price is paid from them, and they are not offered as currencies to the NPC editors.
- What happened stands on the page, never in the chat. Esc goes back to where the page was opened from.

The coin and note items are SneakyEconomy's cash items.

## Pony credit cards

Shop purchases priced in coin go on a pony credit card the player carries that takes the whole price, before carried cash or the wallet are touched, the same order as a SneakyHorses auction bid. When a payer of SneakyEconomy pays the price (its statement 102; SneakySDG's Mommy's Credit Card), the shop asks for that first and charges no card of the player's. The shop and the tailor tell the economy who sells and what (`Charge.purchase`), for the payer's list. The cards are [SneakyHorses](https://github.com/Team-Sneakymouse/SneakyHorses) items; the debt is kept in [SneakyMobile](https://github.com/Team-Sneakymouse/SneakyMobile)'s one debt ledger (since 2026-12-06), where it's paid off through the Banking app. `shop/CreditCardPayments.kt` calls `com.sneakymouse.sneakymobile.api.DebtApi` (`charge`, `refund`, `cardName`). The ledger counts whole gold, so a price that isn't whole gold rounds up. SneakyMobile is an optional dependency joined to the classpath; without it no card pays. A card purchase that can't be delivered has its charge credited back to the card and what arrived taken back. A purchase paid with cash or the wallet (or Holy Writ) that can't be delivered keeps the payment and what arrived, as before the economy. The tailor doesn't use cards.

## Talks for strangers (`api.TalkScreens`)

SneakyMoonwell shows some talks on a web page, to visitors who aren't players. `TalkScreens.get()` tells it who has something to say to a stranger (`speakers`), how a talk begins (`start`) and what follows an answer (`answer`). Main thread only.

It's an allow list (`talk/PlainTalk.kt`): the first entry without conditions, nodes that do nothing but make sounds and have no `%placeholder%`, and answers without conditions, limits (`once`, `daily`) or actions that lead to such a node, to `@chat` or to the end. So nothing in it gives, takes, sells, starts a quest, runs a command or looks at a player, and nothing is saved or told to the Chronicle. A new kind of condition or action stays out until it's let in there. `{name}` stays in the text for whoever shows it.

## Gossip Girl's past issues (SneakyGossipGirl, optional)

Cindilyn Lotus sells every issue of the newspaper that ever came out (Rob, 2026-12-24). Players publish new ones all the time, so they aren't offers in her document: the row runs a command that opens the normal shop page (`Npc3Screen.openWares`) with what SneakyGossipGirl says there is (`com.sneakygossipgirl.api.GossipBackIssues`, `shop/BackIssues.kt`).

```json
{ "type": "external", "label": "Gossip Girl", "hint": "Every past issue", "icon": "lom:sneakygossipgirl_paper", "command": "sneakynpcs backissues CindilynLotus %player_name%" }
```

- Preview: `docs/npc3_back_issues_preview.png` (papers and sold-out signs made up). Newest first, 36 to a page. Prices, their rise with every new issue and what is sold out for the day are SneakyGossipGirl's (`shop/BackIssues.kt` there). A sold-out one shows the shop's usual sold-out sign and "Sold out today".
- A click pays like any shop purchase (credit card, carried cash, wallet) and calls `ShopPurchaseEvent`. The issue is looked up again first: gone, sold out or dearer than what was shown, nothing is charged and the page is drawn again.
- The papers have no stored value, so no shop buys them back.
- Without SneakyGossipGirl, or with one from before it had past issues, the page says "Nothing for sale".

## Tracked quests on the HUD (SneakyHud, optional)

`talk/QuestTracker.kt` hands SneakyHud finished lines (`SneakyHudApi.trackedQuests` with `HudQuest` and `HudGoal`): this plugin
decides what is tracked, counted and said, SneakyHud how it fits. Details in `docs/dialogue.md`, "Tracked quests".

## NPCs another plugin has shut (`api.ClosedNpcs`)

A plugin whose NPC isn't ready for players yet (SneakySneakymon's Professor Oakley) shuts it with `ClosedNpcs.close("professoroakley") { player -> ... }`, on the main thread while SneakyNPCs is enabled; the predicate says who still gets in. `ClosedNpcs.open(id)` ends it. Import it, and declare SneakyNPCs with `load: OMIT`, `required: false` and `join-classpath: true`.

- `/sneakynpcs opengui`, `talk`, `backissues` and `weedseeds` open nothing for that NPC and say nothing: the plugin that shut it tells the player. Windows that were open close.
- Quests from it, and steps handed in at it, are in no quest log, journal or reminder. Their flags and progress stay.
- `TalkScreens` has nothing of it for the website, whoever is still let in.
- Nothing is saved: the plugin shuts it again whenever SneakyNPCs starts.

## Closing the Dragon Coin shops

`/sneakynpcs dragoncoinshops off` closes everything priced in Dragon Coins at every NPC at once, `on` opens it again, and `status` (or nothing) says which it is. `toggle` flips it; scripts use `on` and `off`. All of it works from the console. The permission is `sneakynpcs.dragoncoinshops`, which works without `sneakynpcs` and doesn't come with it.

- The price decides (`shop/DragonCoinShops.kt`), never the NPC: the NPC's offers in other money, its talk and its quests go on. A Dragon Coin item priced in gold is still sold.
- `ShopTransactionService` refuses purchases, presents and the tailor, also from a window or pop-up that was open before. Nothing is taken.
- A shop whose offers are all closed says "Closed for now" in red on the NPC's hub row and on its shop page. Each closed offer says "The Dragon Coin shop is closed for now."
- `/dcitems` still opens from an item the player has unlocked, and presents bought before can be unwrapped.
- The state is SneakyVariables' global `sneakynpcs_dragoncoin_shops_closed` (1 is closed), so it survives restarts. The servers on one database share it; Dev and Live each have their own.
- Dragon Coins spent in other plugins (SneakyKites' kite skins) aren't affected.

## Beans of the day (SneakyDrugs, optional)

Nadiya Azveltara sells the seeds of five strains a day (Rob, 2026-12-24), on a shop page of their own like the past issues above. Players read "beans", because "seed" means a flower seed; the code and the ids keep "seed":

```json
{ "type": "external", "label": "Beans", "hint": "Five kinds. One a day.", "icon": "lom:sneakydrugs_seed", "command": "sneakynpcs weedseeds NadiyaAzveltara %player_name%" }
```

- **Which strains:** `SneakyDrugsApi.ordinarySeeds()` names every strain that doesn't have to be bred, so new ones follow by themselves. `shop/DailySeeds.kt` draws five for the Shop Date, the same for everyone. The draw comes from the date and the strain ids, so nothing is saved and a restart changes nothing.
- **Price:** `SneakyDrugsApi.beanPrices()`, strain id to pennies, asked in whole gold. The value stored on the seed is only what an NPC pays for one. A strain without a price isn't sold.
- **Limit:** each character can buy one a day, whichever of the five. What they bought today is the SneakyVariables text `sneakynpcs_weed_seeds_bought` (`<date>|<strain>,<strain>`). How many, and whether it counts per character, account or for the whole shop, is in one place: the companion of `DailySeeds`.
- A click looks the seed up again first, so a page left open past midnight sells nothing that isn't in today's five. `ShopPurchaseEvent` calls a seed `weed-seed-<strain>`.
- Without SneakyDrugs, or with one from before `beanPrices`, the page says "Nothing for sale". While the character's values are still loading, everything shows as sold out.
- Anything she should always sell (growing tools, a guide) is a normal offer in her shop's document, no code.

## Dragon Coin items (SneakyDragonCoins, optional)

An offer whose item is marked `pdc-permanent.dragon_coin_item` (SneakyDragonCoins' Dragon Coin items, Rob 2026-12-18)
sells differently (`shop/DragonCoinItems.kt`, called from `ShopTransactionService.purchase`):

- left-click asks first: "Are you buying this for yourself or as a gift for others?" Which step leads where is
  `screens3/DragonCoinFlow.kt`; its pop-ups and the drawn paper picker are in `screens3/Npc3Gift.kt`. Every step has a way
  back and a Cancel to the shop, a step's buttons work once, and nothing is paid before the last yes.
- for yourself: a confirmation with the item's picture, then the shop price unlocks it for the account and SneakyDragonCoins
  hands over its one working copy (`DragonCoinsApi.unlock`). No room is no reason to refuse: the copy waits there.
- unlocked already: the same question offers their copy (the Dragon Coin inventory, `/dcitems`) or another as a gift.
- as a gift (right-click goes straight there): pick a wrapping paper, write To and From, and confirm with a picture of the
  present. The result is a sealed SneakyChristmas present (`SneakyWrappingPaperApi.dragonCoinGift`) with a one-time gift id
  (`DragonCoinsApi.newGift`). It unlocks the item for whoever unwraps it, not for the buyer.
- at the last yes the offer is looked up again (`shop/CurrentOffer.kt`): gone or at another price, nothing is bought. The
  purchase itself checks the shop switch, the unlock, the stock and the room.
- pictures in the pop-ups and the picker are copies without any item data, so none of them is a present or an item to take.
- without SneakyDragonCoins (or while it can't read its unlocks) marked items aren't sold; without SneakyChristmas there
  are no gifts, so nothing is asked and a click goes right to the confirmation (or the copy).

**Toys** (Rob, 2027-01-02): an offer of a `toy-…` item priced in Dragon Coins sells the same way without the mark. The toy
stays SneakyInventoryUtils' (`toyOwned…`), which SneakyDragonCoins asks (`DragonCoinsApi.isAccountItem`). While nobody can
unlock it, it isn't sold; it never goes over the counter as a plain item.

`SneakyDragonCoinsUnlocks` calls `DragonCoinsApi`, `SneakyChristmasGiftWrap` the presents' API. Mr. Chapeau sells
them in his Magical Goods; some of the plugins they come from repeat the price, as the offer's `note` says.

## Duel Disk card bonuses (SneakyCardGames, optional)

`cards/NpcCards.kt` asks `SneakyCardGamesApi` for the bonuses a player's cards switch on; all of them are per account. `CardRules.kt` has the numbers. Discounts change the prices of the shop page (`CardRules.cheaper`), only for coin prices and never more than 40% together, so a player pays what they saw. What a sale pays on top comes out of the same till.

| Combo | What it does |
| --- | --- |
| do-you-like-business | click the shopkeeper's portrait on the hub: 15% off there for the rest of the day, one shop a day |
| the-smirk | click the portrait with both hands empty: every other shrug gives 15% off until the window closes, one shrug a window |
| slum-tower-penthouse | 15% off while standing in the Slums; once a day 5 gold turn up in the pocket there |
| Key to the City | 5% off for everyone in the district (SneakyPowerSystems' `grid.CityKey.holder`) |
| no-such-thing-as-bad-press | 10% off everywhere for the rest of the day when a Gossip Girl paper of that day has a story about the character they play (SneakyGossipGirl's `GossipPapers.storyAbout`) |
| kaiba-corp-hostile-takeover | the first purchase of the day from 1,000 to 50,000 gold costs 5% less |
| put-it-on-monica-s-tab | right-click an offer: once a day something up to 500 gold is free; at midnight between 1 gold and all of it is taken back from the character who took the thing, from the bank too. While another character is played the bill waits, and is paid once when that one is played again. When they have too little, nothing is taken and it's tried again every ten minutes. No new tab for the account while one is open |
| black-dragon-black-market | sales pay 20% more at night |
| the-small-print | right-click the sell box with an empty cursor to sign: an hour of 30% more, then the first sale after that day pays nothing |
| your-great-grandmother-s-tab | the first NPC of the day where it opens an offer counts the player one standing higher for 10 minutes |
| i-need-about-three-fifty | a lady asks for 3.50 gold; between then and midnight 350 gold arrive |
| random-jimmies | NPCs with Jimmy in their name greet the player; one an hour hands over goo, a bone or scraps |

Open tabs, promised finds, the signature and the shop that has the card are in the player's own data (`sneakynpcs:cards_*`), so they survive a restart; money that is due while the player is away moves when they are back, a tab when they play its character (its id is the fourth part of the entry).
