@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.shop.GiftTag
import com.danidipp.sneakynpcs.shop.GiftWrap
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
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
import org.bukkit.inventory.ItemStack
import java.time.Duration

/**
 * What [DragonCoinFlow] shows [player]: its pop-ups with a picture of the item or the present, and the paper picker.
 * [price] in words. Every way out of a pop-up (Escape is Cancel) comes back to the flow.
 */
internal class DragonCoinScreens(
    private val plugin: SneakyNPCs,
    private val player: Player,
    private val wrap: GiftWrap,
    private val item: ItemStack,
    private val name: String,
    private val price: String,
    private val steps: Outcome,
) : DragonCoinFlow.Ui {
    /** Where the flow ends: in the shop's hands. */
    interface Outcome {
        fun buyMine()
        fun buyGift(tag: GiftTag)
        fun openItems()
        fun shop()
    }

    override fun question(owned: Boolean, mine: () -> Unit, gift: () -> Unit, cancel: () -> Unit) = show(
        "Dragon Coin shop",
        listOf(picture(item, listOf(name, price)), text(
            if (owned) "You already have this one. Do you want your copy, or to buy another as a gift for others?"
            else "Are you buying this for yourself or as a gift for others?")),
        listOf(button(if (owned) "Get my copy" else "For myself", NamedTextColor.GREEN) { mine() }, button("As a gift", NamedTextColor.LIGHT_PURPLE) { gift() }), cancel,
    )

    override fun papers(papers: List<String>, pick: (String) -> Unit, back: () -> Unit) = Npc3Papers(plugin, wrap, papers, pick, back).open(player)

    override fun tag(tag: GiftTag, next: (GiftTag) -> Unit, back: (GiftTag) -> Unit, cancel: () -> Unit) {
        fun typed(read: (String) -> String) = tag.copy(to = read(TO), from = read(FROM))
        show(
            "Gift tag",
            listOf(present(tag, listOf("${paperName(tag)} paper")), text("Who is it for, and who is it from?"),
                hint("It's only what the tag says: whoever unwraps it gets what's inside.")),
            listOf(button("Next", NamedTextColor.GREEN) { next(typed(it)) }, button("Back") { back(typed(it)) }), cancel,
            listOf(field(TO, "To", tag.to), field(FROM, "From", tag.from)),
        )
    }

    override fun confirmMine(yes: () -> Unit, back: (() -> Unit)?, cancel: () -> Unit) = show(
        SURE,
        listOf(picture(item, listOf(name)), text("Are you sure you want to buy this for $price?"),
            hint("It's unlocked for your account for good, and you get one copy. Lend it or give it away: you can always call it back.")),
        listOfNotNull(button("Buy it", NamedTextColor.GREEN) { yes() }, back?.let { button("Back") { _ -> it() } }), cancel,
    )

    override fun confirmGift(tag: GiftTag, yes: () -> Unit, back: () -> Unit, cancel: () -> Unit) = show(
        SURE,
        listOf(
            present(tag, listOf("$name, in ${paperName(tag)} paper", "To: ${tag.to.ifEmpty { "anyone" }}", "From: ${tag.from.ifEmpty { "nobody in particular" }}")),
            text("Are you sure you want to buy this for $price?"),
            hint("It isn't unlocked for you. It's unlocked for whoever unwraps it, unless they already have it."),
        ),
        listOf(button("Buy the present", NamedTextColor.GREEN) { yes() }, button("Back") { back() }), cancel,
    )

    override fun buyMine() = steps.buyMine()
    override fun buyGift(tag: GiftTag) = steps.buyGift(tag)
    override fun openItems() = steps.openItems()
    override fun shop() = steps.shop()

    // ---- the pop-up ----

    private fun show(title: String, body: List<DialogBody>, buttons: List<ActionButton>, cancel: () -> Unit, inputs: List<DialogInput> = emptyList()) =
        player.showDialog(Dialog.create { factory ->
            factory.empty()
                .base(DialogBase.builder(Component.text(title, NamedTextColor.GOLD)).canCloseWithEscape(true).body(body).inputs(inputs).build())
                .type(DialogType.multiAction(buttons, button("Cancel") { cancel() }, 2))
        })

    /** [click] gets a way to read the typed fields. */
    private fun button(label: String, colour: NamedTextColor = NamedTextColor.WHITE, click: ((String) -> String) -> Unit): ActionButton =
        ActionButton.create(Component.text(label, colour), null, 150, DialogAction.customClick({ response, audience ->
            // the same visit only: after a new login this shop is gone
            if (audience === player && player.isOnline && !player.isDead) click { response.getText(it).orEmpty().trim() }
        }, ClickCallback.Options.builder().uses(1).lifetime(LIFETIME).build()))

    private fun text(words: String) = DialogBody.plainMessage(Component.text(words))

    private fun hint(words: String) = DialogBody.plainMessage(Component.text(words, NamedTextColor.GRAY))

    private fun picture(stack: ItemStack, lines: List<String>): DialogBody = DialogBody.item(pictureOf(stack))
        .description(DialogBody.plainMessage(Component.join(JoinConfiguration.newlines(),
            lines.mapIndexed { i, line -> Component.text(line, if (i == 0) NamedTextColor.GOLD else NamedTextColor.WHITE) }), 180))
        .showDecorations(false).build()

    /** The present as it will look, or only the words when it has no picture. */
    private fun present(tag: GiftTag, lines: List<String>): DialogBody =
        wrap.paperIcon(tag.paper)?.let { picture(it.clone().apply { lore(null) }, lines) } ?: text(lines.joinToString("\n"))

    private fun paperName(tag: GiftTag) = wrap.paperName(tag.paper) ?: tag.paper

    private fun field(id: String, label: String, value: String) =
        DialogInput.text(id, Component.text(label)).initial(value.take(MAX_NAME)).maxLength(MAX_NAME).build()

    companion object {
        private const val SURE = "Are you sure?"
        private const val TO = "to"
        private const val FROM = "from"
        /** SneakyChristmas' longest gift tag name. */
        private const val MAX_NAME = 32
        /** Long enough to read and type, not long enough to shop from anywhere later. */
        private val LIFETIME: Duration = Duration.ofMinutes(3)

        /** How [stack] looks and nothing else: without the data that makes it a present or a Dragon Coin item. */
        fun pictureOf(stack: ItemStack): ItemStack = stack.clone().apply {
            amount = 1
            editPersistentDataContainer { pdc -> pdc.keys.toList().forEach(pdc::remove) }
        }
    }
}

