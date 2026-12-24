@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.commands

import com.danidipp.sneakynpcs.SneakNPCCommand
import com.danidipp.sneakynpcs.shop.DragonCoinShops
import com.danidipp.sneakynpcs.shop.FakeGlobals
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.exceptions.CommandSyntaxException
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import java.lang.reflect.Proxy
import java.util.logging.Logger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import net.kyori.adventure.text.Component
import org.bukkit.command.CommandSender
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock

class DragonCoinShopsCommandTest {
    private val globals = FakeGlobals()
    private val shops = DragonCoinShops { globals }
    private val dispatcher = CommandDispatcher<CommandSourceStack>()
    private lateinit var server: ServerMock
    private var staffRuns = 0

    @BeforeTest
    fun setUp() {
        server = MockBukkit.mock()
        val staff = Commands.literal("reload").executes { ++staffRuns }
        val switch = DragonCoinShopsCommand(shops, Component.empty(), Logger.getAnonymousLogger()).createCommand()
        dispatcher.root.addChild(SneakNPCCommand.build(listOf(staff), switch).build())
    }

    @AfterTest
    fun tearDown() = MockBukkit.unmock()

    private fun run(sender: CommandSender, command: String) {
        val source = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(CommandSourceStack::class.java)) { _, method, _ ->
            if (method.name == "getSender") sender else error("${method.name} is not used")
        } as CommandSourceStack
        dispatcher.execute(command, source)
    }

    private fun player(vararg permissions: Pair<String, Boolean>): PlayerMock = server.addPlayer().also { player ->
        val attachment = player.addAttachment(MockBukkit.createMockPlugin())
        permissions.forEach { (permission, value) -> attachment.setPermission(permission, value) }
    }

    @Test
    fun `the console switches them, and on and off never flip the wrong way`() {
        val console = server.consoleSender
        repeat(2) { run(console, "sneakynpcs dragoncoinshops off"); assertFalse(shops.open) }
        run(console, "sneakynpcs dragoncoinshops")
        run(console, "sneakynpcs dragoncoinshops status")
        assertFalse(shops.open, "asking changes nothing")
        repeat(2) { run(console, "sneakynpcs dragoncoinshops on"); assertTrue(shops.open) }
        run(console, "sneakynpcs dragoncoinshops toggle")
        assertFalse(shops.open)
    }

    @Test
    fun `its own permission is enough for it, and for nothing else`() {
        val admin = player("sneakynpcs.dragoncoinshops" to true)
        run(admin, "sneakynpcs dragoncoinshops off")
        assertFalse(shops.open)
        assertFailsWith<CommandSyntaxException> { run(admin, "sneakynpcs reload") }
        assertEquals(0, staffRuns)
    }

    @Test
    fun `without its permission nobody switches them, also with the permission for the rest`() {
        val staff = player("sneakynpcs" to true, "sneakynpcs.dragoncoinshops" to false)
        run(staff, "sneakynpcs reload")
        assertEquals(1, staffRuns)
        for (sender in listOf(staff, player())) {
            assertFailsWith<CommandSyntaxException> { run(sender, "sneakynpcs dragoncoinshops off") }
        }
        assertTrue(shops.open)
    }
}
