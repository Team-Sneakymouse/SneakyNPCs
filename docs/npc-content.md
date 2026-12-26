# NPC content

Everything that describes one NPC is one JSON document in the database (`sneakynpcs.npcs`): its name and look, its
till, its hub rows with their shops, its jobs and its conversation. Nothing about a single NPC is in the jar or in a
file on the server. Rules that hold for every NPC (bank notes, the Questing Journal offer, money) stay in code.

Dev and Live have a database each. The Dashboard's NPCs page saves to Dev, where the change is in game at once, and
**Publish** copies one NPC to Live.

## Changing an NPC without the Dashboard

An agent or person with access to the **Dev** database changes NPCs there through the functions, never with an
`UPDATE`: a save made through them is in the history, can't overwrite a newer edit, and reloads the NPC in game. Don't
save to Live's database this way; an admin publishes from the Dashboard.

```sql
SELECT document, revision FROM sneakynpcs.npcs WHERE id = 'MrChapeau';
SELECT * FROM sneakynpcs.save_npc('MrChapeau', '<the whole document>'::jsonb, <revision>, 'Sells the slingshot', 'agent:rawb');
SELECT server, loaded, problems FROM sneakynpcs.npc_status WHERE npc_id = 'MrChapeau';
```

`save_npc` answers `ok`, `unchanged`, or `conflict` (someone saved meanwhile: read again and redo the change). The
third query says what the game made of it, a moment later.

## Changing an NPC's id

What players read is `name`, which can change at any time. The id is another matter: a new one is a new NPC, saved under
the new id while the old one is deleted. Whatever names the old id is edited in the same go, on every server: the
Citizens NPC's command (`sneakynpcs opengui <id> <p>`), a MythicMobs mob or MagicSpell that opens it, and the `at` of
other NPCs' quests. Don't add backwards compatibility for old ids to the plugin or the documents. Players' stock,
reputation and finished quests stay under the old id, so they start over with the NPC.

## The document

Fields marked * are required. An unknown key is a problem that is reported, and otherwise ignored.

```json
{
  "format": 1,
  "name": "Mr. Chapeau",
  "title": "Dragon Coin Merchant",
  "portrait": "mrchapeau",
  "style": "mrchapeau",
  "wallet": ["penny", "silver", "gold"],
  "till": { "currency": "gold", "max": 1000, "restockSeconds": 1800, "restockAmount": 1 },
  "journal": false,
  "rows": [],
  "jobs": [],
  "dialogue": null,
  "note": "for editors; the game ignores it"
}
```

| Field | Meaning |
|---|---|
| `format`* | 1 |
| `name`* | Shown on the window and in the quest log |
| `title` | The line under the name |
| `portrait` | A portrait of the interface font; the default silhouette without it |
| `style`* | Lower case; the art of the tailor's chest menu, `lom:npcs/gui-<style>` |
| `wallet` | 1 to 3 currency units under "Your Wallet"; penny, silver and gold without it |
| `till` | What the NPC can pay out per player; without it, or in anything but coin, the NPC buys nothing |
| `journal` | `false`: the first shop doesn't sell the Questing Journal |
| `buysContraband` | `true`: an underworld NPC. It buys contraband like anything else with its till; without it the NPC refuses contraband, and whatever has some inside. What is contraband is SneakyItems' business (its README, "Contraband") |
| `rows`* | The hub's rows from the top, at most 4 |
| `jobs` | The old ordered quests; the game uses only their ids |
| `dialogue` | The conversation, in the format of [dialogue.md](dialogue.md). The database keeps no order of keys, so the quest log's order is its `questOrder` |

### Rows

Every row has a `type`* and may have `label`, `hint` and `icon` (an item model); without them the type's own are shown.

| `type` | Its own fields |
|---|---|
| `talk` | none; needs `dialogue`; at most one |
| `quests` | none; at most one |
| `shop` | `id`* (unique in the NPC), `offers`* |
| `tailor` | `shirt`*, `pants`*, `both`*: each `{ "title"*, "lore"*: [], "price"*: { "currency", "amount" } }` |
| `bank` | none |
| `external` | exactly one of `spell` and `command` |

### Offers

