@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.commands.DragonCoinShopsCommand
import com.danidipp.sneakynpcs.commands.OpenGUI3Command
import com.danidipp.sneakynpcs.commands.QuestCommand
import com.danidipp.sneakynpcs.commands.ReputationCommand
import com.danidipp.sneakynpcs.commands.ReloadCommand
import com.danidipp.sneakynpcs.commands.WalletCommand
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands

object SneakNPCCommand {
    private const val PERMISSION = "sneakynpcs"

    val root: LiteralArgumentBuilder<CommandSourceStack> by lazy {
        val plugin = SneakyNPCs.getInstance()
        build(
            listOf(
                ReloadCommand.createCommand(),
                // NPC Screens 3 is the only NPC window (Rob, 2026-11-27); opengui3 stays as an alias
                OpenGUI3Command.createCommand("opengui"),
                OpenGUI3Command.createCommand("opengui3"),
                OpenGUI3Command.createCommand("talk", OpenGUI3Command.Page.TALK),
                OpenGUI3Command.createCommand("backissues", OpenGUI3Command.Page.BACK_ISSUES),
                OpenGUI3Command.createCommand("weedseeds", OpenGUI3Command.Page.WEED_SEEDS),
                OpenGUI3Command.createResetCommand(),
                QuestCommand.createCommand(),
                com.danidipp.sneakynpcs.commands.QuestLogCommand.adminCommand(),
                ReputationCommand.createCommand(),
                WalletCommand.createCommand(),
            ),
            DragonCoinShopsCommand(plugin.dragonCoinShops, plugin.prefix, plugin.logger).createCommand(),
        )
    }

    /** `/sneakynpcs`: the [staff] subcommands need [PERMISSION]; [shopSwitch] has its own permission and works without it. */
    internal fun build(
        staff: List<LiteralArgumentBuilder<CommandSourceStack>>,
        shopSwitch: LiteralArgumentBuilder<CommandSourceStack>,
    ): LiteralArgumentBuilder<CommandSourceStack> {
        val isStaff = { source: CommandSourceStack -> source.sender.hasPermission(PERMISSION) }
        val root = Commands.literal("sneakynpcs").requires { isStaff(it) || shopSwitch.requirement.test(it) }
        for (command in staff) {
            val own = command.requirement
            root.then(command.requires { isStaff(it) && own.test(it) })
        }
        return root.then(shopSwitch)
    }
}
