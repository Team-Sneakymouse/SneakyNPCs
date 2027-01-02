package com.danidipp.sneakynpcs.money

import com.danidipp.sneakynpcs.InventoryAuditItems
import com.danidipp.sneakynpcs.SneakyNPCs
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/** Cash items that quests and dialogue hand out and take, through the economy, with one log line and message for each. */
object QuestCash {
    /**
     * Issues [amount] of cash item [item] from `world/sneakynpcs:quest` and hands it over (what doesn't fit drops at the
     * player's feet). Returns the stacks given, for the transaction log; on a refusal the player is told, the server log
     * says who and how much, and nothing is given.
     */
    fun give(plugin: SneakyNPCs, player: Player, item: String, amount: Int, source: String): List<ItemStack> =
        issue(plugin, player, item, amount, source)?.let { Pockets.give(player, it) } ?: emptyList()

    /** The first half of [give]: the economy issues the cash, and [Pockets.give] still has to hand it over. Null on a refusal. */
    fun issue(plugin: SneakyNPCs, player: Player, item: String, amount: Int, source: String): Map<String, Int>? {
        return when (val answer = plugin.money.questCash(player.uniqueId, mapOf(item to amount))) {
            is NpcMoney.Answer.Done -> answer.items
            else -> {
                val message = NpcMoney.message(answer)
                plugin.logger.severe("$source: ${amount}x $item for ${player.name} was not handed over: $message")
                player.sendMessage(plugin.prefix.append(Component.text("Your ${amount}x $item was not handed over: $message", NamedTextColor.RED)))
                null
            }
        }
    }

    /**
     * Takes these carried cash items into `world/sneakynpcs:quest-cost`. True when taken (and written to the
     * transaction log); otherwise the player is told why and nothing is taken.
     */
    fun take(plugin: SneakyNPCs, player: Player, items: Map<String, Int>, source: String): Boolean {
        val message = takeOrWhy(plugin, player, items) ?: return true
        plugin.logger.warning("$source: taking $items from ${player.name} failed: $message")
        player.sendMessage(plugin.prefix.append(Component.text(message, NamedTextColor.RED)))
        // a cost that only carried cash pays: say where the bank could cover it
        plugin.money.carriedShortHint(player.uniqueId, items)?.let { player.sendMessage(plugin.prefix.append(it.color(NamedTextColor.RED))) }
        return false
    }

    /**
     * Takes exactly these carried cash items into `world/sneakynpcs:quest-cost`: null when taken (and written to the
     * transaction log), otherwise why not, with nothing taken and no one told.
     */
    fun takeOrWhy(plugin: SneakyNPCs, player: Player, items: Map<String, Int>): String? {
        NpcMoney.message(plugin.money.questCost(player.uniqueId, items))?.let { return it }
        val removed = items.flatMap { (id, n) ->
            val template = com.sneakyitems.util.magicitems.MagicItems.getMagicItemFromString(id)?.createFor(player, 1) ?: return@flatMap emptyList()
            InventoryAuditItems.split(template, n.toLong())
        }
        plugin.inventoryTransactionLogger.log(player = player, removedItems = removed)
        return null
    }
}
