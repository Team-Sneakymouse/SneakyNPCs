package com.danidipp.sneakynpcs.shop

import com.danidipp.sneakynpcs.NoOpInventoryTransactionLogger
import com.danidipp.sneakynpcs.PlayerData
import com.danidipp.sneakynpcs.ShopItemLimitConfig
import com.danidipp.sneakynpcs.money.FakeEconomy
import com.danidipp.sneakynpcs.money.NpcMoney
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShopTransactionServiceTest {
    private val economy = FakeEconomy()
    private val service = ShopTransactionService(
        money = NpcMoney(economy, economy, economy),
        balanceService = BalanceService(),
        requirementService = RequirementService(),
        npcWalletService = NpcWalletService(FakeEconomy.COIN),
        shopItemStockService = ShopItemStockService(),
        inventoryTransactionLogger = NoOpInventoryTransactionLogger,
    )

    @Test
    fun `an item worth exactly 555 gold can be sold`() {
        assertEquals(false, service.exceedsSellCap(555L, FakeEconomy.GOLD, FakeEconomy.GOLD))
    }

    @Test
    fun `an item worth more than 555 gold cannot be sold`() {
        assertEquals(true, service.exceedsSellCap(556L, FakeEconomy.GOLD, FakeEconomy.GOLD))
        assertEquals(true, service.exceedsSellCap(107_000_000L, FakeEconomy.GOLD, FakeEconomy.GOLD))
    }

    @Test
    fun `silver and penny items are measured in gold`() {
        assertEquals(false, service.exceedsSellCap(27_750L, 50L, FakeEconomy.GOLD))
        assertEquals(true, service.exceedsSellCap(27_751L, 50L, FakeEconomy.GOLD))
        assertEquals(false, service.exceedsSellCap(55_555L, 1L, FakeEconomy.GOLD))
    }

    @Test
    fun `sell value keeps full amount for non-durable items`() {
        assertEquals(25L, service.calculateDurabilityAdjustedUnits(25L, 0L, 0L))
    }

    @Test
    fun `sell value is reduced by remaining durability percentage`() {
        assertEquals(75L, service.calculateDurabilityAdjustedUnits(100L, 100L, 25L))
    }

    @Test
    fun `fully broken durable items sell for zero`() {
        assertEquals(0L, service.calculateDurabilityAdjustedUnits(100L, 100L, 100L))
    }

    @Test
    fun `zero base sell value stays zero`() {
        assertEquals(0L, service.calculateDurabilityAdjustedUnits(0L, 100L, 25L))
    }

    @Test
    fun `resolve purchase quantity clamps to remaining limited stock`() {
        val playerData = emptyPlayerData()

        val resolvedQuantity = service.resolveEffectivePurchaseQuantity(
            playerData = playerData,
            npcId = "merchant",
            stockEntryId = "rootMenu/options/1/items/item-brick",
            limits = limits(maxQuantity = 5),
            requestedQuantity = 64,
            nowMillis = 0L,
        )

        assertEquals(5, resolvedQuantity)
    }

    @Test
    fun `resolve purchase quantity returns null when stock is sold out`() {
        val playerData = emptyPlayerData().apply {
            setShopItemStockState(
                "merchant",
                "rootMenu/options/1/items/item-brick",
                com.danidipp.sneakynpcs.ShopItemStockState(
                    remainingQuantity = 0,
                    lastRestockAtEpochMillis = 0L
                )
            )
        }

        val resolvedQuantity = service.resolveEffectivePurchaseQuantity(
            playerData = playerData,
            npcId = "merchant",
            stockEntryId = "rootMenu/options/1/items/item-brick",
            limits = limits(maxQuantity = 5),
            requestedQuantity = 1,
            nowMillis = 0L,
        )

        assertNull(resolvedQuantity)
    }

    @Test
    fun `resolve purchase quantity uses requested quantity for unlimited items`() {
        val resolvedQuantity = service.resolveEffectivePurchaseQuantity(
            playerData = emptyPlayerData(),
            npcId = "merchant",
            stockEntryId = "rootMenu/options/1/items/item-plank",
            limits = null,
            requestedQuantity = 1,
            nowMillis = 0L,
        )

        assertEquals(1, resolvedQuantity)
    }

    @Test
    fun `resolve purchase quantity uses restocked remaining stock for fit and pricing`() {
        val playerData = emptyPlayerData().apply {
            setShopItemStockState(
                "merchant",
                "rootMenu/options/1/items/item-brick",
                com.danidipp.sneakynpcs.ShopItemStockState(
                    remainingQuantity = 2,
                    lastRestockAtEpochMillis = 0L
                )
            )
        }

        val resolvedQuantity = service.resolveEffectivePurchaseQuantity(
            playerData = playerData,
            npcId = "merchant",
            stockEntryId = "rootMenu/options/1/items/item-brick",
            limits = limits(maxQuantity = 5, restockIntervalSeconds = 60L, restockAmount = 1),
            requestedQuantity = 64,
            nowMillis = 180_000L,
        )

        assertEquals(5, resolvedQuantity)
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

    private fun limits(
        maxQuantity: Int,
        restockIntervalSeconds: Long = 0L,
        restockAmount: Int = 0,
    ): ShopItemLimitConfig {
        return ShopItemLimitConfig(
            maxQuantity = maxQuantity,
            restockIntervalSeconds = restockIntervalSeconds,
            restockAmount = restockAmount,
        )
    }
}
