package com.danidipp.sneakynpcs.menus

import com.danidipp.sneakynpcs.InventoryAuditItems
import com.danidipp.sneakynpcs.NPCGui
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.Variables
import com.danidipp.sneakynpcs.money.MoneyVariables
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.Pockets
import com.danidipp.sneakynpcs.money.QuestCash
import com.sneakyitems.util.magicitems.MagicItem
import me.clip.placeholderapi.PlaceholderAPI
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

data class NPCQuest(
    val quest: String,
    val dialogue: String,
    val hint: NPCQuestHint?,
    val completion: NPCQuestHint?,
    val items: List<NPCQuestItem>,
    val rewards: List<NPCQuestReward>
)
data class NPCQuestHint(
    val title: String,
    val body: List<String>
)
data class NPCQuestItem(
    val magicItem: MagicItem,
    val amount: Int
)
private data class TalliedQuestItem(
    val magicItem: MagicItem,
    val magicItemId: String,
    val amount: Int,
)
sealed interface NPCQuestReward
data class NPCQuestItemReward(
    val magicItem: MagicItem,
    val amount: Int,
) : NPCQuestReward
data class NPCQuestVariableReward(
    val variableName: String,
    val operation: NPCQuestVariableOperation,
    val amount: Double,
) : NPCQuestReward
/** [amount] of unit [unit] (`gold`, `dragoncoins`) paid through the economy: a typed money reward. */
data class NPCQuestMoneyReward(
    val unit: String,
    val amount: Long,
) : NPCQuestReward
data class NPCQuestReputationReward(
    val amount: Double,
) : NPCQuestReward
data class NPCQuestCommandReward(
    val command: String,
    val asConsole: Boolean,
) : NPCQuestReward
/**
 * A reward line from the NPC file that moved old money ([line]): an `ms` command, or a money variable the economy can't
 * pay as written. It runs as [reward] (the economy payment it maps to), or not at all when that is null; [how] says
 * which, for the load warning.
 */
data class NPCQuestMappedReward(
    val line: String,
    val how: String,
    val reward: NPCQuestReward?,
) : NPCQuestReward
enum class NPCQuestVariableOperation {
    SET,
    ADD,
    SUBTRACT,
}

internal fun applyQuestVariableOperation(
    current: Double,
    operation: NPCQuestVariableOperation,
    amount: Double,
): Double = when (operation) {
    NPCQuestVariableOperation.SET -> amount
    NPCQuestVariableOperation.ADD -> current + amount
    NPCQuestVariableOperation.SUBTRACT -> current - amount
}

internal val questItemDisplaySlots = (4..8) + (13..17)
internal val questConfirmButtonSlots = (23..25)

class QuestMenu(val quests: List<NPCQuest>) : NPCMenu(MenuType.QUEST) {
    val plugin = SneakyNPCs.getInstance()
    private val miniMessage = MiniMessage.miniMessage()
    private val magicItemKey = NamespacedKey("magicspells", "magicitem")
    private val placeholderPattern = Regex("%[^\\s]+%")

    override fun open(gui: NPCGui, player: Player, playerData: PlayerData?) {
        val resolvedData = playerData ?: plugin.persistenceManager.dataCache[player.uniqueId]
        if (resolvedData == null) {
            plugin.logger.warning("No player data found for ${player.name} (${player.uniqueId}) when opening quest menu")
            player.sendMessage(plugin.prefix.append(Component.text("Failed to fetch your data. Please tell Dani.", NamedTextColor.RED)))
            return
        }

        val inv = gui.inventory
        val npc = gui.npc
        val hideTooltip = shouldHideTooltip(player)

        val completedQuests = resolvedData.getCompletedQuests(npc.id)
        val currentQuest = quests.firstOrNull{ !completedQuests.contains(it.quest) }
        if (currentQuest == null) {
            plugin.logger.severe("Failed to find active quest")
            return
        }

        inv.clear()
        val isCompletable = questCompletable(player, currentQuest)
        inv.setItem(0, makeItem(npc.guiModelKey, "alt", hideTooltip))
        inv.setItem(27, makeItem(npc.questModelKey, currentQuest.dialogue, hideTooltip))
        inv.setItem(1, makeItem("lom:npcs/questbox", if (isCompletable) "complete" else "incomplete", hideTooltip))
        val tooltip = if (isCompletable && currentQuest.completion != null) currentQuest.completion else currentQuest.hint
        tooltip?.let {
            val item = buildTooltipItem(player, it)
            for (slot in questConfirmButtonSlots)
                inv.setItem(slot, item.clone())
        }

        for ((item, slot) in currentQuest.items.zip(questItemDisplaySlots)) {
            inv.setItem(slot, item.magicItem.itemStack.clone().apply { amount = item.amount })
        }

    }

