@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.commands

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.screens3.Npc3QuestLog
import com.mojang.brigadier.Command
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.command.brigadier.argument.ArgumentTypes
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver
import org.bukkit.entity.Player

/**
 * The quest log ([Npc3QuestLog]): /questlog for anyone (their own), /sneakynpcs quests [player] for staff and NPC
 * commands.
 */
object QuestLogCommand {
    private val plugin get() = SneakyNPCs.getInstance()

    fun playerCommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("questlog")
        .requires { it.sender is Player }
        .executes { ctx ->
            Npc3QuestLog(plugin, ctx.source.sender as Player).open()
            Command.SINGLE_SUCCESS
        }

    fun adminCommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("quests")
        .executes { ctx ->
            (ctx.source.sender as? Player)?.let { Npc3QuestLog(plugin, it).open() }
            Command.SINGLE_SUCCESS
        }
        .then(Commands.argument("player", ArgumentTypes.player())
            .executes { ctx ->
                ctx.getArgument("player", PlayerSelectorArgumentResolver::class.java).resolve(ctx.source).forEach { Npc3QuestLog(plugin, it).open() }
                Command.SINGLE_SUCCESS
            })
}
