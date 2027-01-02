package com.danidipp.sneakynpcs.talk

import com.danidipp.sneakynpcs.content.NpcSnapshot
import com.danidipp.sneakynpcs.screens3.Npc3Memory
import com.sneakyhud.api.HudGoal
import com.sneakyhud.api.HudQuest
import com.sneakyhud.api.SneakyHudApi
import com.sneakyitems.events.CarriedItemChangeEvent
import net.sneakycharactermanager.paper.handlers.character.LoadCharacterEvent
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.logging.Level

/** A tracked quest as the list on the HUD shows it: its name and what is left to do. */
internal data class TrackedQuest(val name: String, val goals: List<Goal>, val ready: Boolean = false) {
    /** [have] of [want]; a [want] of 0 is a goal without a number. */
    data class Goal(val text: String, val have: Int = 0, val want: Int = 0)

    companion object {
        /** [a] in a few words, with [have] the count a character carries of an item. */
        fun of(a: QuestBook.Active, npcName: String, itemName: (String) -> String, have: (String) -> Int): TrackedQuest {
            val quest = a.quest
            if (quest.items.isEmpty()) {
                val what = if (quest.step || quest.summary.isBlank()) "Talk to $npcName" else quest.summary
                return TrackedQuest(quest.title, listOf(Goal(what)), ready = quest.step && quest.turnIn != null)
            }
            val goals = quest.items.map { Goal(itemName(it.item), have(it.item).coerceIn(0, it.amount), it.amount) }
            if (quest.turnIn != null && goals.all { it.have >= it.want }) return TrackedQuest(quest.title, listOf(Goal("Return to $npcName")), ready = true)
            return TrackedQuest(quest.title, goals)
        }
    }
}

/**
 * The quests a character tracks (Rob, 2027-01-02): up to [MOST], chosen in the quest log and the Questing Journal and shown
 * with their counts at the right of the screen by SneakyHud, which is optional.
 *
 * Kept on the player beside the character's talk memory ([DialogueMemory]) and not as a SneakyVariables setting, because it
 * is part of it: it means nothing without the flags that say which quests are on the go. A quest leaves it when those say
 * it is over; one that can't be seen right now (its NPC is shut, or the NPCs aren't loaded yet) only waits.
 *
 * Somebody who tracks nothing costs a look at their saved list now and then (a talk flag, a reload), no more. The list is worked out again a tick after something that can change it:
 * a carried item it counts, a talk flag, a character switch, the NPCs. Only Sneakymon are asked
 * for now and then ([sneakymonCheck]), as nothing tells when somebody catches one or trades it away. Main thread only.
 */
