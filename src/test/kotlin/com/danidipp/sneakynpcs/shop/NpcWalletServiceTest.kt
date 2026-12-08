package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.NpcWalletState
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.menus.CustomMenu
import com.danidipp.sneakynpcs.money.FakeEconomy
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

class NpcWalletServiceTest {
    private val service = NpcWalletService(FakeEconomy.COIN)

    @Test
    fun `first access initializes full wallet`() {
        val playerData = emptyPlayerData()

        val state = service.getOrCreateRestockedWallet(playerData, npc())

        assertEquals("gold", state.nativeCurrencyId)
        assertEquals(mapOf("gold" to 10L), state.balances)
    }

    @Test
    fun `wallet catches up across offline intervals`() {
        val playerData = emptyPlayerData().apply {
            setNpcWalletState(
                "merchant",
                NpcWalletState(
                    nativeCurrencyId = "gold",
                    lastRestockAtEpochMillis = 0L,
                    balances = mutableMapOf("gold" to 4L)
                )
            )
        }

        val state = service.getOrCreateRestockedWallet(playerData, npc(), nowMillis = 180_000L)

        assertEquals(mapOf("gold" to 7L), state.balances)
        assertEquals(180_000L, state.lastRestockAtEpochMillis)
    }

    @Test
    fun `wallet normalization prefers native currency`() {
        val playerData = emptyPlayerData().apply {
            setNpcWalletState(
                "merchant",
                NpcWalletState(
                    nativeCurrencyId = "gold",
                    lastRestockAtEpochMillis = 0L,
                    balances = mutableMapOf("silver" to 120L)
                )
            )
        }

        val state = service.getOrCreateRestockedWallet(playerData, npc(walletMax = 20L), nowMillis = 0L)

        assertEquals(mapOf("gold" to 2L, "silver" to 20L), state.balances)
    }

    @Test
    fun `selling debits wallet and leaves lower denomination remainder`() {
        val playerData = emptyPlayerData()

        val result = service.spendForSale(playerData, npc(), saleBase = 30 * 50L, nowMillis = 0L)

        assertIs<NpcWalletService.SpendResult.Success>(result)
        val state = assertNotNull(playerData.getNpcWalletState("merchant"))
        assertEquals(mapOf("gold" to 9L, "silver" to 20L), state.balances)
    }

    @Test
    fun `a sale the till can't pay leaves it as it was`() {
        val playerData = emptyPlayerData()

        val result = service.spendForSale(playerData, npc(), saleBase = 11 * 2500L, nowMillis = 0L)

        assertIs<NpcWalletService.SpendResult.Failure>(result)
        assertEquals(10 * 2500L, service.available(playerData, npc(), nowMillis = 0L))
    }

    @Test
    fun `a till that isn't coin holds nothing and doesn't throw`() {
        val playerData = emptyPlayerData()
        val npc = npc().copy(wallet = NpcWalletConfig("red_gems", 10L, 60L, 1L, buys = false))

        assertEquals(0L, service.available(playerData, npc, nowMillis = 0L))
        assertEquals(0.0 to null, service.fill(playerData, npc, nowMillis = 0L))
    }

    @Test
    fun `native currency mismatch reinitializes wallet`() {
        val playerData = emptyPlayerData().apply {
            setNpcWalletState(
                "merchant",
                NpcWalletState(
                    nativeCurrencyId = "silver",
                    lastRestockAtEpochMillis = 0L,
                    balances = mutableMapOf("silver" to 200L)
                )
            )
        }

        val state = service.getOrCreateRestockedWallet(playerData, npc(), nowMillis = 0L)

        assertEquals("gold", state.nativeCurrencyId)
        assertEquals(mapOf("gold" to 10L), state.balances)
    }

    @Test
    fun `debug wallet set zeroes non native balances`() {
        val playerData = emptyPlayerData().apply {
            setNpcWalletState(
                "merchant",
                NpcWalletState(
                    nativeCurrencyId = "gold",
                    lastRestockAtEpochMillis = 0L,
                    balances = mutableMapOf("gold" to 2L, "silver" to 50L)
                )
            )
        }

        val state = service.setNativeWalletAmount(playerData, npc(), nativeAmount = 3L, nowMillis = 42L)

        assertEquals(42L, state.lastRestockAtEpochMillis)
        assertEquals(mapOf("gold" to 3L), state.balances)
    }

    private fun emptyPlayerData(): PlayerData {
        return PlayerData(
            uuid = UUID.randomUUID(),
            completedQuests = mutableSetOf(),
            reputation = mutableMapOf(),
            npcWallets = mutableMapOf(),
            shopItemStocks = mutableMapOf(),
        )
    }

    private fun npc(walletMax: Long = 10L): NPC {
        return NPC(
            id = "merchant",
            style = "merchant",
            friendship = false,
            wallet = NpcWalletConfig(
                currencyId = "gold",
                max = walletMax,
                restockIntervalSeconds = 60L,
                restockAmount = 1L
            ),
            rootMenu = CustomMenu("root")
        )
    }
}
