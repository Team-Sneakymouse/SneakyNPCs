@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.money.QuestCash
import com.danidipp.sneakynpcs.money.Pockets
import com.danidipp.sneakynpcs.talk.HandIn
import com.danidipp.sneakynpcs.talk.TalkCosts
import com.danidipp.sneakynpcs.talk.TalkMenu
import com.danidipp.sneakynpcs.screens3.Npc3Layout.CREAM
import com.danidipp.sneakynpcs.screens3.Npc3Layout.GOLD
import com.danidipp.sneakynpcs.screens3.Npc3Layout.MUTED
import com.danidipp.sneakynpcs.talk.Action
import com.danidipp.sneakynpcs.talk.Condition
import com.danidipp.sneakynpcs.talk.Dialogue
import com.danidipp.sneakynpcs.talk.DialogueMemory
import com.danidipp.sneakynpcs.talk.DialogueNode
import com.danidipp.sneakynpcs.talk.DialogueOption
import com.danidipp.sneakynpcs.talk.QuestingLicense
import com.sneakyutils.signals.ChronicleEvent
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import io.papermc.paper.datacomponent.DataComponentTypes
import me.clip.placeholderapi.PlaceholderAPI
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.SoundCategory
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask
import kotlin.random.Random
import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout.CARDS
import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout.LINE_STEP
import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout.LINE_Y0
import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout.ROWS
import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout.cardWrap
import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout.lineX
import com.danidipp.sneakynpcs.screens3.Npc3TalkLayout.wrap

/**
 * Talking to an NPC (the hub's Talk row, or /sneakynpcs talk): the NPC's words type out beside their portrait with a
 * little voice blip every few letters, then two or three answers show as buttons over the hidden inventory. The tree
 * comes from the NPC's [Dialogue]. The text grows by retitling the open window ([Npc3Mask.retitle]), so the cursor
 * never jumps; a click skips the typing. Esc goes back to the hub, the X (or an answer with no next line) leaves.
 */