    override fun onClick(gui: NPCGui, event: InventoryClickEvent) {
        val playerData = plugin.persistenceManager.dataCache[event.whoClicked.uniqueId]
        if (playerData == null) {
            plugin.logger.warning("No player data found for ${event.whoClicked.name} (${event.whoClicked.uniqueId}) when clicking GUI page ${this.javaClass.simpleName}")
            event.whoClicked.sendMessage(plugin.prefix.append(Component.text("Failed to fetch your data. Please tell Dani.", NamedTextColor.RED)))
            return
        }

        val completedQuests = playerData.getCompletedQuests(gui.npc.id)
        val currentQuest = quests.firstOrNull{ !completedQuests.contains(it.quest) }
        if (currentQuest == null) {
            plugin.logger.severe("Failed to find active quest")
            return
        }

        val player = event.whoClicked as? Player ?: run {
            event.whoClicked.sendMessage(plugin.prefix.append(Component.text("Must be a player to click", NamedTextColor.RED)))
            return
        }

        if (event.slot in questConfirmButtonSlots) {
            if (!questCompletable(player, currentQuest, reportMissingItems = player.hasPermission("dipp.debug"))) return
            completeQuest(player, playerData, gui.npc.id, currentQuest)
            gui.close()
        }
    }

    private fun buildTooltipItem(player: Player, tooltip: NPCQuestHint) = makeItem("lom:invisible").apply {
        editMeta { meta ->
            meta.displayName(formatTooltipText(player, tooltip.title))
            meta.lore(tooltip.body.map { formatTooltipText(player, it) })
        }
    }

