package com.danidipp.sneakynpcs.cards

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.OptionalApi
import com.danidipp.sneakynpcs.shop.ReputationShopRequirement
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.MoneyText
import com.sneakyitems.util.magicitems.MagicItems
import com.sneakyplots.api.SneakyPlotsApi
import java.time.Duration
import java.util.UUID
import kotlin.random.Random
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.persistence.PersistentDataType

/**
 * The Duel Disk bonuses at NPCs. Prices are those of the shop page, so a player always pays what they were shown.
 * What must outlive a restart (a tab, a promised find, a signature, a card handed over) is in the account's own data.
 */
internal class NpcCards(private val plugin: SneakyNPCs) : ShopCards, Listener {
    private val cityKey = OptionalApi("SneakyPowerSystems", "com.sneakymouse.sneakypowersystems.grid.CityKey")
    private val gossip = OptionalApi("SneakyGossipGirl", "com.sneakygossipgirl.api.GossipPapers")
    private val businessKey = NamespacedKey(plugin, "cards_business")
    private val signedKey = NamespacedKey(plugin, "cards_small_print")
    private val duesKey = NamespacedKey(plugin, "cards_dues")

    private val shrugs = HashMap<UUID, Int>()
    private val family = HashMap<UUID, Pair<String, Long>>()
    /** Everybody online with a [Due]: when the next one is. */
    private val waiting = HashMap<UUID, Long>()
    private val ladyComes = HashMap<UUID, Long>()
    private val greeted = HashMap<UUID, HashMap<UUID, Long>>()

    private val money: NpcMoney get() = plugin.money

    fun start() {
        plugin.server.pluginManager.registerEvents(this, plugin)
        plugin.server.onlinePlayers.forEach(::noteDues)
        plugin.server.scheduler.runTaskTimer(plugin, Runnable(::everySecond), 40, 20)
        CardSwitch.listen(plugin, ::switchedOff)
    }

    private fun say(p: Player, text: String) = p.sendMessage(Component.text(text, NamedTextColor.GRAY))

    private fun gold(amount: Long): Money = money.price("gold", amount) ?: money.coin.zero()

    private fun district(at: Location): String? = try {
        Bukkit.getServicesManager().load(SneakyPlotsApi::class.java)?.districtAt(at)
    } catch (_: LinkageError) {
        null
    }

    // ------------------------------------------------------------------ at the window

    /** What the shopkeeper's portrait says about cards. */
    fun portraitLines(p: Player, npc: NPC): List<String> {
        if (npc.shops.isEmpty()) return emptyList()
        return buildList {
            if (hasBusiness(p, npc)) add("Has your card: $BUSINESS_OFF% off today")
            else if (CardBonus.on(p, BUSINESS) && CardBonus.used(p, BUSINESS, "day") == 0) add("Click to hand over your card")
            if (CardBonus.on(p, SMIRK)) add("Click with empty hands to shrug")
        }
    }

    /** A click on the portrait: the card first, then the shrug. The percent off this shrug got, or null when nobody shrugged. */
    fun clickPortrait(p: Player, npc: NPC, shrugged: Boolean): Int? {
        if (npc.shops.isEmpty()) return null
        if (!hasBusiness(p, npc) && CardBonus.use(p, BUSINESS, "day", 1)) {
            p.persistentDataContainer.set(businessKey, PersistentDataType.STRING, "${npc.id}|${today()}")
            say(p, "${npc.name} reads your card twice and puts it in the good drawer. $BUSINESS_OFF% off here for the rest of the day.")
            return null
        }
        if (shrugged || !CardBonus.on(p, SMIRK) || !p.inventory.itemInMainHand.isEmpty || !p.inventory.itemInOffHand.isEmpty) return null
        val times = shrugs.merge(p.uniqueId, 1, Int::plus) ?: 1
        val works = times % 2 == 1
        say(p, if (works) "You shrug. ${npc.name} can't stay serious: $SMIRK_OFF% off for this visit." else "You shrug. ${npc.name} shrugs back.")
        return if (works) SMIRK_OFF else 0
    }

    private fun hasBusiness(p: Player, npc: NPC) = CardBonus.on(p, BUSINESS) &&
        p.persistentDataContainer.get(businessKey, PersistentDataType.STRING) == "${npc.id}|${today()}"

