package com.danidipp.sneakynpcs.cards

import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.GOLD
import com.danidipp.sneakynpcs.money.FakeEconomy.Companion.gold
import com.danidipp.sneakynpcs.money.NpcMoney
import com.sneakyeconomy.api.Account
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.bukkit.NamespacedKey
import org.bukkit.persistence.PersistentDataType
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** Put It on Monica's Tab: the character who took the thing pays, whenever they are played after midnight, once. */
class CardDuesTest {
    private val eco = FakeEconomy()
    private val money = NpcMoney(eco, eco, eco)
    private val key = NamespacedKey("sneakynpcs", "cards_dues")
    private val taker = UUID.randomUUID()
    private val other = UUID.randomUUID()
    private lateinit var server: ServerMock
    private lateinit var player: PlayerMock

    @BeforeTest
    fun setUp() {
        server = MockBukkit.mock()
        player = server.addPlayer()
        eco.set(Account.wallet(taker), 500 * GOLD)
        eco.set(Account.wallet(other), 500 * GOLD)
        play(taker)
        CardDues(money, key).add(player, Due(true, 120, MIDNIGHT, money.payingCharacter(player.uniqueId)))
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun play(character: UUID) = eco.online(player.uniqueId, character)
    private fun of(character: UUID) = eco.get(Account.wallet(character)) / GOLD
    /** What was paid at [now], by a book that knows only what the player's data says, as after a restart. */
    private fun settle(now: Long, ended: Boolean = false) = CardDues(money, key).settle(player, now, { ended }, gold(3)).map { it.second.amount() / GOLD }

    @Test
    fun `nothing is paid before midnight, and at midnight once`() {
        assertEquals(emptyList(), settle(MIDNIGHT - 1))
        assertEquals(listOf(120L), settle(MIDNIGHT))
        assertEquals(emptyList(), settle(MIDNIGHT + 1000))
        assertEquals(380, of(taker))
    }

    @Test
    fun `another character played at midnight pays nothing, and the taker pays when played again`() {
        play(other)
        repeat(3) { assertEquals(emptyList(), settle(MIDNIGHT + it * 1000)) }
        assertEquals(500, of(other))
        play(taker)
        assertEquals(listOf(120L), settle(MIDNIGHT + 5000))
        play(other)
        assertEquals(emptyList(), settle(MIDNIGHT + 6000))
        play(taker)
        assertEquals(emptyList(), settle(MIDNIGHT + 7000))
        assertEquals(380, of(taker))
        assertEquals(500, of(other))
    }

    @Test
    fun `away or restarting over midnight, the bill waits until the taker's wallet is there`() {
        eco.wearing.remove(player.uniqueId)   // just joined, no character yet
        assertEquals(emptyList(), settle(MIDNIGHT + DAY))
        eco.wearing[player.uniqueId] = taker
        eco.present -= taker   // worn, but the wallet still loads
        assertEquals(emptyList(), settle(MIDNIGHT + DAY))
        play(other)
        assertEquals(emptyList(), settle(MIDNIGHT + DAY))
        play(taker)
        assertEquals(listOf(120L), settle(MIDNIGHT + DAY))
        assertEquals(emptyList(), settle(MIDNIGHT + 2 * DAY))
        assertEquals(380, of(taker))
    }

    @Test
    fun `with too little money nothing is taken, the same bill comes again ten minutes later`() {
        eco.set(Account.wallet(taker), 100 * GOLD)
        assertEquals(emptyList(), settle(MIDNIGHT))
        assertEquals(100, of(taker))
        assertEquals(listOf(Due(true, 120, MIDNIGHT + CardDues.RETRY, "$taker")), CardDues(money, key).of(player))
        eco.set(Account.wallet(taker), 200 * GOLD)
        assertEquals(emptyList(), settle(MIDNIGHT + CardDues.RETRY - 1))
        assertEquals(listOf(120L), settle(MIDNIGHT + CardDues.RETRY))
        assertEquals(80, of(taker))
    }

    @Test
    fun `a tab that staff ended costs nobody anything`() {
        play(other)
        assertEquals(emptyList(), settle(MIDNIGHT - 1, ended = true))
        assertTrue(player.persistentDataContainer.get(key, PersistentDataType.STRING) == null)
        assertEquals(500, of(taker))
    }

    @Test
    fun `a promised find goes to whoever is played`() {
        CardDues(money, key).add(player, Due(false, 350, MIDNIGHT))
        play(other)
        assertEquals(listOf(350L), settle(MIDNIGHT))
        assertEquals(850, of(other))
    }

    private companion object {
        const val MIDNIGHT = 1_000_000L
        const val DAY = 86_400_000L
    }
}