```json
{
  "id": "shop/item-seeds",
  "item": "item-seeds",
  "price": { "currency": "penny", "amount": 10 },
  "discount": { "percent": 25 },
  "stacks": true,
  "stock": { "max": 50, "restockSeconds": 12000, "restockAmount": 1 },
  "daily": { "max": 5, "of": "eggs" },
  "requirements": [ { "variable": "skillFishing", "min": 3, "hide": true }, { "reputation": 10 } ],
  "availability": { "weekdays": ["monday"], "daysOfMonth": [1], "everyNthDayOfYear": 3, "randomGroup": "hats", "chance": 0.2 },
  "disabled": false,
  "note": ""
}
```

- `id`*: unique in the NPC, never contains a dot, and **never changes**: a player's remaining stock is saved under it.
  Offers from the old files keep the key they had (`rootMenu/options/1/items/item-seeds`, `jar_item-kegSmall`); a new
  one is `<shop id>/<item id>`.
- `item`*: a SneakyItems id. A shop lists an item once.
- `price`: without it, the item's stored value. `discount`: `percent` (1 to 100) or `price` (below the regular one). District Blocks (the `item-block-…` offers of a shop that sells exactly one `item-deed-…`) also cost less for players with the Building perk Bulk Pricing (SneakyLeveling), by themselves; nothing to set here.
- `stacks`: sold by the stack; without it signs, fences, gates and trapdoors are.
- `stock`, like `till`: all of its fields.
- `daily`: at most `max` a day (the Shop Date, a fixed UTC-7) for each account, whichever character buys. It counts
  every offer of the NPC with the same `of` together. `of` is the plural players read ("You've bought your 5 eggs for
  today.") and what is saved, so don't change it during a day. `stock` is each character's own and refills by the clock.
- A key of an offer that is there but null or blank makes the document unreadable: it may have been meant as a
  restriction or a price. To leave something out, leave out its key. The same holds inside a dialogue;
  elsewhere null is the same as no key.
- `requirements`: all must hold. `hide` hides the offer from a player who fails it; without it the offer shows and
  can't be bought. Too little reputation is said on the offer and when it's clicked: what is needed, and what they have.
- `availability`: decided when the NPC loads, by the Shop Date; any one condition is enough. A `randomGroup` shows one
  of its offers a day.
- `disabled`: kept, not shown.

### Jobs

The old ordered quests. The game reads only each job's `id`*, unique in the NPC, for `/sneakynpcs quest` and the
`%sneakynpcs_current_quest_<npc>%` placeholders: a player's finished jobs are saved as `<npc id>-<job id>`, so ids never
change. Nothing opens a job, asks for its items or pays its rewards.

The other keys that the old files had (`dialogue`, `hint`, `completion`, `items`, `rewards`) stay in the document as they
are. The game ignores them, whatever is in them.

## What the game does with a document

- **Can't be read** (anything this format doesn't allow: a required field missing, a value of the wrong type or out of
  range, two offers or two jobs with one id, five rows): the NPC keeps the version it ran before; at startup there is
  none and the NPC doesn't open. `loaded` is false.
- **Names something this server doesn't have** (an item, variable or currency): only that offer is left out. The rest
  of the NPC works, so an offer can be published to Live before the plugin that brings its item. The same goes for an
  offer without a `price` whose item has no stored value, one whose discount isn't below the regular price, a tailor row
  in an unknown currency and a dialogue's payment in one.
- **Is only reported:** an unknown key, an unknown spell (the button looks it up on each click), an unknown portrait
  (the default shows), an unknown item in a dialogue, and what is unwise in one, like a link to a missing node.
- All of these are in `npc_status` and in the console.

The game reads one NPC when it is saved, and all of them at startup, when it reconnects to the database, when items or
spells were reloaded, and on `/sneakynpcs reload`. An open window goes on with the NPC as it was.

## What a server offers to editors

`sneakynpcs.catalogue`, one row per main server. It is compared after the first load, after items or spells
were reloaded and on `/sneakynpcs reload`, and rewritten when it differs:

```json
{
  "items": {
    "item-seeds": { "name": "Seeds", "maxStack": 64, "value": { "currency": "penny", "amount": 1 } },
    "sneakymon/rarlbelar": { "name": "Sneakymon: Rarlbelar", "maxStack": 1 }
  },
  "currencies": [ { "id": "coin", "units": ["penny", "silver", "gold"] } ],
  "shopCurrencies": ["penny", "silver", "gold", "dragoncoins", "holywrit"],
  "portraits": ["carl", "jimmy"],
  "variables": ["skillFishing"]
}
```

`value` is left out for an item without a stored value, and `name` is plain text.