    private fun formatTooltipText(player: Player, input: String): Component {
        return miniMessage.deserialize(parsePlaceholders(player, input))
            .colorIfAbsent(NamedTextColor.WHITE)
            .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)
    }

    private fun parsePlaceholders(player: Player, input: String): String {
        return if (plugin.server.pluginManager.isPluginEnabled("PlaceholderAPI")) {
            PlaceholderAPI.setPlaceholders(player, input)
        } else {
            input
        }
    }

    fun questCompletable(player: Player, quest: NPCQuest, reportMissingItems: Boolean = false): Boolean {
        if (plugin.questDebugService.isEnabled(player)) return true

        if (quest.items.isEmpty()) {
            player.sendMessage("Quest has no items - uncompletable")
            return false // End of quest chain
        }
        val questItems = tallyQuestItems(quest) ?: return false
        val missingItems = mutableListOf<Component>()

        for (questItem in questItems) {
            // cash counts where the economy takes it from, so the hand-in isn't offered and then refused
            val ownedAmount = if (plugin.money.isCash(questItem.magicItemId)) Pockets.count(player, questItem.magicItemId)
            else player.inventory.sumOf { stack -> if (magicItemId(stack) == questItem.magicItemId) stack?.amount ?: 0 else 0 }
            if (ownedAmount < questItem.amount) {
                val itemName = questItem.magicItem.itemStack.displayName()
                val plainItemName = PlainTextComponentSerializer.plainText().serialize(itemName)
                plugin.logger.warning("Player ${player.name} doesn't have enough ${plainItemName}: $ownedAmount/${questItem.amount}")
                if (!reportMissingItems) return false
                missingItems += Component.text("${questItem.amount - ownedAmount}x ")
                    .append(itemName)
                    .append(Component.text(" ($ownedAmount/${questItem.amount})"))
            }
        }
        if (missingItems.isNotEmpty()) {
            var message = Component.text("Missing quest items: ", NamedTextColor.RED)
            for ((index, item) in missingItems.withIndex()) {
                if (index > 0) message = message.append(Component.text(", "))
                message = message.append(item)
            }
            player.sendMessage(plugin.prefix.append(message))
            return false
        }
        return true
    }

    // Pre-check: quest is current quest, quest is completable
    private fun completeQuest(player: Player, playerData: PlayerData, npcId: String, quest: NPCQuest) {
        val missingRewardVariable = quest.rewards
            .filterIsInstance<NPCQuestVariableReward>()
            .firstOrNull { !MoneyVariables.isMoney(it.variableName) && !Variables.defined(it.variableName) }
        if (missingRewardVariable != null) {
            plugin.logger.warning(
                "Failed to complete quest '${quest.quest}' for player '${player.name}': " +
                    "reward variable '${missingRewardVariable.variableName}' is not configured"
            )
            player.sendMessage(plugin.prefix.append(Component.text("Quest rewards are not configured correctly. Please tell Dani.", NamedTextColor.RED)))
            return
        }

        val questDebugEnabled = plugin.questDebugService.isEnabled(player)
        val questItems = if (questDebugEnabled) {
            emptyList()
        } else {
            tallyQuestItems(quest) ?: return
        }

        // Coins, notes and gold bars among the Quest Items go to the economy first (world/sneakynpcs:quest-cost); if it
        // refuses, nothing is taken and the quest stays open.
        val cashItems = questItems.filter { plugin.money.isCash(it.magicItemId) }
        if (cashItems.isNotEmpty() &&
            !QuestCash.take(plugin, player, cashItems.associate { it.magicItemId to it.amount }, "Quest '${quest.quest}'")
        ) return

        // Remove the other Quest Items from the player's inventory
        for (questItem in questItems - cashItems.toSet()) {
            var remaining = questItem.amount
            val inv = player.inventory

            for (slot in 0 until inv.size) {
                if (remaining <= 0) break
                val stack = inv.getItem(slot) ?: continue
                if (magicItemId(stack) != questItem.magicItemId) continue

                val take = minOf(stack.amount, remaining)
                if (stack.amount > take) {
                    val newStack = stack.clone()
                    newStack.amount = stack.amount - take
                    inv.setItem(slot, newStack)
                } else {
                    inv.setItem(slot, null)
                }
                remaining -= take
            }
        }

        applyQuestRewards(player, playerData, quest.rewards, npcId)

        plugin.inventoryTransactionLogger.log(
            player = player,
            removedItems = questItems.flatMap { questItem ->
                InventoryAuditItems.split(questItem.magicItem.itemStack, questItem.amount.toLong())
            },
            addedItems = quest.rewards.filterIsInstance<NPCQuestItemReward>().flatMap { reward ->
                InventoryAuditItems.split(reward.magicItem.itemStack, reward.amount.toLong())
            },
        )

        playerData.completeQuest(quest.quest)
        executeQuestCompleteSpell(player)
        player.sendMessage(plugin.prefix.append(Component.text("Quest completed!", NamedTextColor.GREEN)))
    }

    private fun executeQuestCompleteSpell(player: Player) {
        val command = "ms cast as ${player.name} questcomplete"
        val dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)
        if (!dispatched) {
            plugin.logger.warning(
                "Failed to dispatch quest completion command '$command' for player '${player.name}'"
            )
        }
    }

    private fun applyQuestRewards(player: Player, playerData: PlayerData, rewards: List<NPCQuestReward>, npcId: String) {
        for (reward in rewards.map { if (it is NPCQuestMappedReward) it.reward else it }.filterNotNull()) {
            when (reward) {
                is NPCQuestItemReward -> deliverItemReward(player, reward)
                is NPCQuestReputationReward -> playerData.addReputation(npcId, reward.amount)
                is NPCQuestVariableReward -> applyVariableReward(player, reward)
                is NPCQuestCommandReward -> executeCommandReward(player, reward)
                is NPCQuestMappedReward -> Unit
                is NPCQuestMoneyReward -> payMoneyReward(player, reward.unit, reward.amount)
            }
        }
    }

    private fun executeCommandReward(player: Player, reward: NPCQuestCommandReward) {
        val placeholderApiEnabled = plugin.server.pluginManager.isPluginEnabled("PlaceholderAPI")
        val command = if (placeholderApiEnabled) {
            PlaceholderAPI.setPlaceholders(player, reward.command)
        } else {
            if (placeholderPattern.containsMatchIn(reward.command)) {
                plugin.logger.warning(
                    "PlaceholderAPI is unavailable while executing quest reward command '${reward.command}' " +
                        "for player '${player.name}'"
                )
                player.sendMessage(
                    plugin.prefix.append(
                        Component.text(
                            "Quest reward command placeholders could not be parsed because PlaceholderAPI is unavailable. Please tell Dani.",
                            NamedTextColor.RED,
                        )
                    )
                )
            }
            reward.command
        }

        val sender: CommandSender = if (reward.asConsole) Bukkit.getConsoleSender() else player
        val senderLabel = if (reward.asConsole) "console" else "player"
        val dispatched = Bukkit.dispatchCommand(sender, command)
        if (!dispatched) {
            plugin.logger.warning(
                "Failed to dispatch quest reward command '$command' as $senderLabel for player '${player.name}'"
            )
            player.sendMessage(
                plugin.prefix.append(
                    Component.text("Failed to run a quest reward command. Please tell Dani.", NamedTextColor.RED)
                )
            )
        }
    }

    private fun payMoneyReward(player: Player, unit: String, amount: Long) {
        NpcMoney.message(plugin.money.questReward(player.uniqueId, unit, amount))?.let { message ->
            plugin.logger.severe("Quest reward $amount $unit for ${player.name} was not paid: $message")
            player.sendMessage(plugin.prefix.append(Component.text("Your $amount $unit reward was not paid: $message", NamedTextColor.RED)))
        }
    }

    private fun applyVariableReward(player: Player, reward: NPCQuestVariableReward) {
        // An old money variable (NPC files on the server may still name one) is paid through the economy.
        plugin.money.questVariableReward(player.uniqueId, reward.variableName, reward.amount.toLong())?.let { answer ->
            NpcMoney.message(answer)?.let { message ->
                plugin.logger.severe("Quest reward ${reward.amount} ${reward.variableName} for ${player.name} was not paid: $message")
                player.sendMessage(plugin.prefix.append(Component.text("Your ${reward.variableName} reward was not paid: $message", NamedTextColor.RED)))
            }
            return
        }
        val current = Variables.getNumber(player, reward.variableName)
        val next = applyQuestVariableOperation(current, reward.operation, reward.amount)
        Variables.setNumber(player, reward.variableName, next)
    }

    private fun deliverItemReward(player: Player, reward: NPCQuestItemReward) {
        // A coin, note or gold bar is still handed over as the item, made by the economy from world/sneakynpcs:quest.
        val id = magicItemId(reward.magicItem.itemStack)
        if (id != null && plugin.money.isCash(id)) {
            QuestCash.give(plugin, player, id, reward.amount, "Quest reward")
            return
        }
        val item = reward.magicItem.createFor(player, reward.amount)
        for (stack in splitRewardItem(item, reward.amount)) {
            val leftovers = player.inventory.addItem(stack)
            for (leftover in leftovers.values) {
                player.world.dropItemNaturally(player.location, leftover)
            }
        }
    }

    private fun splitRewardItem(template: ItemStack, amount: Int): List<ItemStack> {
        if (amount <= 0 || template.type.isAir) return emptyList()
        val maxStackSize = template.maxStackSize.coerceAtLeast(1)
        val stacks = mutableListOf<ItemStack>()
        var remaining = amount
        while (remaining > 0) {
            val stackAmount = minOf(maxStackSize, remaining)
            stacks += template.clone().apply { this.amount = stackAmount }
            remaining -= stackAmount
        }
        return stacks
    }

    private fun tallyQuestItems(quest: NPCQuest): List<TalliedQuestItem>? {
        val questItemsByMagicItemId = linkedMapOf<String, TalliedQuestItem>()
        for (item in quest.items) {
            val magicItemId = magicItemId(item.magicItem.itemStack) ?: run {
                plugin.logger.warning(
                    "Quest '${quest.quest}' requires a MagicItem whose template lacks " +
                        "'magicspells:magicitem' persistent data"
                )
                return null
            }
            val current = questItemsByMagicItemId[magicItemId]
            questItemsByMagicItemId[magicItemId] = if (current == null) {
                TalliedQuestItem(item.magicItem, magicItemId, item.amount)
            } else {
                current.copy(amount = current.amount + item.amount)
            }
        }
        return questItemsByMagicItemId.values.toList()
    }

    private fun magicItemId(stack: ItemStack?): String? {
        return stack?.itemMeta
            ?.persistentDataContainer
            ?.get(magicItemKey, PersistentDataType.STRING)
            ?.takeIf { it.isNotBlank() }
    }

}
