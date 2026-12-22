@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.shop.GiftTag
import com.danidipp.sneakynpcs.shop.GiftWrap
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import com.sneakyutils.util.PlayerUtil
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.Inventory
import java.time.Duration

/** The shop's "Are you sure you want to...?" pop-up (Rob, 2026-12-22). Cancel and Escape run [no]. */
internal object Npc3Confirm {
    /** Long enough to read and type, not long enough to shop from anywhere later. */
    private val LIFETIME: Duration = Duration.ofMinutes(3)

    fun ask(player: Player, question: String, details: List<String>, yes: String, no: (Player) -> Unit, done: (Player) -> Unit) = show(
        player, "Are you sure?", listOf(question), details, emptyList(),
        button(yes, NamedTextColor.GREEN) { who, _ -> done(who) }, button("Cancel") { who, _ -> no(who) },
    )

    /** A pop-up of [text], greyer [details], [inputs] and two buttons; Escape presses [no]. */
    fun show(player: Player, title: String, text: List<String>, details: List<String>, inputs: List<DialogInput>, yes: ActionButton, no: ActionButton) {
        val body = text.map { DialogBody.plainMessage(Component.text(it)) } + details.map { DialogBody.plainMessage(Component.text(it, NamedTextColor.GRAY)) }
        player.showDialog(Dialog.create { factory ->
            val entry: DialogRegistryEntry.Builder = factory.empty()
            entry.base(DialogBase.builder(Component.text(title, NamedTextColor.GOLD)).canCloseWithEscape(true).body(body).inputs(inputs).build())
                .type(DialogType.confirmation(yes, no))
        })
    }

    /** [click] gets the player and a way to read the typed fields. */
    fun button(label: String, colour: NamedTextColor = NamedTextColor.WHITE, click: (Player, (String) -> String) -> Unit): ActionButton =
        ActionButton.create(Component.text(label, colour), null, 150, DialogAction.customClick({ response, audience ->
            val who = audience as? Player ?: return@customClick
            if (who.isOnline && !who.isDead) click(who) { response.getText(it).orEmpty().trim() }
        }, ClickCallback.Options.builder().uses(1).lifetime(LIFETIME).build()))
}

/**
 * Buying a Dragon Coin item as a gift (Rob, 2026-12-22): pick a wrapping paper, write the tag, say yes. [item] and
 * [price] are the words for them; [buy] gets the finished tag, [back] returns to the shop when they change their mind.
 */
internal class Npc3Gift(
    private val plugin: SneakyNPCs,
    private val wrap: GiftWrap,
    private val item: String,
    private val price: String,
    private val back: (Player) -> Unit,
    private val buy: (Player, GiftTag) -> Unit,
) : DisplayOnlyInventoryHolder {
    private val papers = wrap.papers().take(54)
    private var picked = false
    private val view: Inventory = Bukkit.createInventory(this, ((papers.size - 1).coerceAtLeast(0) / 9 + 1) * 9, Component.text("Pick a wrapping paper"))

    override fun getInventory() = view

    fun open(player: Player) {
        papers.forEachIndexed { slot, paper ->
            view.setItem(slot, wrap.paperIcon(paper)?.apply {
                lore(listOf(Component.text("Wrap it in this", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)))
            })
        }
        player.openInventory(view)
    }

    private fun pick(player: Player, slot: Int) {
        val paper = papers.getOrNull(slot) ?: return
        if (picked) return
        picked = true
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        Bukkit.getScheduler().runTask(plugin, Runnable {
            player.closeInventory()
            tag(player, GiftTag(paper, "", PlayerUtil.getCharacterName(player)))
        })
    }

    private fun tag(player: Player, tag: GiftTag): Unit = Npc3Confirm.show(
        player, "Gift tag", listOf("Who is it for, and who is it from?"),
        listOf("It's only what the tag says: whoever unwraps it gets what's inside."),
        listOf(field(TO, "To", tag.to), field(FROM, "From", tag.from)),
        Npc3Confirm.button("Next", NamedTextColor.GREEN) { who, typed -> confirm(who, tag.copy(to = typed(TO), from = typed(FROM))) },
        Npc3Confirm.button("Cancel") { who, _ -> back(who) },
    )

    private fun field(id: String, label: String, value: String) =
        DialogInput.text(id, Component.text(label)).initial(value.take(MAX_NAME)).maxLength(MAX_NAME).build()

    private fun confirm(player: Player, tag: GiftTag): Unit = Npc3Confirm.ask(
        player, "Are you sure you want to buy the $item as a present for $price?",
        listOf(
            "Paper: ${wrap.paperName(tag.paper) ?: tag.paper}",
            "To: ${tag.to.ifEmpty { "anyone" }}   From: ${tag.from.ifEmpty { "nobody in particular" }}",
            "It isn't unlocked for you. It's unlocked for whoever unwraps it, unless they already have it.",
        ),
        "Buy the present", { tag(it, tag) }, { buy(it, tag) },
    )

    companion object Listener : org.bukkit.event.Listener {
        private const val TO = "to"
        private const val FROM = "from"
        /** SneakyChristmas' longest gift tag name. */
        private const val MAX_NAME = 32

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val gift = event.view.topInventory.holder as? Npc3Gift ?: return
            event.isCancelled = true
            if (event.clickedInventory === event.view.topInventory) gift.pick(event.whoClicked as? Player ?: return, event.slot)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            if (event.view.topInventory.holder is Npc3Gift) event.isCancelled = true
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val gift = event.inventory.holder as? Npc3Gift ?: return
            val player = event.player as? Player ?: return
            if (gift.picked) return
            Bukkit.getScheduler().runTask(gift.plugin, Runnable {
                if (player.isOnline && !player.isDead && player.openInventory.topInventory.type == InventoryType.CRAFTING) gift.back(player)
            })
        }
    }
}
