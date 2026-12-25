@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.commands

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.api.ClosedNpcs
import com.danidipp.sneakynpcs.screens3.Npc3Screen
import com.danidipp.sneakynpcs.screens3.Npc3Talk
import com.danidipp.sneakynpcs.talk.DialogueMemory
import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.command.brigadier.argument.ArgumentTypes
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * /sneakynpcs opengui <npc> [player] (also opengui3): NPC Screens 3, in SneakyRoamin's style. Works for every loaded
 * NPC; the hub rows come from its document. The other [Page]s open one part straight away:
 * /sneakynpcs talk the NPC's conversation, /sneakynpcs backissues the past Gossip Girl issues at their counter,
 * /sneakynpcs weedseeds the weed seeds of the day.
 */
object OpenGUI3Command {
    enum class Page { HUB, TALK, BACK_ISSUES, WEED_SEEDS }

    val plugin = SneakyNPCs.getInstance()

    fun createCommand(literal: String, page: Page = Page.HUB): LiteralArgumentBuilder<CommandSourceStack> {
        return Commands.literal(literal).then(Commands
            .argument("npc", StringArgumentType.word())
            .suggests { _, builder ->
                plugin.npcs.ids.sorted()
                    .filter { it.startsWith(builder.remaining, ignoreCase = true) }
                    .forEach { builder.suggest(it) }
                builder.buildFuture()
            }
            .then(Commands
                .argument("player", ArgumentTypes.player())
                .executes { ctx ->
                    val resolver = ctx.getArgument("player", PlayerSelectorArgumentResolver::class.java)
                    open(ctx.source.sender, ctx.getArgument("npc", String::class.java), resolver.resolve(ctx.source).first(), page)
                    Command.SINGLE_SUCCESS
                }
            )
            .executes { ctx ->
                val player = ctx.source.sender as? Player ?: run {
                    ctx.source.sender.sendMessage(plugin.prefix.append(Component.text("Only players can use this command for themselves", NamedTextColor.RED)))
                    return@executes Command.SINGLE_SUCCESS
                }
                open(player, ctx.getArgument("npc", String::class.java), player, page)
                Command.SINGLE_SUCCESS
            }
        )
    }

    private fun open(sender: CommandSender, typed: String, player: Player, page: Page) {
        val npc = plugin.npcs.find(typed) ?: run {
            sender.sendMessage(plugin.prefix.append(Component.text("NPC with ID '$typed' not found.", NamedTextColor.RED)))
            return
        }
        if (!ClosedNpcs.allows(npc.id, player)) return // the plugin that shut it says why
        plugin.persistenceManager.getPlayerData(player.uniqueId).whenComplete { _, throwable ->
            Bukkit.getScheduler().runTask(plugin, Runnable {
                if (!player.isOnline) return@Runnable
                if (throwable != null || !plugin.persistenceManager.dataCache.containsKey(player.uniqueId)) {
                    plugin.logger.warning("Failed to load player data for ${player.name} before opening npc3 '${npc.id}': ${throwable?.message}")
                    player.sendMessage(plugin.prefix.append(Component.text("Failed to fetch your data. Please tell Dani.", NamedTextColor.RED)))
                    return@Runnable
                }
                when (page) {
                    Page.HUB -> return@Runnable Npc3Screen(plugin, npc, player).open()
                    Page.BACK_ISSUES -> return@Runnable Npc3Screen(plugin, npc, player).openWares("Past issues", plugin.backIssues)
                    Page.WEED_SEEDS -> return@Runnable Npc3Screen(plugin, npc, player).openWares("Today's beans", plugin.dailySeeds(player))
                    Page.TALK -> Unit
                }
                val dialogue = npc.dialogue
                if (dialogue == null || !Npc3Talk(plugin, npc, player, dialogue).open()) {
                    sender.sendMessage(plugin.prefix.append(Component.text("${npc.id} has no dialogue, or none of its entries opens.", NamedTextColor.RED)))
                }
            })
        }
    }

    /** /sneakynpcs talkreset [player] [npc]: forgets once-only answers and lines heard (and, with no npc, flags) for testing. */
    fun createResetCommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("talkreset")
        .executes { ctx ->
            val player = ctx.source.sender as? Player ?: return@executes Command.SINGLE_SUCCESS
            reset(player, player, null)
            Command.SINGLE_SUCCESS
        }
        .then(Commands.argument("player", ArgumentTypes.player())
            .executes { ctx ->
                reset(ctx.source.sender, ctx.getArgument("player", PlayerSelectorArgumentResolver::class.java).resolve(ctx.source).first(), null)
                Command.SINGLE_SUCCESS
            }
            .then(Commands.argument("npc", StringArgumentType.word())
                .executes { ctx ->
                    reset(ctx.source.sender, ctx.getArgument("player", PlayerSelectorArgumentResolver::class.java).resolve(ctx.source).first(), ctx.getArgument("npc", String::class.java))
                    Command.SINGLE_SUCCESS
                }))

    private fun reset(sender: CommandSender, player: Player, npc: String?) {
        val gone = DialogueMemory.reset(player, npc)
        sender.sendMessage(plugin.prefix.append(Component.text("Forgot $gone talk memories of ${player.name}'s current character" + (npc?.let { " with $it" } ?: ""), NamedTextColor.GREEN)))
    }
}