internal class Npc3Talk(
    private val plugin: SneakyNPCs,
    private val npc: NPC,
    private val player: Player,
    private val dialogue: Dialogue,
) : DisplayOnlyInventoryHolder {
    private enum class State { TYPING, PAGE_DONE, CHOOSING }

    private var inventory: Inventory = Bukkit.createInventory(this, 54, Component.empty())
    private var node: DialogueNode? = null
    private var pages: List<List<String>> = emptyList()
    private var pageIndex = 0
    private var shown = 0
    private var pageText = ""
    private var state = State.TYPING
    private var options: List<DialogueOption> = emptyList()
    private var wait = 0
    private var letters = 0
    private var task: BukkitTask? = null
    private var switching = false
    /** leaving on purpose (an answer, the X, back to the hub): the close isn't Esc */
    private var ended = false
    /** a quest's `_done` flag was set in this talk: the quest-complete pop plays when the window closes */
    private var questCompleted = false
    /** false once retitling failed: the text then shows whole */
    private var animated = true

    override fun getInventory() = inventory

    val npcId get() = npc.id

    /** Starts the talk at its first passing entry, or straight at node [at] (a quest turn-in from the Quests row). */
    fun open(at: String? = null): Boolean {
        settle()
        if (at != null && at in dialogue.nodes) {
            enter(at, first = true)
            return true
        }
        val entry = TalkMenu.start(dialogue, { passes(it.conditions) }) { DialogueMemory.firstTimeToday(player, npc.id, dialogue.account, it, today()) } ?: return false
        // a chat opener only the first time today; after that straight to the main menu, the entry's own node (Rob, 2026-12-03)
        val chat = entry.also.isNotEmpty() && DialogueMemory.firstTalkToday(player, npc.id, dialogue.account, java.time.LocalDate.now().toEpochDay())
        enter(when {
            entry.also.isEmpty() -> entry.node
            chat -> pickOpener(entry.also)
            else -> entry.node
        }, first = true)
        return true
    }

    private fun enter(id: String, first: Boolean = false) {
        if (!com.danidipp.sneakynpcs.api.ClosedNpcs.allows(npc.id, player)) return player.closeInventory()
        val next = dialogue.nodes[id] ?: return leave()
        node = next
        if (!next.once || !DialogueMemory.heardNode(player, npc.id, dialogue.account, next.id)) {
            run(next.actions)
            if (next.once) DialogueMemory.markHeard(player, npc.id, dialogue.account, next.id)
        }
        options = visible(next)
        pages = wrap(fill(pickText(next))).ifEmpty { listOf(listOf("")) }
        pageIndex = 0
        startPage()
        if (first) openWindow() else redraw()
        if (task == null) task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable { tick() }, 1L, 1L)
    }

    /** a random node from the entry's pool, not the one this character got last time (when there's a choice) */
    private fun pickOpener(from: List<String>): String {
        val pool = from.filter { it in dialogue.nodes }.ifEmpty { return dialogue.entries.last().node }
        val key = "${player.uniqueId}/${npc.id}"
        val pick = pool.filter { pool.size < 2 || it != lastOpener[key] }.random()
        lastOpener[key] = pick
        return pick
    }

    /** a random chat for `@chat`, not the one this character got last time */
    private fun pickChat(): String {
        val pool = dialogue.chatPool.ifEmpty { return dialogue.entries.last().node }
        val key = "${player.uniqueId}/${npc.id}"
        val pick = pool.filter { pool.size < 2 || it != lastOpener[key] }.random()
        lastOpener[key] = pick
        return pick
    }

    private fun pickText(n: DialogueNode): String {
        if (n.alt.isEmpty()) return n.text
        val key = "${player.uniqueId}/${npc.id}/${n.id}"
        val pick = n.texts.indices.filter { it != lastText[key] }.random()
        lastText[key] = pick
        return n.texts[pick]
    }

    private fun startPage() {
        pageText = pages[pageIndex].joinToString("")
        shown = 0
        letters = 0
        wait = 2
        state = State.TYPING
        if (!animated) finishPage()
    }

    private fun finishPage() {
        shown = pageText.length
        state = if (pageIndex < pages.size - 1) State.PAGE_DONE else State.CHOOSING
    }

    private fun tick() {
        if (!player.isOnline || player.openInventory.topInventory.holder !== this) return stop()
        if (state != State.TYPING) return
        if (wait > 0) {
            wait--
            return
        }
        var blip = false
        for (k in 0 until dialogue.speed) {
            if (shown >= pageText.length) break
            val c = pageText[shown++]
            if (c.isLetterOrDigit() && letters++ % dialogue.voice.every == 0) blip = true
            val endOfWord = shown >= pageText.length || pageText[shown] == ' '
            if (c in ".!?" && endOfWord) { wait = SENTENCE_PAUSE; break }
            if (c in ",;:" && endOfWord) { wait = COMMA_PAUSE; break }
        }
        if (blip) voice()
        if (shown >= pageText.length) finishPage()
        redraw()
    }

    private fun voice() {
        val v = dialogue.voice
        val pitch = (v.pitch * (1f + (Random.nextFloat() * 2f - 1f) * v.variance)).coerceIn(0.5f, 2f)
        player.playSound(player.location, v.sound, SoundCategory.VOICE, v.volume, pitch)
    }

    // --- drawing

    private fun title(): Component {
        val t = Npc3Text().art(TALK_TOP).name(Npc3Layout.NAME_X, npc.name, GOLD)
        val nameEnd = Npc3Layout.NAME_X + Npc3Text.nameWidth(npc.name)
        if (npc.title.isNotBlank() && nameEnd + 8 + Npc3Text.width(npc.title) <= Npc3Layout.RIGHT) {
            t.right(Npc3Layout.RIGHT, 6, npc.title, MUTED)
        }
        val choices = if (state == State.CHOOSING) options.size else 0
        t.art((TALK_BOTTOM.code + choices).toChar(), 0)
        t.art(Npc3Layout.portrait(npc.portrait), Npc3Layout.PORTRAIT_X)
        var left = shown
        for ((i, line) in pages[pageIndex].withIndex()) {
            if (left <= 0) break
            t.text(lineX(i), LINE_Y0 + LINE_STEP * i, line.take(left), CREAM)
            left -= line.length
        }
        when (state) {
            State.TYPING -> t.center(88, ROWS[1] + 4, "Click to skip", MUTED)
            State.PAGE_DONE -> t.center(88, ROWS[1] + 4, "Click to continue", GOLD)
            State.CHOOSING -> when (options.size) {
                1 -> t.center(88, ROWS[1] + 4, Npc3Text.fit(options[0].text, 150), CREAM)
                2 -> options.forEachIndexed { i, o ->
                    val (x0, x1) = CARDS[i]
                    val lines = cardWrap(o.text, x1 - x0 - 8)
                    val y0 = ROWS[0] + (54 - (lines.size * LINE_STEP - 2)) / 2
                    lines.forEachIndexed { k, line -> t.center((x0 + x1) / 2, y0 + LINE_STEP * k, line, CREAM) }
                }
                else -> options.forEachIndexed { i, o ->
                    t.text(24, ROWS[i] + 4, Npc3Text.fit(o.text, 141), CREAM)
                }
            }
        }
        return t.build()
    }

    /** The 36 items over the hidden inventory: the answers' buttons (their tooltips say them in full) and the X. */
    private fun bottomItems(): Array<ItemStack?> {
        val items = arrayOfNulls<ItemStack>(36)
        if (state == State.CHOOSING) {
            val licensed = QuestingLicense.allows(player, npc.id)
            for (i in 0 until 27) {
                val o = optionAt(i) ?: continue
                val locked = !licensed && QuestingLicense.questing(o)
                items[i] = button(o.text, listOfNotNull(
                    if (startsQuest(o)) "This will start a new quest!" else null,
                    if (o.once) "You can only say this once" else null,
                    o.daily?.let { "${it - DialogueMemory.pickedToday(player, npc.id, dialogue.account, o.id, today())} left today" },
                ), locked)
            }
        }
        items[CLOSE] = button("Leave")
        return items
    }

    /**
     * True when picking [o] accepts a quest the character hasn't taken yet: it sets one of a quest's taken flags
     * (any NPC's, so cross-NPC steps count too). Rob, 2026-12-03: its tooltip says so.
     */
    private fun startsQuest(o: DialogueOption): Boolean {
        val sets = o.actions.map { if (it is Action.Once) it.action else it }.filterIsInstance<Action.SetFlag>()
            .filter { it.set }.map { it.flag.lowercase() }.toSet()
        if (sets.isEmpty()) return false
        return plugin.npcs.dialogues.any { d ->
            d.quests.any { q -> q.takenFlags.any { f -> f.lowercase() in sets && !DialogueMemory.hasFlag(player, f) } }
        }
    }

    /** The answer under hidden-inventory slot [i] (main rows 0-2, then the hotbar), for the answers' layout. */
    private fun optionAt(i: Int): DialogueOption? {
        if (i >= 27) return null
        val row = i / 9
        val col = i % 9
        return when (options.size) {
            1 -> options[0].takeIf { row == 1 }
            2 -> when (col) { in 0..3 -> options[0]; in 5..8 -> options[1]; else -> null }
            else -> options.getOrNull(row)
        }
    }

    private fun openWindow() {
        val fresh = Bukkit.createInventory(this, 54, title())
        inventory = fresh
        switching = true
        mask.opening(player, 54)
        player.openInventory(fresh)
        mask.opened(player)
        mask.show(player, bottomItems())
        player.updateInventory()
        switching = false
    }

    private fun redraw() {
        if (!animated || !mask.retitle(player, title())) {
            if (animated) {
                animated = false
                finishPage()
            }
            return openWindow()
        }
        mask.show(player, bottomItems())
        player.updateInventory()
    }

    // --- clicks

    private fun onClick(event: InventoryClickEvent) {
        val raw = event.rawSlot
        if (raw == 54 + CLOSE) return leave()
        when (state) {
            State.TYPING -> {
                finishPage()
                redraw()
            }
            State.PAGE_DONE -> {
                pageIndex++
                startPage()
                redraw()
            }
            State.CHOOSING -> {
                if (raw < 54) return
                choose(optionAt(raw - 54) ?: return)
            }
        }
    }

    private fun today() = java.time.LocalDate.now().toEpochDay()

    private fun choose(option: DialogueOption) {
        // no Questing License: quest answers are locked, pick another (Rob, 2026-12-04)
        if (QuestingLicense.questing(option) && !QuestingLicense.allows(player, npc.id)) return QuestingLicense.refuse(player)
        player.playSound(player.location, "lom:ui.button.click", 1f, 1f)
        val from = node?.id ?: ""
        // the answer must still stand: its items may have been dropped, or it was picked, since the answers showed
        if (node?.let(::visible)?.none { it.id == option.id } != false || !canPay(option.actions)) return enter(from)
        if (HandIn.takes(option)) {
            val pack = InventoryPack(option) { mark(option, from) }
            if (HandIn(pack).run(due(option.actions))) goOn(option) else enter(from)
            return
        }
        // the answer's coins, notes and gold bars go to the economy first; refused, it goes as if they were missing
        if (!TalkCosts.step(cashCost(option.actions), ::payCash) { picked(option, from) }) enter(from)
    }

    private fun picked(option: DialogueOption, from: String) {
        mark(option, from)
        run(option.actions, cashPaid = true)
        goOn(option)
    }

    /** Remembers that [option] was picked, and tells the Chronicle. */
    private fun mark(option: DialogueOption, from: String) {
        if (option.once) DialogueMemory.markPicked(player, npc.id, dialogue.account, option.id)
        if (option.daily != null) DialogueMemory.markPickedToday(player, npc.id, dialogue.account, option.id, today())
        ChronicleEvent.of("sneakynpcs.talk_choice").actor(player).targetNamed("npc:${npc.id.lowercase()}")
            .detail("node", from).detail("option", option.id).detail("once", option.once).text(option.text).fire()
    }

    private fun goOn(option: DialogueOption) {
        when (val next = option.next) {
            null -> leave()
            Dialogue.HUB -> backToHub()
            Dialogue.CHAT -> enter(pickChat())
            else -> enter(next)
        }
    }

    private fun leave() {
        ended = true
        stop()
        player.closeInventory()
    }

    private fun backToHub() {
        ended = true
        stop()
        Npc3Screen(plugin, npc, player).open()
    }

    private fun stop() {
        task?.cancel()
        task = null
    }

    // --- conditions, actions, text

    private fun visible(n: DialogueNode): List<DialogueOption> =
        TalkMenu.visible(dialogue, n, { DialogueMemory.hasFlag(player, it) }) {
            !(it.once && DialogueMemory.pickedOnce(player, npc.id, dialogue.account, it.id)) &&
                !(it.daily != null && DialogueMemory.pickedToday(player, npc.id, dialogue.account, it.id, today()) >= it.daily) &&
                passes(it.conditions)
        }
            .map { it.copy(text = fill(it.text)) }
            .ifEmpty { listOf(DialogueOption("_farewell", "Farewell.", null, false, emptyList(), emptyList())) }

    private fun reputation() = plugin.cards.reputation(player, npc.id, plugin.persistenceManager.dataCache[player.uniqueId]?.getReputation(npc.id) ?: 0.0)

    private fun passes(conditions: List<Condition>) = conditions.all { c ->
        when (c) {
            is Condition.Flag -> DialogueMemory.hasFlag(player, c.flag) == c.set
            is Condition.Reputation -> reputation().let { rep -> (c.min == null || rep >= c.min) && (c.max == null || rep <= c.max) }
            is Condition.Permission -> player.hasPermission(c.permission)
            is Condition.Tag -> (placeholder("%sneakycharacters_character_hastag_${c.tag}%")?.lowercase() in setOf("true", "yes", "1")) == c.has
            is Condition.Chance -> DialogueMemory.roll(player, npc.id, dialogue.account, c.key, java.time.LocalDate.now().toEpochDay()) { Random.nextDouble(100.0) < c.percent }
            is Condition.Has -> carried(c.item) >= c.amount
        }
    }

    /** [actions] as they run now: a `once` action that already ran is left out, a new one is marked and unwrapped. */
    private fun due(actions: List<Action>): List<Action> = actions.mapNotNull { a ->
        if (a !is Action.Once) a
        else if (DialogueMemory.pickedOnce(player, npc.id, dialogue.account, "do/${a.key}")) null
        else a.action
    }

    /** A hand-in out of and into this player's inventory ([HandIn]). [mark]: remembers the answer as picked. */
    private inner class InventoryPack(private val option: DialogueOption, private val mark: () -> Unit) : HandIn.Pack<ItemStack> {
        override fun carried(item: String) = this@Npc3Talk.carried(item)
        override fun isCash(item: String) = plugin.money.isCash(item)
        override fun make(item: String, amount: Int) = com.danidipp.sneakynpcs.talk.QuestBook.make(player, item, amount)
        override fun take(item: String, amount: Int) = com.danidipp.sneakynpcs.talk.QuestBook.take(player, item, amount)
        override fun size(stack: ItemStack) = stack.amount
        override fun putBack(stacks: List<ItemStack>) = stacks.forEach { com.danidipp.sneakynpcs.talk.QuestBook.hand(player, it) }
        override fun taken(stacks: List<ItemStack>) {
            if (stacks.isNotEmpty()) plugin.inventoryTransactionLogger.log(player = player, removedItems = stacks, addedItems = emptyList())
        }
        override fun payCash(cost: Map<String, Int>) = this@Npc3Talk.payCash(cost)
        override fun refundCash(cost: Map<String, Int>) {
            cost.forEach { (item, n) -> QuestCash.give(plugin, player, item, n, "Dialogue '${npc.id}', giving back") }
        }
        override fun issue(reward: Action): (() -> Unit)? {
            if (reward is Action.Money) return if (moneyReward(reward)) ({}) else null
            reward as Action.GiveItem
            val items = QuestCash.issue(plugin, player, reward.item, reward.amount, "Dialogue '${npc.id}'") ?: return null
            return {
                val given = Pockets.give(player, items)
                if (given.isNotEmpty()) plugin.inventoryTransactionLogger.log(player = player, addedItems = given)
            }
        }
        override fun finish(flags: List<Action.SetFlag>) {
            mark()
            option.actions.filterIsInstance<Action.Once>().forEach { DialogueMemory.markPicked(player, npc.id, dialogue.account, "do/${it.key}") }
            run(flags)
        }
        override fun hand(reward: ItemStack) {
            com.danidipp.sneakynpcs.talk.QuestBook.hand(player, reward)
            plugin.inventoryTransactionLogger.log(player = player, removedItems = emptyList(), addedItems = listOf(reward))
        }
        override fun other(action: Action) = run(listOf(action))
        override fun problem(text: String) = plugin.logger.severe("Dialogue '${npc.id}', answer '${option.id}' by ${player.name}: $text")
    }

    /** Pays out hand-ins that took this character's items and never finished ([HandIn.stuck]), without taking them again. */
    private fun settle() {
        for (o in HandIn.stuck(dialogue, { DialogueMemory.pickedOnce(player, npc.id, dialogue.account, it) }, { DialogueMemory.hasFlag(player, it) })) {
            val paid = HandIn(InventoryPack(o) {}).run(due(o.actions).filter { it !is Action.TakeItem })
            if (paid) plugin.logger.info("Dialogue '${npc.id}': ${player.name} got the reward of '${o.id}', whose items were taken earlier")
        }
    }

    /** [cashPaid]: an answer's actions, whose cash takes were paid before they run; a node's cash takes run in their place. */
    private fun run(actions: List<Action>, cashPaid: Boolean = false) {
        for (a in actions) {
            when (a) {
                is Action.Once -> if (!DialogueMemory.pickedOnce(player, npc.id, dialogue.account, "do/${a.key}")) {
                    DialogueMemory.markPicked(player, npc.id, dialogue.account, "do/${a.key}")
                    run(listOf(a.action), cashPaid)
                }
                is Action.GiveItem -> give(a)
                is Action.TakeItem -> if (!plugin.money.isCash(a.item)) take(a) else if (!cashPaid) takeCash(a)
                is Action.Money -> moneyReward(a)
                is Action.Reputation -> plugin.persistenceManager.changeReputation(player, npc.id, a.amount)
                is Action.SetFlag -> {
                    if (a.set && a.flag.endsWith(Dialogue.DONE) && !DialogueMemory.hasFlag(player, a.flag)) questCompleted = true
                    DialogueMemory.setFlag(player, a.flag, a.set, dialogue.account)
                }
                is Action.Command -> {
                    val command = fillPapi(a.command.replace("%player%", player.name)).removePrefix("/")
                    if (!Bukkit.dispatchCommand(if (a.console) Bukkit.getConsoleSender() else player, command)) {
                        plugin.logger.warning("Dialogue '${npc.id}': command '$command' failed for ${player.name}")
                    }
                }
                is Action.Sound -> player.playSound(player.location, a.sound, SoundCategory.MASTER, a.volume, a.pitch)
            }
        }
    }

    private fun carried(item: String) = com.danidipp.sneakynpcs.talk.QuestBook.carried(player, item)

    /** Every take action in [actions] can be paid from what the player carries (takes of one item add up). */
    private fun canPay(actions: List<Action>) = actions.map { if (it is Action.Once) it.action else it }.filterIsInstance<Action.TakeItem>()
        .groupBy { it.item }.all { (item, takes) -> carried(item) >= takes.sumOf { it.amount } }

    private fun cashCost(actions: List<Action>) =
        TalkCosts.cash(actions, plugin.money::isCash) { DialogueMemory.pickedOnce(player, npc.id, dialogue.account, "do/${it.key}") }

    /** An answer's cash; a refusal is only logged, because an answer that can't be paid shows its node again silently. */
    private fun payCash(cost: Map<String, Int>): Boolean {
        val why = QuestCash.takeOrWhy(plugin, player, cost) ?: return true
        plugin.logger.warning("Dialogue '${npc.id}': taking $cost from ${player.name} failed: $why")
        return false
    }

    /** A typed money action, paid through the economy; false (the player is told) when it refuses. */
    private fun moneyReward(a: Action.Money): Boolean {
        val message = NpcMoney.message(plugin.money.questReward(player.uniqueId, a.unit, a.amount)) ?: return true
        plugin.logger.severe("Dialogue '${npc.id}': ${a.amount} ${a.unit} for ${player.name} was not paid: $message")
        player.sendMessage(plugin.prefix.append(Component.text("Your ${a.amount} ${a.unit} reward was not paid: $message", NamedTextColor.RED)))
        return false
    }

    private fun take(a: Action.TakeItem) {
        val removed = com.danidipp.sneakynpcs.talk.QuestBook.take(player, a.item, a.amount)
        val short = a.amount - removed.sumOf { it.amount }
        if (short > 0) plugin.logger.warning("Dialogue '${npc.id}': ${player.name} was $short short of ${a.item}")
        if (removed.isNotEmpty()) plugin.inventoryTransactionLogger.log(player = player, removedItems = removed, addedItems = emptyList())
    }

    /** A node's `take` of coins, notes or gold bars: what is carried, up to the amount; a shortfall or a refusal is logged and the node goes on. */
    private fun takeCash(a: Action.TakeItem) {
        TalkCosts.takeCarried(player.name, a.item, a.amount, carried(a.item)) { n -> QuestCash.takeOrWhy(plugin, player, mapOf(a.item to n)) }
            .forEach { plugin.logger.warning("Dialogue '${npc.id}': $it") }
    }

    private fun give(a: Action.GiveItem) {
        // a coin, note or gold bar is still handed over as the item, made by the economy from world/sneakynpcs:quest
        if (plugin.money.isCash(a.item)) {
            val given = QuestCash.give(plugin, player, a.item, a.amount, "Dialogue '${npc.id}'")
            if (given.isNotEmpty()) plugin.inventoryTransactionLogger.log(player = player, addedItems = given)
            return
        }
        val given = com.danidipp.sneakynpcs.talk.QuestBook.give(player, a.item, a.amount) ?: run {
            plugin.logger.warning("Dialogue '${npc.id}': item '${a.item}' doesn't exist; ${player.name} got nothing")
            return
        }
        plugin.inventoryTransactionLogger.log(player = player, removedItems = emptyList(), addedItems = listOf(given))
    }

    /** {name} is the character's name from SneakyCharacterManager; PlaceholderAPI placeholders are filled in. */
    private fun fill(text: String) = fillPapi(text.replace("{name}", characterName()))

    /** The worn character's name (SneakyCharacterManager), or the display name when it isn't there. */
    private fun characterName(): String =
        placeholder("%sneakycharacters_character_name_noformat%")?.takeIf { it.isNotBlank() }
            ?: PlainTextComponentSerializer.plainText().serialize(player.displayName())

    private fun fillPapi(text: String) =
        if (text.contains('%') && Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) PlaceholderAPI.setPlaceholders(player, text) else text

    private fun placeholder(p: String): String? {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return null
        return PlaceholderAPI.setPlaceholders(player, p).takeIf { it != p }
    }

    companion object Listener : org.bukkit.event.Listener {
        /** last opener / alt text shown per player and NPC, so the same one doesn't come twice in a row (not saved) */
        private val lastOpener = java.util.concurrent.ConcurrentHashMap<String, String>()
        private val lastText = java.util.concurrent.ConcurrentHashMap<String, Int>()
        const val TALK_TOP = ''
        /** E205 while typing, E206-E208 with 1-3 answers */
        const val TALK_BOTTOM = ''

        private const val CLOSE = 27 + 4
        private const val SENTENCE_PAUSE = 6
        private const val COMMA_PAUSE = 3

        private val mask get() = Npc3Screen.mask

        private fun button(name: String, lore: List<String> = emptyList(), locked: Boolean = false) = ItemStack(Material.PAPER).apply {
            editMeta { meta ->
                meta.displayName(Component.text(name, if (locked) NamedTextColor.GRAY else NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false))
                val lines = lore.map { Component.text(it, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false) }
                meta.lore(if (locked) listOf(Component.text(QuestingLicense.NEED, NamedTextColor.RED).decoration(TextDecoration.ITALIC, false)) + lines else lines)
            }
            setData(DataComponentTypes.ITEM_MODEL, NamespacedKey("lom", "invisible"))
        }

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val talk = event.inventory.holder as? Npc3Talk ?: return
            event.isCancelled = true
            talk.onClick(event)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            if (event.inventory.holder is Npc3Talk) event.isCancelled = true
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            val talk = event.inventory.holder as? Npc3Talk ?: return
            val player = talk.player
            if (mask.closed(player)) Bukkit.getScheduler().runTask(talk.plugin, Runnable { if (player.isOnline) player.updateInventory() })
            if (talk.switching) return
            talk.stop()
            // any real close (Esc, the X, the talk ending, handing off to the hub): quest-complete pop once, a tick later
            if (talk.questCompleted) {
                talk.questCompleted = false
                Bukkit.getScheduler().runTask(talk.plugin, Runnable { if (player.isOnline) QuestComplete.play(player) })
            }
            if (talk.ended) return
            // Esc: back to the hub
            Bukkit.getScheduler().runTask(talk.plugin, Runnable {
                if (player.isOnline && player.openInventory.topInventory.type == InventoryType.CRAFTING) {
                    Npc3Screen(talk.plugin, talk.npc, player).open()
                }
            })
        }
    }
}
