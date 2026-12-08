package com.danidipp.sneakynpcs.menus

import com.danidipp.sneakynpcs.NPCGui
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.ShopPrice
import me.clip.placeholderapi.PlaceholderAPI
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.permissions.PermissionAttachment

data class TailorButtonConfig(
    val title: String,
    val lore: List<String>,
    val price: ShopPrice,
)

internal fun buildTailorCommand(slot: Int): String? = when (slot) {
    14 -> "sneakymannequins:mannequin item shirt"
    15 -> "sneakymannequins:mannequin item pants"
    16 -> "sneakymannequins:mannequin item shirt pants"
    else -> null
}

internal fun requiredTailorPermissions(): Set<String> = setOf(
    "sneakymannequins.command.mannequin",
    "sneakymannequins.command.item",
)

class TailorMenu(
    private val shirt: TailorButtonConfig,
    private val pants: TailorButtonConfig,
    private val both: TailorButtonConfig,
) : NPCMenu(MenuType.TAILOR) {
    private val miniMessage = MiniMessage.miniMessage()

    override fun open(gui: NPCGui, player: Player, playerData: PlayerData?) {
        val inv = gui.inventory
        val npc = gui.npc
        val hideTooltip = shouldHideTooltip(player)
        inv.clear()
        PlaceholderAPI.setPlaceholders(player, "%sneakymannequins_skin_session_uid%")
        inv.setItem(0, makeItem(npc.guiModelKey, "alt", hideTooltip))
        inv.setItem(1, makeItem(npc.guiModelKey, "tailor", hideTooltip))
        inv.setItem(14, buildButtonItem(shirt))
        inv.setItem(15, buildButtonItem(pants))
        inv.setItem(16, buildButtonItem(both))
    }

    override fun onClick(gui: NPCGui, event: InventoryClickEvent) {
        val player = event.whoClicked as? Player ?: return
        val command = buildTailorCommand(event.slot) ?: return
        val buttonConfig = getButtonConfig(event.slot) ?: return
        val skinUid = PlaceholderAPI.setPlaceholders(player, "%sneakymannequins_skin_session_uid%")
        if (skinUid.isEmpty()) {
            player.sendMessage(Component.text("Current skin is unsupported. Please apply a skin at the mannequin.", NamedTextColor.RED))
            return
        }
        if (!gui.plugin.server.pluginManager.isPluginEnabled("SneakyMannequins")) {
            player.sendMessage(gui.plugin.prefix.append(
                Component.text("SneakyMannequins not available. Please tell Dani.", NamedTextColor.RED)
            ))
            return
        }

        val answer = gui.plugin.shopTransactionService.charge(player, buttonConfig.price)
        NpcMoney.message(answer)?.let { message ->
            player.sendMessage(Component.text(message, NamedTextColor.RED))
            return
        }
        val paid = (answer as? NpcMoney.Answer.Done)?.paid
        paid?.let { player.sendMessage(Component.text("You paid ${it.taken().longForm()}.", NamedTextColor.YELLOW)) }
        // what was paid comes back if the tailor can't be opened
        val refund = { why: String ->
            val entry = paid?.entry()?.orElse(null)
            if (entry != null) {
                gui.plugin.money.refund(entry, NpcMoney.DELIVERY_FAILED).whenComplete { posted, error ->
                    if (error == null && posted.ok()) {
                        if (player.isOnline) player.sendMessage(Component.text("You got your ${paid.taken().longForm()} back.", NamedTextColor.YELLOW))
                    } else {
                        gui.plugin.logger.severe("Refunding ${paid.taken()} to ${player.name} for the tailor ($why) failed: ${error ?: posted}")
                    }
                }
            }
        }

        gui.closeAllLevels()
        gui.plugin.server.scheduler.runTaskLater(gui.plugin, Runnable {
            if (!player.isOnline) {
                gui.plugin.logger.warning("Player '${player.name}' went offline before tailor command '$command' could be dispatched")
                refund("went offline")
                return@Runnable
            }

            val missingPermissions = requiredTailorPermissions().filterNot(player::hasPermission)
            val attachment = createTemporaryAttachment(gui, player, missingPermissions)
            try {
                val dispatched = Bukkit.dispatchCommand(player, command)
                if (dispatched) return@Runnable

                gui.plugin.logger.warning("Failed to dispatch tailor command '$command' for player '${player.name}'")
                refund("dispatch failed")
                player.sendMessage(
                    gui.plugin.prefix.append(
                        Component.text("Failed to open tailor menu. Please tell Dani.", NamedTextColor.RED)
                    )
                )
            } finally {
                attachment?.remove()
            }
        }, 1L)
    }

    private fun buildButtonItem(buttonConfig: TailorButtonConfig) = makeItem("lom:invisible").apply {
        editMeta { meta ->
            meta.displayName(formatTooltipText(buttonConfig.title))
            meta.lore(buttonConfig.lore.map(::formatTooltipText))
        }
    }

    private fun formatTooltipText(input: String): Component {
        return Component.empty()
            .decoration(TextDecoration.ITALIC, false)
            .append(miniMessage.deserialize(input))
    }

    private fun getButtonConfig(slot: Int): TailorButtonConfig? = when (slot) {
        14 -> shirt
        15 -> pants
        16 -> both
        else -> null
    }

    private fun createTemporaryAttachment(
        gui: NPCGui,
        player: Player,
        missingPermissions: List<String>,
    ): PermissionAttachment? {
        if (missingPermissions.isEmpty()) return null
        val attachment = player.addAttachment(gui.plugin)
        for (permission in missingPermissions) {
            attachment.setPermission(permission, true)
        }
        return attachment
    }
}