    /** Percent off everything that costs coin at [npc], with [shrug] for this visit. */
    fun percentOff(p: Player, npc: NPC, shrug: Int): Int {
        var off = shrug + if (hasBusiness(p, npc)) BUSINESS_OFF else 0
        if (CardBonus.on(p, SLUMS) && district(p.location) == "slums") off += SLUMS_OFF
        if (keyHolder(p) != null) off += KEY_OFF
        if (inTheNews(p)) off += PRESS_OFF
        return off.coerceAtMost(CardRules.MOST_OFF)
    }

    /** No Such Thing as Bad Press: today's Gossip Girl has a story about the character they play. */
    private fun inTheNews(p: Player): Boolean = CardBonus.on(p, PRESS) && gossip.call("storyAbout", listOf(Player::class.java, Long::class.javaPrimitiveType!!), p,
        CardRules.midnight(System.currentTimeMillis()) - 24 * 60 * MINUTE) == true

    /** Whose key opens the district [p] stands in (Key to the City, SneakyPowerSystems), or null. */
    fun keyHolder(p: Player): String? = cityKey.call("holder", listOf(Location::class.java), p.location) as? String

    /** An NPC's window opens: once a day it takes [p] for their own great-grandmother, if that opens an offer. */
    fun greeted(p: Player, npc: NPC, real: Double) {
        if (reputation(p, npc.id, real) != real || !CardBonus.on(p, GRANNY)) return
        val higher = CardRules.oneHigher(real)
        val opens = npc.shops.any { shop -> shop.items.any { offer -> offer.requirements.any { it is ReputationShopRequirement && it.minimum > real && it.minimum <= higher } } }
        if (!opens || !CardBonus.use(p, GRANNY, "day", 1)) return
        family[p.uniqueId] = npc.id to System.currentTimeMillis() + 10 * MINUTE
        say(p, "${npc.name}: \"You haven't aged a day! Your great-granddaughter was in here just last week.\" For 10 minutes you count as one level higher here.")
    }

    override fun reputation(player: Player, npcId: String, real: Double): Double {
        val (npc, until) = family[player.uniqueId] ?: return real
        return if (npc == npcId && System.currentTimeMillis() < until) CardRules.oneHigher(real) else real
    }

    // ------------------------------------------------------------------ buying

    override fun cut(player: Player, price: Money): Money? {
        if (price.currency() != money.coin || !CardBonus.on(player, TAKEOVER) || CardBonus.used(player, TAKEOVER, "day") > 0) return null
        val cut = CardRules.bigBuyCut(price.amount(), gold(1).amount())
        return if (cut > 0) money.coin.amount(cut) else null
    }

    override fun bought(player: Player, cut: Money) {
        if (CardBonus.use(player, TAKEOVER, "day", 1)) say(player, "A blue dragon roars at the till: ${MoneyText.fullString(cut)} off.")
    }

    private fun owes(p: Player) = dues(p).any { it.owed }

    /** Whether the shop can say that a right-click puts things on the tab. */
    fun hasTab(p: Player) = CardBonus.on(p, TAB) && CardBonus.used(p, TAB, "day") == 0 && !owes(p)

    override fun tabTakes(player: Player, price: Money): Boolean =
        price.currency() == money.coin && price.isPositive && price <= gold(TAB_MOST) && hasTab(player)

    override fun onTab(player: Player, price: Money) {
        if (!CardBonus.use(player, TAB, "day", 1)) return
        val whole = Math.ceilDiv(price.amount(), gold(1).amount())
        addDue(player, Due(true, CardRules.payback(whole, Random.nextDouble()), CardRules.midnight(System.currentTimeMillis())))
        say(player, "Monica nods: it's on her tab. At midnight she wants some of it back, between 1 gold and all of it.")
    }

    // ------------------------------------------------------------------ selling

    override fun salePercent(player: Player): Int {
        var more = 0
        if (CardBonus.on(player, BLACK_MARKET) && !player.world.isDayTime) more += NIGHT_MORE
        if (System.currentTimeMillis() < signedAt(player) + HOUR) more += SIGNED_MORE
        return more
    }

    private fun signedAt(p: Player) = p.persistentDataContainer.get(signedKey, PersistentDataType.LONG) ?: 0L

    override fun paysNothing(player: Player): Boolean = signedAt(player).let { it > 0 && CardRules.today(it) < today() && System.currentTimeMillis() >= it + HOUR }

    override fun paidNothing(player: Player) {
        player.persistentDataContainer.remove(signedKey)
        say(player, "The small print said so: this one paid nothing. You're even again.")
    }