internal class QuestTracker(
    private val plugin: Plugin,
    private val npcs: () -> NpcSnapshot,
    private val itemName: (String) -> String,
    private val characterId: (Player) -> String = Npc3Memory::characterId,
    /** Puts a list on a player's screen; false when there's no HUD for it. */
    private val show: (Player, List<TrackedQuest>) -> Boolean = QuestHud(plugin)::show,
) : Listener {

    enum class Answer { TRACKED, STOPPED, FULL, GONE }

    /** What a player's list counts, and what was last sent of it. */
    private class Shown(val sent: List<TrackedQuest>?, items: Set<String>) {
        val items = items.filterTo(HashSet()) { Sneakymon.speciesOf(it) == null }
        /** Cash is counted by the economy, which may make several items of one kind. */
        val cash = items.any(QuestBook.isCash)
        val wantsSneakymon = this.items.size < items.size
    }

    private val shown = HashMap<UUID, Shown>()
    private val pending = LinkedHashSet<UUID>()

    private fun key(player: Player) = NamespacedKey("sneakynpcs", "tracked/${characterId(player)}")

    private fun read(player: Player): List<String> =
        player.persistentDataContainer.get(key(player), PersistentDataType.STRING)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    private fun write(player: Player, ids: List<String>) {
        if (ids.isEmpty()) player.persistentDataContainer.remove(key(player))
        else player.persistentDataContainer.set(key(player), PersistentDataType.STRING, ids.joinToString("\n"))
    }

    private fun list(player: Player, ids: List<String>): List<QuestBook.Active> {
        if (ids.isEmpty()) return emptyList()
        val active = QuestBook.active(player, npcs())
        return ids.mapNotNull { id -> active.firstOrNull { it.key == id } }.take(MOST)
    }

    /** The quests the current character tracks and can see ([QuestBook.Active.key]), oldest first. */
    fun tracked(player: Player): List<String> = list(player, read(player)).map { it.key }

    /**
     * Tracks quest [id] ([QuestBook.Active.key]), or stops when it is tracked. Those that wait for their NPC move behind it:
     * when one is back while five others show, it waits for a place instead of pushing one off.
     */
    fun toggle(player: Player, id: String): Answer {
        val ids = read(player)
        val now = tracked(player)
        val answer = when {
            id in now -> Answer.STOPPED
            now.size >= MOST -> return Answer.FULL
            QuestBook.active(player, npcs()).none { it.key == id } -> return Answer.GONE
            else -> Answer.TRACKED
        }
        write(player, if (answer == Answer.STOPPED) ids - id else now + id + (ids - now.toSet() - id))
        refreshSoon(player)
        return answer
    }

    /** Works [player]'s list out again on the next tick, once however often it's asked. */
    fun refreshSoon(player: Player) {
        if (!plugin.isEnabled) return
        if (pending.isEmpty()) Bukkit.getScheduler().runTask(plugin, Runnable {
            val due = pending.toList()
            pending.clear()
            due.forEach { id -> Bukkit.getPlayer(id)?.let(::refresh) }
        })
        pending += player.uniqueId
    }

    fun refreshAll() = Bukkit.getOnlinePlayers().forEach(::refreshSoon)

    private fun refresh(player: Player) {
        val id = player.uniqueId
        val before = shown[id]
        val kept = read(player)
        if (kept.isEmpty() && before == null) return
        val ids = kept.filterNot { QuestBook.over(player, it, npcs()) }
        if (ids.size < kept.size) write(player, ids)

        val list = list(player, ids)
        val quests = list.map { a -> TrackedQuest.of(a, npcs().nameOf(a.npcId), itemName) { QuestBook.carried(player, it) } }
        val sent = if (quests == before?.sent) quests else quests.takeIf { show(player, it) }
        if (ids.isEmpty()) shown.remove(id)
        else shown[id] = Shown(sent, list.flatMapTo(HashSet()) { a -> a.quest.items.map { it.item } })
    }

    /** Every few seconds: looks again for those whose quest asks for a Sneakymon. */
    fun sneakymonCheck() {
        for ((id, list) in shown) if (list.wantsSneakymon) Bukkit.getPlayer(id)?.let(::refreshSoon)
    }

    /** The plugin goes: takes the lists off the screens. */
    fun stop() {
        for (id in shown.keys) Bukkit.getPlayer(id)?.let { show(it, emptyList()) }
        shown.clear()
        pending.clear()
    }

    @EventHandler
    fun onCarried(event: CarriedItemChangeEvent) {
        val list = shown[event.player.uniqueId] ?: return
        if (list.cash || event.itemId in list.items) refreshSoon(event.player)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCharacter(event: LoadCharacterEvent) = refreshSoon(event.player)

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        shown.remove(event.player.uniqueId)
        pending.remove(event.player.uniqueId)
    }

    companion object {
        const val MOST = 5
        const val SNEAKYMON_TICKS = 100
    }
}

/** SneakyHud's list of tracked quests; the plugin is optional, and one from before the list does nothing. */
private class QuestHud(private val plugin: Plugin) {
    private var tooOld = false

    fun show(player: Player, quests: List<TrackedQuest>): Boolean {
        if (tooOld || !Bukkit.getPluginManager().isPluginEnabled("SneakyHud")) return false
        try {
            SneakyHudApi.trackedQuests(player, quests.map { q -> HudQuest(q.name, q.goals.map { HudGoal(it.text, it.have, it.want) }, q.ready) })
            return true
        } catch (old: LinkageError) {
            tooOld = true
            plugin.logger.log(Level.WARNING, "This SneakyHud is too old to show tracked quests: $old")
            return false
        }
    }
}
