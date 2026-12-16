# SneakyNPCs

SneakyNPCs defines configurable in-game NPC interactions for quests, shops, reputation, taxes, tailoring, and external menu actions.

## Language

**NPC**:
A configured in-game persona that players interact with through menus, shops, quests, taxes, tailoring, or external actions. An NPC is not the live Minecraft entity or mob instance.
_Avoid_: Mob, entity, villager, character

**Menu**:
A player-facing interaction screen or action node attached to an NPC. Menus include selection, quest, shop, custom, external, tailor, taxes, and bank interactions.
_Avoid_: GUI, inventory screen

**Root Menu**:
The entry menu for an NPC interaction, from which any nested menus are reached.
_Avoid_: Main GUI, home screen

**Selection Menu**:
A menu whose purpose is to present choices that lead to other menus. Other menu types may also lead to child menus when their own domain requires it.
_Avoid_: Main menu, hub, submenu selector

**Child Menu**:
A menu reached from another menu during an NPC interaction.
_Avoid_: Submenu, nested GUI

**Shop Menu**:
A menu where players buy offered items from an NPC and may sell eligible items to that NPC.
_Avoid_: Store, market, vendor GUI

**Shop Offer**:
A configured item listing in a Shop Menu that the NPC sells to the player, including its purchasable item, price, requirements, and stock limits.
_Avoid_: Shop item, listing, product

**Sellable Item**:
An item priced in a currency that allows player-to-NPC selling.
_Avoid_: Offer, shop offer

**Sell Transaction**:
A completed or attempted transaction where the player sells a Sellable Item to an NPC.
_Avoid_: Sale, sell offer, buyback

**Purchase**:
A completed or attempted transaction where the player buys a Shop Offer from an NPC.
_Avoid_: Buy transaction, sale

**Currency**:
A kind of money of SneakyEconomy: coin (penny, silver and gold are 1, 50 and 2500 of it), Dragon Coins, Street Cred, medals and gold bars. SneakyEconomy owns the ids, the units and the cash items.
_Avoid_: Money item

**Wallet**:
The coin balance of the character a player wears, kept by SneakyEconomy. Shops and the tailor take carried cash first and the wallet second; sales pay into it.
_Avoid_: Purse, bank

**NPC Wallet**:
An NPC's till: the player-specific amount of coin an NPC still pays that player for Sell Transactions, restocked over time. SneakyNPCs' own number in the player file, not money of the economy.
_Avoid_: Wallet, player wallet, shop balance, NPC bank

**Native Currency**:
The coin unit (penny, silver or gold) an NPC Wallet's size and restock are written in.
_Avoid_: Wallet currency

**Stored Value**:
The currency and amount attached to a MagicItem that determine purchase price and sell payout.
_Avoid_: PDC price, item price

**Price**:
The currency amount required to Purchase a Shop Offer.
_Avoid_: Value

**Discount**:
A configured reduction of a Shop Offer's Price, either a percent off or a set lower amount in the same currency. The shop charges the reduced Price and shows the regular one struck through.
_Avoid_: Sale, on sale, markdown

**Shop Offer Availability**:
A config-load condition set that determines whether a Shop Offer is shown in a Shop Menu at all, independent of player-specific requirements and Stock. A Shop Offer is available when any of its availability conditions are true.
_Avoid_: Requirement, stock, visibility rule

**Disabled Shop Offer**:
A configured Shop Offer intentionally hidden from a Shop Menu while retained for future use, placeholders, or reference.
_Avoid_: Removed offer, unavailable stock, failed requirement

**Shop Date**:
The calendar date used to evaluate Shop Offer Availability, based on a fixed UTC-7 offset.
_Avoid_: Server date, local date, reset time

**Random Availability Group**:
A set of Shop Offers where exactly one member is chosen uniformly at config load, seeded with the Shop Date, to satisfy the random-group availability condition. Other Shop Offer Availability conditions may still make other members available.
_Avoid_: Weighted group, eligibility pool, random requirement

**Payout**:
Currency given to the player after a Sell Transaction.
_Avoid_: Refund, reward, price

**Stock**:
The available quantity of a limited Shop Offer for a player at an NPC.
_Avoid_: Limit

**Restock**:
Replenishing Stock or an NPC Wallet over time.
_Avoid_: Refill, regenerate

**Shop Item Requirement**:
A condition a player must satisfy before Purchasing a Shop Offer. A Shop Offer's Shop Item Requirements are conjunctive: the player must satisfy all of them.
_Avoid_: Requirement, shop requirement

**Reputation Requirement**:
A Shop Item Requirement satisfied when the player's Reputation with the NPC that owns the Shop Offer is at least its inclusive, potentially fractional threshold. It cannot reference another NPC's Reputation.
_Avoid_: Cross-NPC requirement, global reputation requirement

**Requirement-Hidden Shop Offer**:
A Shop Offer that is not shown to a player because the player does not satisfy a Shop Item Requirement that hides the offer. Shop Offers remain shown when the player only fails Shop Item Requirements that do not hide the offer.
_Avoid_: Unavailable offer, disabled offer, invisible item

**Quest Item**:
An item required to complete a Quest.
_Avoid_: Requirement, turn-in item

**Quest**:
A single completable step in an NPC's ordered quest sequence.
_Avoid_: Questline

**Quest Chain**:
An NPC's ordered sequence of Quests.
_Avoid_: Questline

**Active Quest**:
The first incomplete Quest in a Quest Chain.
_Avoid_: Current quest

**Quest Reward**:
An item, money, variable change, reputation change, or command applied when a Quest is completed. Money is typed: a currency (and, for coin, a unit) and an amount, paid through SneakyEconomy.
_Avoid_: Prize, completion output

**Reputation**:
A player's standing with one NPC. A player with no recorded standing for an NPC has zero Reputation with that NPC.
_Avoid_: Friendship, global reputation

**Custom Menu**:
A menu that opens a configured custom GUI by id.
_Avoid_: External menu

**External Menu**:
A menu action that hands the player off to an interaction outside SneakyNPCs, by casting a MagicSpell or running a console command.
_Avoid_: Custom menu, spell menu

**Tailor Menu**:
A menu where a player pays to edit clothing through the tailor service.
_Avoid_: Mannequin menu, clothing GUI

**Taxes Menu**:
The tax counter. There is no tax in the first version of the economy, so NPC Screens 3 never shows a row for it (Rob, 2026-12-16).
_Avoid_: Tax shop, writ shop

**Bank Menu**:
The bank counter. It opens the Bank Page, where a player puts carried coins and Bank Notes into their bank and takes them out of it; what the bank is short of comes out of the wallet of the character they wear. An arrow between the two balances moves an amount from one to the other. The coins and notes on it are fixed in code (`BankRules`); their worth is the economy's.
_Avoid_: Bank GUI, bank account screen

**Wallet Page**:
The same page for the wallet of the worn character, opened anywhere from `/char` or a purse. It says nothing about the bank.
_Avoid_: Wallet GUI, NPC wallet (that is an NPC's till)

**Bank Note**:
A cash item of SneakyEconomy worth a fixed amount of coin (1k, 10k, 100k or 1M Penny, Silver or Gold). The Bank Page and the Wallet Page take and hand out every one.
_Avoid_: Check, voucher, banknote item