    /** What the sell box says about the small print. */
    fun saleLines(p: Player): List<String> = buildList {
        val more = salePercent(p)
        if (more > 0) add("Pays $more% more right now")
        if (paysNothing(p)) add("The first thing you sell today pays nothing")
        if (canSign(p)) add("Right-click with nothing on your cursor to sign the small print")
    }

    private fun canSign(p: Player) = CardBonus.on(p, SMALL_PRINT) && signedAt(p) == 0L && CardBonus.used(p, SMALL_PRINT, "day") == 0

    fun sign(p: Player): Boolean {
        if (!canSign(p) || !CardBonus.use(p, SMALL_PRINT, "day", 1)) return false
        p.persistentDataContainer.set(signedKey, PersistentDataType.LONG, System.currentTimeMillis())
        say(p, "Signed. For an hour everything you sell to NPCs pays $SIGNED_MORE% more. The first thing you sell after today pays nothing.")
        return true
    }

    // ------------------------------------------------------------------ money that comes later

    private fun dues(p: Player) = Due.read(p.persistentDataContainer.get(duesKey, PersistentDataType.STRING))

    private fun keep(p: Player, dues: List<Due>) {
        if (dues.isEmpty()) p.persistentDataContainer.remove(duesKey) else p.persistentDataContainer.set(duesKey, PersistentDataType.STRING, Due.write(dues))
        noteDues(p)
    }

    private fun addDue(p: Player, due: Due) = keep(p, dues(p) + due)

    private fun noteDues(p: Player) {
        if (CardBonus.switchedOff(SMALL_PRINT)) p.persistentDataContainer.remove(signedKey)
        if (CardBonus.switchedOff(GRANNY)) family.remove(p.uniqueId)
        val next = dues(p).minOfOrNull { if (CardBonus.switchedOff(if (it.owed) TAB else LADY)) 0L else it.due }
        if (next == null) waiting.remove(p.uniqueId) else waiting[p.uniqueId] = next
    }

    /** Staff switched combos off: what they left with players ends now; whoever is away, when they're back ([noteDues]). */
    fun switchedOff() = plugin.server.onlinePlayers.forEach(::noteDues)