/** The wrapping papers, ten to a page by picture and name (tools/npc3_art.py `pick_list`). Escape is the back arrow. */
internal class Npc3Papers(
    private val plugin: SneakyNPCs,
    private val wrap: GiftWrap,
    private val papers: List<String>,
    private val pick: (String) -> Unit,
    private val back: () -> Unit,
) : DisplayOnlyInventoryHolder {
    private var view: Inventory = Bukkit.createInventory(this, 54)
    private var page = 0
    /** set while another page replaces this one, and once something was chosen */
    private var leaving = false

    override fun getInventory() = view

    fun open(player: Player) {
        val shown = papers.drop(page * Npc3List.PER_PAGE).take(Npc3List.PER_PAGE).map { it to (wrap.paperName(it) ?: it) }
        val pages = Npc3List.pages(papers.size)
        val title = Npc3List.title("Wrapping Paper", "Pick one", shown.map { it.second }, "${page + 1} / $pages")
        view = Bukkit.createInventory(this, 54, title)
        shown.forEachIndexed { i, (paper, name) ->
            val (item, words) = Npc3List.slots(i)
            view.setItem(item, wrap.paperIcon(paper)?.let(DragonCoinScreens::pictureOf)?.apply {
                lore(listOf(Component.text(HINT, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)))
            })
            val label = Npc3Screen.button(name, listOf(HINT))
            words.forEach { view.setItem(it, label) }
        }
        view.setItem(Npc3List.BACK, Npc3Screen.button("Back"))
        if (pages > 1) {
            view.setItem(Npc3List.PREV, Npc3Screen.button("Previous page"))
            view.setItem(Npc3List.NEXT, Npc3Screen.button("Next page"))
        }
        leaving = true
        player.openInventory(view)
        leaving = false
    }

    private fun click(player: Player, slot: Int) {
        if (leaving) return
        val pages = Npc3List.pages(papers.size)
        val next: () -> Unit = when (slot) {
            Npc3List.BACK -> back
            Npc3List.PREV, Npc3List.NEXT -> {
                if (pages <= 1) return
                page = (page + (if (slot == Npc3List.NEXT) 1 else -1) + pages) % pages
                player.playSound(player.location, CLICK, 1f, 1f)
                leaving = true
                // not inside the click that asked for it
                Bukkit.getScheduler().runTask(plugin, Runnable { if (player.openInventory.topInventory.holder === this) open(player) else leaving = false })
                return
            }
            else -> {
                val paper = Npc3List.indexOf(slot)?.let { papers.getOrNull(page * Npc3List.PER_PAGE + it) } ?: return
                { pick(paper) }
            }
        }
        leaving = true
        player.playSound(player.location, CLICK, 1f, 1f)
        Bukkit.getScheduler().runTask(plugin, Runnable {
            if (!player.isOnline) return@Runnable
            // anything else that opened meanwhile stays: then there is nothing more to choose here
            if (player.openInventory.topInventory.holder !== this) return@Runnable
            player.closeInventory()
            next()
        })
    }

    companion object Listener : org.bukkit.event.Listener {
        private const val HINT = "Wrap it in this"
        private const val CLICK = "lom:ui.button.click"

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val picker = event.view.topInventory.holder as? Npc3Papers ?: return
            event.isCancelled = true
            if (event.clickedInventory === event.view.topInventory) picker.click(event.whoClicked as? Player ?: return, event.slot)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            if (event.view.topInventory.holder is Npc3Papers) event.isCancelled = true
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val picker = event.inventory.holder as? Npc3Papers ?: return
            val player = event.player as? Player ?: return
            if (picker.leaving) return
            picker.leaving = true
            Bukkit.getScheduler().runTask(picker.plugin, Runnable {
                if (player.isOnline && !player.isDead && player.openInventory.topInventory.type == InventoryType.CRAFTING) picker.back()
            })
        }
    }
}