    /** Settles what is due. What the economy doesn't take now stays and is tried again in ten minutes. */
    private fun settle(p: Player, now: Long) {
        val (ready, later) = dues(p).partition { it.due <= now || CardBonus.switchedOff(if (it.owed) TAB else LADY) }
        keep(p, later)
        for (due in ready) {
            if (due.owed && CardBonus.switchedOff(TAB)) continue   // staff ended it: nobody pays for that
            // her 3.50 goes back when staff ended it
            val amount = if (!due.owed && CardBonus.switchedOff(LADY)) threeFifty() else gold(due.gold)
            val answer = if (due.owed) money.cardDebt(p.uniqueId, amount) else money.cardPay(p.uniqueId, amount)
            if (answer !is NpcMoney.Answer.Done) addDue(p, due.copy(due = now + 10 * MINUTE))
            else if (due.owed) say(p, "Monica settles the tab: ${MoneyText.fullString(amount)}.")
            else say(p, "There are ${MoneyText.fullString(amount)} in your wallet, with a note: \"For the nice one.\"")
        }
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) = noteDues(event.player)

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        val id = event.player.uniqueId
        waiting.remove(id); ladyComes.remove(id); greeted.remove(id); family.remove(id)
    }

    // ------------------------------------------------------------------ every second, for those who have one

    private fun everySecond() {
        val now = System.currentTimeMillis()
        waiting.filterValues { it <= now }.keys.toList().forEach { id -> Bukkit.getPlayer(id)?.let { settle(it, now) } ?: waiting.remove(id) }
        CardBonus.holders(LADY).forEach { lady(it, now) }
        CardBonus.holders(SLUMS).forEach { p ->
            if (CardBonus.used(p, SLUMS, "day") == 0 && district(p.location) == "slums" &&
                money.cardPay(p.uniqueId, gold(5)) is NpcMoney.Answer.Done && CardBonus.use(p, SLUMS, "day", 1)
            ) say(p, "Somebody had a hand in your pocket. There are 5 Gold more in it than before.")
        }
        CardBonus.holders(JIMMIES).forEach { jimmies(it, now) }
    }

    /** I Need About Three-Fifty: she comes a few minutes after her holder does, and again every hour until she got it. */
    private fun lady(p: Player, now: Long) {
        if (CardBonus.used(p, LADY, "day") > 0) return
        if (now < ladyComes.getOrPut(p.uniqueId) { now + Random.nextLong(2 * MINUTE, 10 * MINUTE) }) return
        ladyComes[p.uniqueId] = now + HOUR
        val give = ClickEvent.callback({ if (p.isOnline) give(p) }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build())
        p.sendMessage(Component.text("A nice lady: \"Dear, I need about 3.50 gold. Could you?\" ", NamedTextColor.GRAY)
            .append(Component.text("[Give her 3.50]", NamedTextColor.GOLD).clickEvent(give).hoverEvent(HoverEvent.showText(Component.text("3 Gold and 25 Silver")))))
    }

    private fun threeFifty(): Money = money.coin.amount(gold(1).amount() * 7 / 2)

    private fun give(p: Player) {
        if (!CardBonus.on(p, LADY) || CardBonus.used(p, LADY, "day") > 0) return
        val answer = money.cardFee(p.uniqueId, threeFifty())
        if (answer !is NpcMoney.Answer.Done) return say(p, NpcMoney.message(answer) ?: "She couldn't take it.")
        CardBonus.use(p, LADY, "day", 1)
        val now = System.currentTimeMillis()
        val midnight = CardRules.midnight(now)
        addDue(p, Due(false, 350, if (midnight - now < 10 * MINUTE) midnight else Random.nextLong(now + 5 * MINUTE, midnight)))
        say(p, "She pats your hand and leaves. For a moment she looks about eight stories tall.")
    }

    /** Random Jimmies: every Jimmy within four blocks nods, and once an hour one of them hands something over. */
    private fun jimmies(p: Player, now: Long) {
        val met = greeted.getOrPut(p.uniqueId) { HashMap() }
        val jimmy = p.getNearbyEntities(4.0, 3.0, 4.0).firstOrNull { e ->
            e is LivingEntity && e.hasMetadata("NPC") && isJimmy(e) && now >= (met[e.uniqueId] ?: 0L)
        } ?: return
        met[jimmy.uniqueId] = now + 5 * MINUTE
        val (yaw, pitch) = jimmy.location.yaw to jimmy.location.pitch
        jimmy.setRotation(yaw, 35f)
        Bukkit.getScheduler().runTaskLater(plugin, Runnable { if (jimmy.isValid) jimmy.setRotation(yaw, pitch) }, 8)
        say(p, "${plain(jimmy.customName() ?: jimmy.name())}: \"${if (p.world.isDayTime) "Morning" else "Evening"}, Jimmy.\"")
        if (!CardBonus.ready(p, JIMMIES, HOUR)) return
        val carried = MagicItems.getMagicItemByInternalName(CARRIED.random())?.itemStack?.clone()?.apply { amount = 1 } ?: return
        p.inventory.addItem(carried).values.forEach { p.world.dropItemNaturally(p.location, it) }
        plugin.inventoryTransactionLogger.log(player = p, addedItems = listOf(carried.clone()))
        say(p, "He hands you what he was carrying: ${plain(carried.effectiveName())}. \"Your shift.\"")
    }

    private fun isJimmy(e: org.bukkit.entity.Entity) = "jimmy" in plain(e.customName() ?: e.name()).lowercase()

    private fun plain(text: Component) = PlainTextComponentSerializer.plainText().serialize(text)

    private fun today() = CardRules.today(System.currentTimeMillis())

    companion object {
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val BUSINESS = "do-you-like-business"
        private const val SMIRK = "the-smirk"
        private const val SLUMS = "slum-tower-penthouse"
        private const val GRANNY = "your-great-grandmother-s-tab"
        private const val TAKEOVER = "kaiba-corp-hostile-takeover"
        private const val TAB = "put-it-on-monica-s-tab"
        private const val BLACK_MARKET = "black-dragon-black-market"
        private const val SMALL_PRINT = "the-small-print"
        private const val LADY = "i-need-about-three-fifty"
        private const val JIMMIES = "random-jimmies"
        private const val BUSINESS_OFF = 15
        private const val SMIRK_OFF = 15
        private const val SLUMS_OFF = 15
        private const val KEY_OFF = 5
        private const val PRESS = "no-such-thing-as-bad-press"
        private const val PRESS_OFF = 10
        private const val NIGHT_MORE = 20
        private const val SIGNED_MORE = 30
        private const val TAB_MOST = 500L
        /** What Jimmies carry: nothing anybody would miss. */
        private val CARRIED = listOf("item-goo", "item-bone", "item-scraps")
    }
}
