package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.menus.BankMenu
import com.danidipp.sneakynpcs.menus.CustomMenu
import com.danidipp.sneakynpcs.menus.ExternalMenu
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.NPCQuestCommandReward
import com.danidipp.sneakynpcs.menus.NPCMenu
import com.danidipp.sneakynpcs.menus.NPCQuest
import com.danidipp.sneakynpcs.menus.NPCQuestHint
import com.danidipp.sneakynpcs.menus.NPCQuestItem
import com.danidipp.sneakynpcs.menus.NPCQuestItemReward
import com.danidipp.sneakynpcs.menus.NPCQuestReputationReward
import com.danidipp.sneakynpcs.menus.NPCQuestReward
import com.danidipp.sneakynpcs.menus.NPCQuestVariableOperation
import com.danidipp.sneakynpcs.menus.NPCQuestVariableReward
import com.danidipp.sneakynpcs.menus.NPCQuestSkippedReward
import com.danidipp.sneakynpcs.menus.NPCQuestMoneyReward
import com.danidipp.sneakynpcs.menus.QuestMenu
import com.danidipp.sneakynpcs.menus.SelectionMenu
import com.danidipp.sneakynpcs.menus.ShopMenu
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.menus.TailorButtonConfig
import com.danidipp.sneakynpcs.menus.TailorMenu
import com.danidipp.sneakynpcs.menus.TaxesMenu
import com.danidipp.sneakynpcs.money.MoneyVariables
import com.danidipp.sneakynpcs.money.TypedMoney
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.ShopPrices
import com.danidipp.sneakynpcs.shop.ShopDiscount
import com.danidipp.sneakynpcs.shop.applyTo
import com.danidipp.sneakynpcs.shop.VariableShopRequirement
import com.danidipp.sneakynpcs.shop.ShopItemRequirement
import com.danidipp.sneakynpcs.shop.ReputationShopRequirement
import com.nisovin.magicspells.MagicSpells
import com.sneakyitems.util.magicitems.MagicItem
import com.sneakyitems.util.magicitems.MagicItems
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.NamespacedKey
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.persistence.PersistentDataType
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException
import java.util.concurrent.CompletableFuture

data class ConfigErrorInfo(
    val sourceId: String,
    val title: Component,
    val errors: List<Component>,
    val exception: Exception? = null,
) {
    fun asComponent(): Component {
        val lines = mutableListOf(title)
        lines.addAll(errors)
        return Component.join(JoinConfiguration.newlines(), lines)
    }
}

/** Result of a config load: NPCs that loaded, NPCs that failed, and warnings that did not fail an NPC. */
data class ConfigLoadResult(
    val configs: MutableMap<String, NPC>,
    val errors: List<ConfigErrorInfo>,
    val warnings: List<ConfigErrorInfo>,
)

class ConfigValidationException(
    val validationErrors: List<ConfigErrorInfo>,
    message: String,
) : IllegalStateException(message)

internal fun unwrapAsyncThrowable(throwable: Throwable?): Throwable? {
    var current = throwable ?: return null
    while (current is CompletionException || current is ExecutionException) {
        current = current.cause ?: break
    }
    return current
}

internal const val maxQuestItems = 10

private fun validationTitle(subject: String, location: String? = null): Component {
    val parts = mutableListOf<Component>(
        Component.text("[Config] ", NamedTextColor.DARK_GRAY),
        Component.text(subject, NamedTextColor.GOLD)
    )
    if (location != null) {
        parts.add(Component.text(" @ ", NamedTextColor.DARK_GRAY))
        parts.add(Component.text(location, NamedTextColor.YELLOW))
    }
    parts.add(Component.text(" failed", NamedTextColor.RED))
    return Component.join(JoinConfiguration.noSeparators(), parts)
}

private fun warningTitle(subject: String, location: String): Component {
    return Component.join(
        JoinConfiguration.noSeparators(),
        Component.text("[Config] ", NamedTextColor.DARK_GRAY),
        Component.text(subject, NamedTextColor.GOLD),
        Component.text(" @ ", NamedTextColor.DARK_GRAY),
        Component.text(location, NamedTextColor.YELLOW),
        Component.text(" has warnings", NamedTextColor.YELLOW),
    )
}

/** A config problem that is reported but does not fail the NPC. */
internal fun validationWarningDetail(path: String, message: String): Component {
    return Component.join(
        JoinConfiguration.noSeparators(),
        Component.text(" - ", NamedTextColor.YELLOW),
        Component.text(path, NamedTextColor.YELLOW),
        Component.text(": ", NamedTextColor.DARK_GRAY),
        Component.text(message, NamedTextColor.GRAY),
    )
}

private fun validationDetail(path: String, message: String): Component {
    val parts = mutableListOf<Component>(
        Component.text(" - ", NamedTextColor.RED)
    )
    if (path.isNotBlank()) {
        parts.add(Component.text(path, NamedTextColor.YELLOW))
        parts.add(Component.text(": ", NamedTextColor.DARK_GRAY))
    }
    parts.add(Component.text(message, NamedTextColor.GRAY))
    return Component.join(JoinConfiguration.noSeparators(), parts)
}

private fun describeConfigValue(value: Any?): String = when (value) {
    null -> "null"
    is ConfigurationSection -> "ConfigurationSection(path='${value.currentPath}', keys=[${value.getKeys(false).sorted().joinToString(", ")}])"
    is Map<*, *> -> "Map(keys=[${value.keys.filterIsInstance<String>().sorted().joinToString(", ")}])"
    is List<*> -> "List(size=${value.size})"
    is String -> "String('$value')"
    else -> "${value::class.simpleName}($value)"
}

internal fun parseShopRequirementConfig(
    requirementYaml: Map<*, *>,
    path: String,
    hasVariable: (String) -> Boolean,
): Pair<ShopItemRequirement?, List<Component>> {
    val errors = ValidationErrors()
    val allowedKeys = setOf("variable", "min", "reputation", "hideOffer")
    val unknownKeys = requirementYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown requirement keys ${unknownKeys.joinToString(", ")}")
    }

    val configuredTypes = listOf("variable", "reputation").count(requirementYaml::containsKey)
    if (configuredTypes != 1) {
        errors.add(path, "Requirement must define exactly one of 'variable' or 'reputation'")
        return Pair(null, errors.toList())
    }

    val reputationRaw = requirementYaml["reputation"]
    if (requirementYaml.containsKey("reputation")) {
        if (requirementYaml.containsKey("min")) {
            errors.add("$path.min", "Not allowed for a reputation requirement")
        }
        val minimum = (reputationRaw as? Number)?.toDouble()
        when {
            minimum == null -> errors.add("$path.reputation", "Missing or invalid field")
            !minimum.isFinite() -> errors.add("$path.reputation", "Must be finite")
            minimum < 0.0 -> errors.add("$path.reputation", "Must be >= 0")
        }
        if (!errors.isEmpty()) return Pair(null, errors.toList())

        val hideOffer = when (val hideOfferRaw = requirementYaml["hideOffer"]) {
            null -> false
            is Boolean -> hideOfferRaw
            else -> {
                errors.add("$path.hideOffer", "Must be a boolean")
                false
            }
        }
        return Pair(ReputationShopRequirement(requireNotNull(minimum), hideOffer), errors.toList())
    }

    val variableName = requirementYaml["variable"] as? String
    if (variableName.isNullOrBlank()) {
        errors.add("$path.variable", "Missing or invalid field")
        return Pair(null, errors.toList())
    }
    if (!hasVariable(variableName)) {
        errors.add("$path.variable", "Unknown MagicVariable '$variableName'")
        return Pair(null, errors.toList())
    }

    val min = when (val minRaw = requirementYaml["min"]) {
        is Int -> minRaw
        is String -> minRaw.toIntOrNull()
        is Number -> minRaw.toInt()
        else -> null
    }
    if (min == null) {
        errors.add("$path.min", "Missing or invalid field")
        return Pair(null, errors.toList())
    }

    val hideOffer = when (val hideOfferRaw = requirementYaml["hideOffer"]) {
        null -> false
        is Boolean -> hideOfferRaw
        else -> {
            errors.add("$path.hideOffer", "Must be a boolean")
            false
        }
    }

    return Pair(VariableShopRequirement(variableName, min, hideOffer), errors.toList())
}

internal fun validateQuestItemCount(items: List<*>, path: String): List<Component> {
    if (items.size <= maxQuestItems) return emptyList()
    return listOf(validationDetail(path, "May contain at most $maxQuestItems items"))
}

internal data class ExternalMenuConfigResult(
    val action: ExternalMenuAction?,
    val errors: List<Component>,
    val warnings: List<Component>,
)

// An unknown spell is a warning, not an error: MagicSpells may have it disabled for now, and the menu
// looks the spell up again on every click (see ExternalMenu).
internal fun parseExternalMenuConfig(
    menuYaml: Map<*, *>,
    path: String,
    spellLookup: (String) -> Any?,
): ExternalMenuConfigResult {
    val errors = ValidationErrors()
    val warnings = mutableListOf<Component>()
    val allowedKeys = setOf("type", "magicspell", "command")
    val unknownKeys = menuYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown external menu keys ${unknownKeys.joinToString(", ")}")
    }

    if (listOf("magicspell", "command").count(menuYaml::containsKey) != 1) {
        errors.add(path, "External menu must define exactly one of 'magicspell' or 'command'")
        return ExternalMenuConfigResult(null, errors.toList(), warnings)
    }

    if (menuYaml.containsKey("command")) {
        val command = menuYaml["command"] as? String
        when {
            command == null -> errors.add("$path.command", "Missing or invalid field")
            command.isBlank() -> errors.add("$path.command", "Cannot be blank")
            else -> return ExternalMenuConfigResult(ExternalMenuAction.ConsoleCommand(command), errors.toList(), warnings)
        }
        return ExternalMenuConfigResult(null, errors.toList(), warnings)
    }

    val magicSpellId = menuYaml["magicspell"] as? String ?: run {
        errors.add("$path.magicspell", "Missing or invalid field")
        return ExternalMenuConfigResult(null, errors.toList(), warnings)
    }
    if (magicSpellId.isBlank()) {
        errors.add("$path.magicspell", "Cannot be blank")
        return ExternalMenuConfigResult(null, errors.toList(), warnings)
    }
    if (spellLookup(magicSpellId) == null) {
        warnings.add(
            validationWarningDetail(
                "$path.magicspell",
                "Unknown MagicSpell internal spell id '$magicSpellId'. The option does nothing until MagicSpells has this spell."
            )
        )
    }

    return ExternalMenuConfigResult(ExternalMenuAction.MagicSpell(magicSpellId), errors.toList(), warnings)
}

internal fun parseTailorMenuConfig(
    menuYaml: Map<*, *>,
    path: String,
    hasCurrency: (String) -> Boolean,
): Pair<TailorMenu?, List<Component>> {
    val errors = ValidationErrors()
    val allowedKeys = setOf("type", "shirt", "pants", "both")
    val unknownKeys = menuYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown tailor menu keys ${unknownKeys.joinToString(", ")}")
    }

    val (shirt, shirtErrors) = parseTailorButtonConfig(menuYaml["shirt"], "$path.shirt", hasCurrency)
    val (pants, pantsErrors) = parseTailorButtonConfig(menuYaml["pants"], "$path.pants", hasCurrency)
    val (both, bothErrors) = parseTailorButtonConfig(menuYaml["both"], "$path.both", hasCurrency)
    errors.addAll(shirtErrors)
    errors.addAll(pantsErrors)
    errors.addAll(bothErrors)

    if (errors.isNotEmpty()) {
        return Pair(null, errors.toList())
    }

    return Pair(TailorMenu(shirt = shirt!!, pants = pants!!, both = both!!), errors.toList())
}

internal fun parseTailorButtonConfig(
    rawButton: Any?,
    path: String,
    hasCurrency: (String) -> Boolean,
): Pair<TailorButtonConfig?, List<Component>> {
    val errors = ValidationErrors()
    val buttonYaml = when (rawButton) {
        is Map<*, *> -> rawButton
        is ConfigurationSection -> rawButton.getValues(false)
        else -> null
    } ?: run {
        errors.add(path, "Missing or invalid section")
        return Pair(null, errors.toList())
    }

    val allowedKeys = setOf("title", "lore", "priceCurrency", "priceAmount")
    val unknownKeys = buttonYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown tailor button keys ${unknownKeys.joinToString(", ")}")
    }

    val title = buttonYaml["title"] as? String
    if (title.isNullOrBlank()) {
        errors.add("$path.title", "Missing or invalid field")
    }

    val lore = when (val rawLore = buttonYaml["lore"]) {
        is List<*> -> buildList {
            for ((index, entry) in rawLore.withIndex()) {
                when (entry) {
                    is String -> add(entry)
                    else -> errors.add("$path.lore[$index]", "Invalid field. Expected string, got ${describeConfigValue(entry)}")
                }
            }
        }
        null -> {
            errors.add("$path.lore", "Missing or invalid field")
            emptyList()
        }
        else -> {
            errors.add("$path.lore", "Invalid field. Expected list, got ${describeConfigValue(rawLore)}")
            emptyList()
        }
    }

    val priceCurrency = buttonYaml["priceCurrency"] as? String
    if (priceCurrency.isNullOrBlank()) {
        errors.add("$path.priceCurrency", "Missing or invalid field")
    } else if (!hasCurrency(priceCurrency)) {
        errors.add("$path.priceCurrency", "Unknown currency '$priceCurrency'")
    }

    val priceAmount = when (val rawAmount = buttonYaml["priceAmount"]) {
        is Int -> rawAmount
        is Number -> rawAmount.toInt()
        else -> null
    }
    if (priceAmount == null) {
        errors.add("$path.priceAmount", "Missing or invalid field")
    } else if (priceAmount <= 0) {
        errors.add("$path.priceAmount", "Must be > 0")
    }

    if (errors.isNotEmpty()) {
        return Pair(null, errors.toList())
    }

    return Pair(
        TailorButtonConfig(
            title = title!!,
            lore = lore,
            price = ShopPrice(currencyId = priceCurrency!!, amount = priceAmount!!),
        ),
        errors.toList()
    )
}

/**
 * Parses a bank menu. It has no settings: `gates` and `noteDepositRegion` from older NPC files still load and mean
 * nothing (no bank feature is unlocked by a skill, and right-clicking a note no longer deposits it).
 */
internal fun parseBankMenuSettings(
    menuYaml: Map<*, *>,
    path: String,
): Pair<BankMenu?, List<Component>> {
    val errors = ValidationErrors()
    val allowedKeys = setOf("type", "gates", "noteDepositRegion")
    val unknownKeys = menuYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown bank menu keys ${unknownKeys.joinToString(", ")}")
    }
    if (errors.isNotEmpty()) return Pair(null, errors.toList())
    return Pair(BankMenu(), errors.toList())
}

private fun asConfigMap(value: Any?): Map<*, *>? {
    return when (value) {
        is Map<*, *> -> value
        is ConfigurationSection -> value.getValues(false)
        else -> null
    }
}

private fun parseLongValue(raw: Any?): Long? = when (raw) {
    is Int -> raw.toLong()
    is Long -> raw
    is String -> raw.toLongOrNull()
    is Number -> raw.toLong()
    else -> null
}

private fun parseIntValue(raw: Any?): Int? = when (raw) {
    is Int -> raw
    is Long -> raw.toInt()
    is String -> raw.toIntOrNull()
    is Number -> raw.toInt()
    else -> null
}

private fun parseDoubleValue(raw: Any?): Double? = when (raw) {
    is Double -> raw
    is Float -> raw.toDouble()
    is Int -> raw.toDouble()
    is Long -> raw.toDouble()
    is String -> raw.toDoubleOrNull()
    is Number -> raw.toDouble()
    else -> null
}

private fun menuTree(menu: NPCMenu): List<NPCMenu> = listOf(menu) + menu.childMenus().flatMap(::menuTree)

private fun questsOf(menu: NPCMenu): List<NPCQuest> = menuTree(menu).filterIsInstance<QuestMenu>().flatMap { it.quests }

/** Whether [reward] still names an old money variable and is paid through the economy (a plain add of a whole amount). */
internal fun paysOldMoney(reward: NPCQuestReward): Boolean =
    reward is NPCQuestVariableReward && MoneyVariables.isMoney(reward.variableName)

/** The one reload line, at info, for every quest reward that still names an old money variable. */
internal fun oldMoneyRewardsNote(rewards: Int, files: Int): String =
    "$rewards quest rewards in $files NPC files still name an old money variable; they are paid through the economy " +
        "(coins into the wallet, the rest into the bank). The typed form is " +
        TypedMoney.money("dragoncoins", null, 300, json = false) + ", for coin " + TypedMoney.money("coin", "gold", 5, json = false) + "."

/**
 * An NPC's till (`wallet:`). Its currency must be a coin unit for the NPC to buy from players; a till in anything else
 * (SneakySneakymon's `red_gems`) loads with buying switched off and a warning, so the rest of the NPC still works.
 */
internal fun parseWalletConfig(
rawWallet: Any?,
errors: ValidationErrors,
warnings: MutableList<Component>,
isCoinUnit: (String) -> Boolean,
): NpcWalletConfig? {
    val walletYaml = asConfigMap(rawWallet) ?: run {
        errors.add("wallet", "Missing or invalid section")
        return null
    }

    val allowedKeys = setOf("currency", "max", "restockInterval", "restockAmount")
    val unknownKeys = walletYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add("wallet", "Unknown wallet keys ${unknownKeys.joinToString(", ")}")
    }

    val currencyId = (walletYaml["currency"] as? String)?.takeIf { it.isNotBlank() }
    if (currencyId == null) {
        errors.add("wallet.currency", "Missing or invalid field")
    }
    val buys = currencyId != null && isCoinUnit(currencyId)
    if (currencyId != null && !buys) {
        warnings += validationWarningDetail(
            "wallet.currency",
            "'$currencyId' is not a coin unit (penny, silver or gold): this NPC buys nothing from players",
        )
    }

    val max = parseLongValue(walletYaml["max"])
    if (max == null) {
        errors.add("wallet.max", "Missing or invalid field")
    } else if (max <= 0L) {
        errors.add("wallet.max", "Must be > 0")
    }

    val restockInterval = parseLongValue(walletYaml["restockInterval"])
    if (restockInterval == null) {
        errors.add("wallet.restockInterval", "Missing or invalid field")
    } else if (restockInterval < 0L) {
        errors.add("wallet.restockInterval", "Must be >= 0")
    }

    val restockAmount = parseLongValue(walletYaml["restockAmount"])
    if (restockAmount == null) {
        errors.add("wallet.restockAmount", "Missing or invalid field")
    } else if (restockAmount < 0L) {
        errors.add("wallet.restockAmount", "Must be >= 0")
    }

    if (restockAmount != null && restockAmount > 0L && (restockInterval == null || restockInterval <= 0L)) {
        errors.add("wallet.restockInterval", "Must be > 0 when 'restockAmount' is > 0")
    }

    if (currencyId == null || max == null || max <= 0L || restockInterval == null || restockInterval < 0L || restockAmount == null || restockAmount < 0L) {
        return null
    }

    return NpcWalletConfig(
        currencyId = currencyId,
        max = max,
        restockIntervalSeconds = restockInterval,
        restockAmount = restockAmount,
        buys = buys,
    )
}

internal fun currentShopDate(): LocalDate = LocalDate.now(ZoneOffset.ofHours(-7))

internal fun parseQuestMenuQuestRewardsConfig(
    rawRewards: Any?,
    path: String,
    itemLookup: (String) -> MagicItem?,
    hasVariable: (String) -> Boolean,
    knowsUnit: (currency: String, unit: String) -> Boolean = { _, _ -> true },
): Pair<List<NPCQuestReward>, List<Component>> {
    val errors = ValidationErrors()
    val rewardsYaml = rawRewards as? List<*> ?: run {
        errors.add(path, "Missing or invalid field")
        return Pair(emptyList(), errors.toList())
    }
    if (rewardsYaml.isEmpty()) {
        errors.add(path, "List is empty")
        return Pair(emptyList(), errors.toList())
    }

    val rewards = mutableListOf<NPCQuestReward>()
    for ((rewardIndex, rewardEntry) in rewardsYaml.withIndex()) {
        val rewardMap = asConfigMap(rewardEntry)
        if (rewardMap == null) {
            errors.add("$path[$rewardIndex]", "Reward must be an object, got ${describeConfigValue(rewardEntry)}")
            continue
        }
        val (reward, rewardErrors) = parseQuestMenuQuestRewardConfig(
            rewardYaml = rewardMap,
            path = "$path[$rewardIndex]",
            itemLookup = itemLookup,
            hasVariable = hasVariable,
            knowsUnit = knowsUnit,
        )
        errors.addAll(rewardErrors)
        if (reward != null) rewards.add(reward)
    }

    return Pair(rewards, errors.toList())
}

internal fun parseQuestMenuQuestRewardConfig(
    rewardYaml: Map<*, *>,
    path: String,
    itemLookup: (String) -> MagicItem?,
    hasVariable: (String) -> Boolean,
    knowsUnit: (currency: String, unit: String) -> Boolean = { _, _ -> true },
): Pair<NPCQuestReward?, List<Component>> {
    val errors = ValidationErrors()
    val hasItem = rewardYaml["item"] != null
    val hasMoney = rewardYaml["currency"] != null
    val hasVariableKey = rewardYaml["variable"] != null
    val hasReputation = rewardYaml["reputation"] != null
    val hasCommand = rewardYaml["command"] != null

    if (listOf(hasItem, hasVariableKey, hasReputation, hasCommand, hasMoney).count { it } != 1) {
        errors.add(path, "Reward must define exactly one of 'item', 'currency', 'variable', 'reputation', or 'command'")
        return Pair(null, errors.toList())
    }

    return if (hasMoney) {
        parseQuestMenuQuestMoneyRewardConfig(rewardYaml, path, knowsUnit)
    } else if (hasItem) {
        parseQuestMenuQuestItemRewardConfig(rewardYaml, path, itemLookup)
    } else if (hasVariableKey) {
        parseQuestMenuQuestVariableRewardConfig(rewardYaml, path, hasVariable)
    } else if (hasReputation) {
        parseQuestMenuQuestReputationRewardConfig(rewardYaml, path)
    } else {
        parseQuestMenuQuestCommandRewardConfig(rewardYaml, path)
    }
}

private fun parseQuestMenuQuestItemRewardConfig(
    rewardYaml: Map<*, *>,
    path: String,
    itemLookup: (String) -> MagicItem?,
): Pair<NPCQuestReward?, List<Component>> {
    val errors = ValidationErrors()
    val allowedKeys = setOf("item", "amount")
    val unknownKeys = rewardYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown quest reward item keys ${unknownKeys.joinToString(", ")}")
    }

    val itemId = rewardYaml["item"] as? String
    if (itemId.isNullOrBlank()) {
        errors.add("$path.item", "Missing or invalid field")
    }
    val magicItem = itemId?.takeIf { it.isNotBlank() }?.let { id ->
        itemLookup(id) ?: run {
            errors.add("$path.item", "Magic item '$id' not found")
            null
        }
    }

    val amount = parseIntValue(rewardYaml["amount"])
    if (amount == null) {
        errors.add("$path.amount", "Missing or invalid field")
    } else if (amount <= 0) {
        errors.add("$path.amount", "Must be > 0")
    }

    if (errors.isNotEmpty() || magicItem == null || amount == null || amount <= 0) {
        return Pair(null, errors.toList())
    }
    return Pair(NPCQuestItemReward(magicItem = magicItem, amount = amount), errors.toList())
}

private fun parseQuestMenuQuestVariableRewardConfig(
    rewardYaml: Map<*, *>,
    path: String,
    hasVariable: (String) -> Boolean,
): Pair<NPCQuestReward?, List<Component>> {
    val errors = ValidationErrors()
    val allowedKeys = setOf("variable", "operation", "amount")
    val unknownKeys = rewardYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown quest reward variable keys ${unknownKeys.joinToString(", ")}")
    }

    val variableName = rewardYaml["variable"] as? String
    if (variableName.isNullOrBlank()) {
        errors.add("$path.variable", "Missing or invalid field")
    } else if (!MoneyVariables.isMoney(variableName) && !hasVariable(variableName)) {
        errors.add("$path.variable", "Unknown MagicVariable '$variableName'")
    }

    val operation = when (val rawOperation = rewardYaml["operation"]) {
        "set" -> NPCQuestVariableOperation.SET
        "add" -> NPCQuestVariableOperation.ADD
        "subtract" -> NPCQuestVariableOperation.SUBTRACT
        else -> {
            errors.add("$path.operation", "Unknown variable operation '$rawOperation'. Expected one of: set, add, subtract")
            null
        }
    }

    val amount = parseDoubleValue(rewardYaml["amount"])
    if (amount == null) {
        errors.add("$path.amount", "Missing or invalid field")
    }

    if (errors.isNotEmpty() || variableName.isNullOrBlank() || operation == null || amount == null) {
        return Pair(null, errors.toList())
    }
    // An old money variable is paid through SneakyEconomy now: it can only be added to, in whole units above zero. Any other use
    // is skipped with a warning, so one such line doesn't take the whole NPC out.
    if (MoneyVariables.isMoney(variableName) && (operation != NPCQuestVariableOperation.ADD || amount <= 0 || amount % 1.0 != 0.0)) {
        return Pair(
            NPCQuestSkippedReward(
                "variable: $variableName, operation: ${operation.name.lowercase()}, amount: $amount",
                "skipped: '$variableName' is money now; write the payment as " +
                    MoneyVariables.typed(variableName, maxOf(1L, amount.toLong()), json = false),
            ),
            errors.toList(),
        )
    }
    return Pair(
        NPCQuestVariableReward(variableName = variableName, operation = operation, amount = amount),
        errors.toList(),
    )
}

private fun parseQuestMenuQuestReputationRewardConfig(
    rewardYaml: Map<*, *>,
    path: String,
): Pair<NPCQuestReward?, List<Component>> {
    val errors = ValidationErrors()
    val allowedKeys = setOf("reputation")
    val unknownKeys = rewardYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown quest reward reputation keys ${unknownKeys.joinToString(", ")}")
    }

    val amount = parseDoubleValue(rewardYaml["reputation"])
    if (amount == null) {
        errors.add("$path.reputation", "Missing or invalid field")
    } else if (amount < 0.0) {
        errors.add("$path.reputation", "Must be >= 0")
    }

    if (errors.isNotEmpty() || amount == null || amount < 0.0) {
        return Pair(null, errors.toList())
    }
    return Pair(NPCQuestReputationReward(amount = amount), errors.toList())
}

/**
 * A typed money reward (`currency: coin, unit: gold, amount: 5`; `currency: dragoncoins, amount: 300`), paid through the
 * economy from `world/sneakynpcs:quest` into the wallet (coin) or the bank (a player currency).
 */
private fun parseQuestMenuQuestMoneyRewardConfig(
    rewardYaml: Map<*, *>,
    path: String,
    knowsUnit: (currency: String, unit: String) -> Boolean,
): Pair<NPCQuestReward?, List<Component>> {
    val errors = ValidationErrors()
    val unknownKeys = rewardYaml.keys.filterIsInstance<String>().filterNot { it in setOf("currency", "unit", "amount") }
    if (unknownKeys.isNotEmpty()) errors.add(path, "Unknown quest reward money keys ${unknownKeys.joinToString(", ")}")
    val currency = (rewardYaml["currency"] as? String)?.takeIf { it.isNotBlank() }
    val unit = (rewardYaml["unit"] as? String)?.takeIf { it.isNotBlank() } ?: currency
    if (currency == null) {
        errors.add("$path.currency", "Missing or invalid field")
    } else if (!knowsUnit(currency, unit!!)) {
        errors.add("$path.unit", "Currency '$currency' has no unit '$unit' (coin needs a unit: penny, silver or gold)")
    }
    val amount = parseDoubleValue(rewardYaml["amount"])
    if (amount == null || amount <= 0 || amount % 1.0 != 0.0) errors.add("$path.amount", "Must be a whole number > 0")
    if (errors.isNotEmpty() || unit == null || amount == null) return Pair(null, errors.toList())
    return Pair(NPCQuestMoneyReward(unit = unit, amount = amount.toLong()), errors.toList())
}

private fun parseQuestMenuQuestCommandRewardConfig(
    rewardYaml: Map<*, *>,
    path: String,
): Pair<NPCQuestReward?, List<Component>> {
    val errors = ValidationErrors()
    val allowedKeys = setOf("command", "asConsole")
    val unknownKeys = rewardYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown quest reward command keys ${unknownKeys.joinToString(", ")}")
    }

    val command = rewardYaml["command"] as? String
    if (command.isNullOrBlank()) {
        errors.add("$path.command", "Missing or invalid field")
    }

    val asConsole = when (val rawAsConsole = rewardYaml["asConsole"]) {
        null -> false
        is Boolean -> rawAsConsole
        else -> {
            errors.add("$path.asConsole", "Must be a boolean")
            false
        }
    }

    if (errors.isNotEmpty() || command.isNullOrBlank()) {
        return Pair(null, errors.toList())
    }
    return Pair(NPCQuestCommandReward(command = command, asConsole = asConsole), errors.toList())
}

internal fun validateShopItemIdForStockPersistence(itemId: String): String? {
    if (itemId.contains('.')) {
        return "Magic item id may not contain '.'"
    }
    return null
}

private val STACKED_BLOCKS = listOf("_sign", "_fence", "_fence_gate", "_trapdoor")

/**
 * Whether a shop sells [itemId] by the stack when its entry doesn't say `buyStacks`: signs, fences, gates and trapdoors
 * do, like the blocks they match. Doors and other pricier things stay one at a time.
 */
internal fun stacksByDefault(itemId: String): Boolean =
    itemId.startsWith("item-block-") && STACKED_BLOCKS.any(itemId::endsWith)

internal fun buildShopStockEntryId(path: String, itemId: String): String {
    val normalizedPath = normalizeConfigPath(path)
    val lastSeparatorIndex = normalizedPath.lastIndexOf('/')
    if (lastSeparatorIndex == -1) {
        return itemId
    }
    return normalizedPath.substring(0, lastSeparatorIndex + 1) + itemId
}

internal fun buildShopOfferId(npcId: String, shopMenuPath: String, itemId: String): String {
    return "$npcId:${normalizeConfigPath(shopMenuPath)}:$itemId"
}

private fun normalizeConfigPath(path: String): String = path
    .replace(".", "/")
    .replace(Regex("\\[(\\d+)]"), "/$1")

internal fun parseShopStoredPriceAmount(
    amountRaw: String?,
    path: String,
    itemId: String,
    pdcKeyName: String,
): Pair<Int?, List<Component>> {
    if (amountRaw == null) {
        return Pair(
            null,
            listOf(validationDetail("$path.price.amount", "Missing price amount PDC '$pdcKeyName' on '$itemId'"))
        )
    }

    val amount = amountRaw.toIntOrNull() ?: return Pair(
        null,
        listOf(validationDetail("$path.price.amount", "Invalid price amount '$amountRaw' on '$itemId' (expected integer string)"))
    )

    if (amount < 0) {
        return Pair(
            null,
            listOf(validationDetail("$path.price.amount", "Must be >= 0 (got $amount)"))
        )
    }

    return Pair(amount, emptyList())
}

/** Parses a shop item's `price: { currency, amount }`, which replaces the item's stored value as its buying price. */
internal fun parseShopConfiguredPrice(
    rawPrice: Any?,
    path: String,
    hasCurrency: (String) -> Boolean,
): Pair<ShopPrice?, List<Component>> {
    val priceMap = rawPrice as? Map<*, *>
        ?: return Pair(null, listOf(validationDetail(path, "Must be an object with currency and amount")))
    val errors = mutableListOf<Component>()
    val unknownKeys = priceMap.keys.map { it.toString() }.filterNot { it == "currency" || it == "amount" }
    if (unknownKeys.isNotEmpty()) {
        errors.add(validationDetail(path, "Unknown price keys ${unknownKeys.joinToString(", ")}"))
    }
    val currencyId = (priceMap["currency"] as? String)?.takeIf { it.isNotBlank() }
    if (currencyId == null) {
        errors.add(validationDetail("$path.currency", "Missing or invalid field"))
    } else if (!hasCurrency(currencyId)) {
        errors.add(validationDetail("$path.currency", "Unknown currency '$currencyId'"))
    }
    val amount = (priceMap["amount"] as? Int)
    if (amount == null) {
        errors.add(validationDetail("$path.amount", "Missing or invalid field (expected a whole number)"))
    } else if (amount < 0) {
        errors.add(validationDetail("$path.amount", "Must be >= 0 (got $amount)"))
    }
    if (errors.isNotEmpty() || currencyId == null || amount == null) return Pair(null, errors)
    return Pair(ShopPrice(currencyId = currencyId, amount = amount), emptyList())
}

/**
 * Parses a shop item's `discount`: `{ percent: 25 }` takes 25% off, `{ price: 40 }` sells it for 40 of the regular
 * price's currency. Exactly one of the two; a reduced price must be below the regular price, and a percent needs a
 * regular price above 0.
 */
internal fun parseShopDiscountConfig(
    rawDiscount: Any?,
    path: String,
    regular: ShopPrice,
): Pair<ShopDiscount?, List<Component>> {
    val discountMap = rawDiscount as? Map<*, *>
        ?: return Pair(null, listOf(validationDetail(path, "Must be an object with percent or price")))
    val errors = mutableListOf<Component>()
    val unknownKeys = discountMap.keys.map { it.toString() }.filterNot { it == "percent" || it == "price" }
    if (unknownKeys.isNotEmpty()) {
        errors.add(validationDetail(path, "Unknown discount keys ${unknownKeys.joinToString(", ")}"))
    }
    val hasPercent = discountMap.containsKey("percent")
    val hasPrice = discountMap.containsKey("price")
    val discount: ShopDiscount? = when {
        hasPercent && hasPrice -> {
            errors.add(validationDetail(path, "Set percent or price, not both"))
            null
        }
        hasPercent -> when (val percent = discountMap["percent"] as? Int) {
            null -> null.also { errors.add(validationDetail("$path.percent", "Must be a whole number")) }
            !in 1..100 -> null.also { errors.add(validationDetail("$path.percent", "Must be between 1 and 100 (got $percent)")) }
            else -> if (regular.amount <= 0) {
                null.also { errors.add(validationDetail("$path.percent", "The regular price is 0, so there is nothing to take off")) }
            } else {
                ShopDiscount.PercentOff(percent)
            }
        }
        hasPrice -> when (val amount = discountMap["price"] as? Int) {
            null -> null.also { errors.add(validationDetail("$path.price", "Must be a whole number")) }
            !in 0 until regular.amount -> null.also {
                errors.add(validationDetail("$path.price", "Must be >= 0 and below the regular price ${regular.amount} (got $amount)"))
            }
            else -> ShopDiscount.FixedPrice(amount)
        }
        else -> null.also { errors.add(validationDetail(path, "Missing percent or price")) }
    }
    if (errors.isNotEmpty()) return Pair(null, errors)
    return Pair(discount, emptyList())
}

/** A Shop Offer's prices: [charged] is what the shop takes for one, [regular] the price shown struck through (null without a discount). */
internal data class ShopOfferPrices(val charged: ShopPrice, val regular: ShopPrice?)

/**
 * The prices of the shop item [itemYaml] (at [path]) whose regular price is [regular]: with a `discount` the shop
 * charges the reduced price and keeps [regular] to show; without one it charges [regular]. A `discount` key with no
 * value is an error like any other bad value.
 */
internal fun parseShopOfferPrices(itemYaml: Map<*, *>, path: String, regular: ShopPrice): Pair<ShopOfferPrices?, List<Component>> {
    if (!itemYaml.containsKey("discount")) return Pair(ShopOfferPrices(charged = regular, regular = null), emptyList())
    val (discount, errors) = parseShopDiscountConfig(itemYaml["discount"], "$path.discount", regular)
    if (discount == null) return Pair(null, errors)
    return Pair(ShopOfferPrices(charged = discount.applyTo(regular), regular = regular), emptyList())
}

internal fun parseShopOfferAvailabilityConfig(
    rawAvailability: Any?,
    path: String,
): Pair<ShopOfferAvailabilityConfig?, List<Component>> {
    val errors = ValidationErrors()
    if (rawAvailability == null) return Pair(null, emptyList())

    val availabilityYaml = when (rawAvailability) {
        is Map<*, *> -> rawAvailability
        is ConfigurationSection -> rawAvailability.getValues(false)
        else -> null
    } ?: run {
        errors.add(path, "Missing or invalid section")
        return Pair(null, errors.toList())
    }

    val allowedKeys = setOf("weekdays", "daysOfMonth", "everyNthDayOfYear", "randomGroup", "chance")
    val unknownKeys = availabilityYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown availability keys ${unknownKeys.joinToString(", ")}")
    }

    val weekdays = mutableSetOf<ShopWeekday>()
    when (val rawWeekdays = availabilityYaml["weekdays"]) {
        null -> Unit
        is List<*> -> {
            if (rawWeekdays.isEmpty()) {
                errors.add("$path.weekdays", "List is empty")
            }
            for ((index, entry) in rawWeekdays.withIndex()) {
                val weekday = when (entry) {
                    is String -> parseShopWeekday(entry)
                    else -> null
                }
                if (weekday == null) {
                    errors.add("$path.weekdays[$index]", "Invalid weekday '${entry ?: "null"}'")
                    continue
                }
                if (!weekdays.add(weekday)) {
                    errors.add("$path.weekdays[$index]", "Duplicate weekday '${entry}'")
                }
            }
        }
        else -> errors.add("$path.weekdays", "Must be a list")
    }

    val daysOfMonth = mutableSetOf<Int>()
    when (val rawDaysOfMonth = availabilityYaml["daysOfMonth"]) {
        null -> Unit
        is List<*> -> {
            if (rawDaysOfMonth.isEmpty()) {
                errors.add("$path.daysOfMonth", "List is empty")
            }
            for ((index, entry) in rawDaysOfMonth.withIndex()) {
                val day = parseIntValue(entry)
                if (day == null) {
                    errors.add("$path.daysOfMonth[$index]", "Missing or invalid field")
                    continue
                }
                if (day !in 1..31) {
                    errors.add("$path.daysOfMonth[$index]", "Must be between 1 and 31")
                    continue
                }
                if (!daysOfMonth.add(day)) {
                    errors.add("$path.daysOfMonth[$index]", "Duplicate day '$day'")
                }
            }
        }
        else -> errors.add("$path.daysOfMonth", "Must be a list")
    }

    val everyNthDayOfYear = when (val rawEveryNthDayOfYear = availabilityYaml["everyNthDayOfYear"]) {
        null -> null
        else -> parseIntValue(rawEveryNthDayOfYear).also { value ->
            if (value == null) {
                errors.add("$path.everyNthDayOfYear", "Missing or invalid field")
            } else if (value < 1) {
                errors.add("$path.everyNthDayOfYear", "Must be >= 1")
            }
        }
    }

    val randomGroup = when (val rawRandomGroup = availabilityYaml["randomGroup"]) {
        null -> null
        is String -> rawRandomGroup.takeIf { it.isNotBlank() } ?: run {
            errors.add("$path.randomGroup", "Cannot be blank")
            null
        }
        else -> {
            errors.add("$path.randomGroup", "Must be a string")
            null
        }
    }

    val chance = when (val rawChance = availabilityYaml["chance"]) {
        null -> null
        else -> parseDoubleValue(rawChance).also { value ->
            if (value == null) {
                errors.add("$path.chance", "Missing or invalid field")
            } else if (!value.isFinite() || value < 0.0 || value > 1.0) {
                errors.add("$path.chance", "Must be between 0.0 and 1.0")
            }
        }
    }

    if (errors.isNotEmpty()) return Pair(null, errors.toList())

    return Pair(
        ShopOfferAvailabilityConfig(
            weekdays = weekdays,
            daysOfMonth = daysOfMonth,
            everyNthDayOfYear = everyNthDayOfYear,
            randomGroup = randomGroup,
            chance = chance,
        ),
        emptyList()
    )
}

private fun parseShopWeekday(raw: String): ShopWeekday? = when (raw.lowercase()) {
    "monday" -> ShopWeekday.MONDAY
    "tuesday" -> ShopWeekday.TUESDAY
    "wednesday" -> ShopWeekday.WEDNESDAY
    "thursday" -> ShopWeekday.THURSDAY
    "friday" -> ShopWeekday.FRIDAY
    "saturday" -> ShopWeekday.SATURDAY
    "sunday" -> ShopWeekday.SUNDAY
    else -> null
}

internal fun parseShopItemLimitConfig(
    rawLimits: Any?,
    path: String,
): Pair<ShopItemLimitConfig?, List<Component>> {
    val errors = ValidationErrors()
    val limitsYaml = when (rawLimits) {
        is Map<*, *> -> rawLimits
        is ConfigurationSection -> rawLimits.getValues(false)
        else -> null
    } ?: run {
        errors.add(path, "Missing or invalid section")
        return Pair(null, errors.toList())
    }

    val allowedKeys = setOf("maxQuantity", "restockInterval", "restockAmount")
    val unknownKeys = limitsYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
    if (unknownKeys.isNotEmpty()) {
        errors.add(path, "Unknown limits keys ${unknownKeys.joinToString(", ")}")
    }

    val maxQuantity = parseIntValue(limitsYaml["maxQuantity"])
    if (maxQuantity == null) {
        errors.add("$path.maxQuantity", "Missing or invalid field")
    } else if (maxQuantity <= 0) {
        errors.add("$path.maxQuantity", "Must be > 0")
    }

    val restockInterval = parseLongValue(limitsYaml["restockInterval"])
    if (restockInterval == null) {
        errors.add("$path.restockInterval", "Missing or invalid field")
    } else if (restockInterval < 0L) {
        errors.add("$path.restockInterval", "Must be >= 0")
    }

    val restockAmount = parseIntValue(limitsYaml["restockAmount"])
    if (restockAmount == null) {
        errors.add("$path.restockAmount", "Missing or invalid field")
    } else if (restockAmount < 0) {
        errors.add("$path.restockAmount", "Must be >= 0")
    }

    if (restockAmount != null && restockAmount > 0 && (restockInterval == null || restockInterval <= 0L)) {
        errors.add("$path.restockInterval", "Must be > 0 when 'restockAmount' is > 0")
    }

    if (errors.isNotEmpty()) {
        return Pair(null, errors.toList())
    }

    return Pair(
        ShopItemLimitConfig(
            maxQuantity = maxQuantity!!,
            restockIntervalSeconds = restockInterval!!,
            restockAmount = restockAmount!!
        ),
        errors.toList()
    )
}

internal class ValidationErrors(
    private val entries: MutableList<Component> = mutableListOf()
) : List<Component> by entries {

    fun add(path: String, message: String) {
        entries.add(validationDetail(path, message))
    }

    fun add(component: Component) {
        entries.add(component)
    }

    fun addAll(components: Iterable<Component>) {
        entries.addAll(components)
    }

    fun isNotEmpty(): Boolean = entries.isNotEmpty()
}

internal data class ParsedShopMenuItem(
    val menuItem: ShopMenuItem,
    val offerId: String,
    val availability: ShopOfferAvailabilityConfig?,
)

class ConfigManager(private val plugin: SneakyNPCs) {
    companion object {
        /** NPCs whose file ships in the jar (`src/main/resources/npc/<id>.yml`), not on the server. */
        val JAR_NPCS = listOf("JessebelleBellini", "UrsaArkadios")

        /** Old ids of renamed NPCs, so a Citizens NPC placed with the old command still opens the same window. */
        val RENAMED = mapOf("PosyThistledown" to "JessebelleBellini")

        fun currentId(id: String): String = RENAMED.entries.firstOrNull { it.key.equals(id, ignoreCase = true) }?.value ?: id
    }

    val configs: MutableMap<String, NPC> = mutableMapOf()
    var latestAvailabilityReport: ShopOfferAvailabilityReport = ShopOfferAvailabilityReport(currentShopDate())
        private set

    private val storeCurrencyKey = NamespacedKey(MagicSpells.getInstance(), "magicspellpermanentdata_store_value_currency")
    private val storeAmountKey = NamespacedKey(MagicSpells.getInstance(), "magicspellpermanentdata_store_value_amount")

    /** Whether economy currency [currency] has unit [unit] (`coin`/`gold`, `dragoncoins`/`dragoncoins`). */
    private fun knowsUnit(currency: String, unit: String): Boolean = plugin.money.currency(currency)?.unit(unit)?.isPresent == true

    /** A shop price's currency: a unit of an economy currency, or an item price outside the economy (Holy Writ). */
    private fun isShopCurrency(id: String): Boolean = plugin.money.knowsUnit(id) || id in ShopPrices.ITEM_PRICES

    // Currency errors abort the batch; NPC errors retain source IDs so reload can
    // keep each working NPC whose replacement failed validation.
    fun loadConfigs(): CompletableFuture<ConfigLoadResult> {
        configs.clear()
        return CompletableFuture.supplyAsync {
            plugin.logger.info("Loading NPC configs...")
            val shopDate = currentShopDate()
            val availabilityReport = ShopOfferAvailabilityReportAccumulator(shopDate)
            latestAvailabilityReport = availabilityReport.toReport()

            ensureDataFolders()
            val npcFolder = plugin.dataFolder.resolve("npc")
            if (!npcFolder.exists() && !npcFolder.mkdirs()) {
                throw IllegalStateException("Failed to create npc directory at ${npcFolder.absolutePath}")
            }
            val files = (npcFolder.listFiles { file ->
                file.isFile && listOf("yml", "yaml").any { extension -> file.extension.equals(extension, true) }
            } ?: emptyArray()).toMutableList()

            if (files.isEmpty()) {
                plugin.logger.warning("No NPC YAML files found in ${npcFolder.absolutePath}")
                val exampleFile = ensureResourceConfig("ExampleNPC.yml", npcFolder)
                files.add(exampleFile)
                plugin.logger.info("Created example NPC file at ${exampleFile.absolutePath}")
            }

            // NPCs that ship in the jar, so dev and live get them with the plugin; a server file of the same name replaces one
            val jarNpcs = JAR_NPCS.filter { id -> files.none { it.nameWithoutExtension.equals(id, ignoreCase = true) } }
            val sources = files.map { file ->
                NpcSource(file.nameWithoutExtension, file.name, file.absolutePath) { YamlConfiguration.loadConfiguration(file) }
            } + jarNpcs.map { id -> NpcSource(id, "$id.yml", "jar: npc/$id.yml") { jarNpc(id) } }

            plugin.logger.info("Processing ${files.size} NPC config files and ${jarNpcs.size} from the jar")
            val loadedConfigs = mutableMapOf<String, NPC>()
            val allErrors = mutableListOf<ConfigErrorInfo>()
            val allWarnings = mutableListOf<ConfigErrorInfo>()
            var oldMoneyRewards = 0
            var oldMoneyFiles = 0

            for (file in sources) {
                try {
                    val npcYaml = file.read()
                    val npcId = file.npcId
                    val npcAvailabilityReport = ShopOfferAvailabilityReportAccumulator(shopDate)
                    val warnings = mutableListOf<Component>()
                    val (config, errors) = parseNPC(npcId, npcYaml, shopDate, npcAvailabilityReport, warnings)
                    if (warnings.isNotEmpty()) {
                        val warningInfo = ConfigErrorInfo(
                            sourceId = npcId,
                            title = warningTitle("NPC '$npcId'", file.name),
                            errors = warnings,
                        )
                        logValidationWarning(warningInfo)
                        allWarnings.add(warningInfo)
                    }
                    if (errors.isNotEmpty()) {
                        val errorInfo = ConfigErrorInfo(
                            sourceId = npcId,
                            title = validationTitle("NPC '$npcId'", file.name),
                            errors = errors
                        )
                        logValidationError(errorInfo)
                        allErrors.add(errorInfo)
                        continue
                    }
                    loadedConfigs[npcId] = config
                    val oldMoney = questsOf(config.rootMenu).sumOf { quest -> quest.rewards.count(::paysOldMoney) }
                    if (oldMoney > 0) {
                        oldMoneyRewards += oldMoney
                        oldMoneyFiles++
                    }
                    availabilityReport.merge(npcAvailabilityReport)
                } catch (e: Exception) {
                    val errorInfo = ConfigErrorInfo(
                        sourceId = file.npcId,
                        title = validationTitle("Config file '${file.name}'", file.path),
                        errors = listOf(validationDetail("load", "Exception: ${e.message ?: "Unknown error"}")),
                        exception = e
                    )
                    logValidationError(errorInfo)
                    allErrors.add(errorInfo)
                }
            }

            if (oldMoneyRewards > 0) plugin.logger.info(oldMoneyRewardsNote(oldMoneyRewards, oldMoneyFiles))
            plugin.logger.info(
                "Config loading complete: ${loadedConfigs.size} successful, ${allErrors.size} errors, " +
                    "${allWarnings.size} with warnings"
            )
            configs.clear()
            configs.putAll(loadedConfigs)
            latestAvailabilityReport = availabilityReport.toReport()
            logAvailabilityReport(latestAvailabilityReport)
            ConfigLoadResult(loadedConfigs, allErrors, allWarnings)
        }
    }

    private fun logAvailabilityReport(report: ShopOfferAvailabilityReport) {
        plugin.logger.info(
            "Shop offer availability for ${report.shopDate}: " +
                "${report.visibleOfferIds.size} visible, " +
                "${report.hiddenOfferIds.size} hidden, " +
                "${report.randomGroupCount} random groups"
        )
        for (selection in report.randomGroupSelections) {
            plugin.logger.info(
                "Shop offer random group for ${report.shopDate}: " +
                    "${selection.groupId} -> ${selection.selectedItemId}"
            )
        }
    }

    private fun logValidationError(errorInfo: ConfigErrorInfo) {
        plugin.componentLogger.error(errorInfo.title)
        errorInfo.errors.forEach(plugin.componentLogger::error)
        errorInfo.exception?.let {
            plugin.componentLogger.error(Component.text("Stack trace attached.", NamedTextColor.DARK_GRAY), it)
        }
    }

    private fun logValidationWarning(warningInfo: ConfigErrorInfo) {
        plugin.componentLogger.warn(warningInfo.title)
        warningInfo.errors.forEach(plugin.componentLogger::warn)
    }

    private fun ensureDataFolders() {
        if (plugin.dataFolder.exists()) return
        plugin.logger.warning("Data folder missing. Creating ${plugin.dataFolder.absolutePath}")
        if (!plugin.dataFolder.mkdirs()) {
            throw IllegalStateException("Failed to create data folder ${plugin.dataFolder.absolutePath}")
        }
    }

    private class NpcSource(val npcId: String, val name: String, val path: String, val read: () -> YamlConfiguration)

    private fun jarNpc(id: String): YamlConfiguration {
        val stream = plugin.getResource("npc/$id.yml") ?: throw IllegalStateException("npc/$id.yml is not in the plugin jar")
        return stream.reader(Charsets.UTF_8).use(YamlConfiguration::loadConfiguration)
    }

    private fun ensureResourceConfig(resourceName: String, outputDir: File): File {
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            throw IllegalStateException("Failed to create directory ${outputDir.absolutePath}")
        }

        val outFile = outputDir.resolve(resourceName)
        if (outFile.exists()) return outFile

        val resourceStream = plugin.getResource(resourceName)
            ?: throw IllegalStateException("Resource '$resourceName' not found inside plugin jar")

        resourceStream.use { input ->
            outFile.outputStream().use { output -> input.copyTo(output) }
        }
        return outFile
    }

    fun parseNPC(
        npcId: String,
        npcYaml: YamlConfiguration,
        shopDate: LocalDate = currentShopDate(),
        availabilityReport: ShopOfferAvailabilityReportAccumulator = ShopOfferAvailabilityReportAccumulator(shopDate),
        warnings: MutableList<Component> = mutableListOf(),
    ): Pair<NPC, List<Component>> {
        val errors = ValidationErrors()

        val style = npcYaml.getString("style")?.trim().orEmpty()
        if (style.isBlank()) {
            errors.add("style", "Missing or invalid field")
        } else if (style != style.lowercase()) {
            errors.add("style", "Invalid value '$style'. Expected lowercase.")
        }

        val friendship = npcYaml.getBoolean("friendship", false)
        val wallet = parseWalletConfig(npcYaml.get("wallet"), errors, warnings, plugin.money::isCoinUnit)

        val rootMenuYaml = npcYaml.get("rootMenu")
        val rootMenuMap = asObjectMap(rootMenuYaml)
        val (rootMenu, menuErrors) = if (rootMenuMap != null) {
            parseMenuNode(rootMenuMap, npcId, "rootMenu", shopDate, availabilityReport, warnings)
        } else {
            Pair(
                null,
                listOf(
                    validationDetail(
                        "rootMenu",
                        "Missing or invalid section. " +
                            "Expected an object with at least a 'type' key, got ${describeValue(rootMenuYaml)}. " +
                            "Top-level keys: ${npcYaml.getKeys(false).sorted().joinToString(", ")}"
                    )
                )
            )
        }
        errors.addAll(menuErrors)
        // a reward on an old money variable that pays is counted in loadConfigs' one line; one that can't pay warns here
        val skipped = rootMenu?.let(::questsOf).orEmpty().flatMap { quest ->
            quest.rewards.filterIsInstance<NPCQuestSkippedReward>().map { "quest ${quest.quest}: `${it.line}` is ${it.how}" }
        }
        if (skipped.isNotEmpty()) {
            warnings += validationWarningDetail("rootMenu", "Quest rewards on old money that can't be paid: " + skipped.joinToString("; "))
        }

        return Pair(
            NPC(
                id = npcId,
                style = style.ifBlank { "invalid_style" },
                friendship = friendship,
                wallet = wallet ?: NpcWalletConfig(currencyId = "invalid_wallet_currency", max = 1L, restockIntervalSeconds = 0L, restockAmount = 0L),
                rootMenu = rootMenu ?: CustomMenu("invalid_root_menu")
            ),
            errors.toList()
        )
    }


    private fun parseLongValue(raw: Any?): Long? = when (raw) {
        is Int -> raw.toLong()
        is Long -> raw
        is String -> raw.toLongOrNull()
        is Number -> raw.toLong()
        else -> null
    }

    private fun asObjectMap(value: Any?): Map<*, *>? = when (value) {
        is Map<*, *> -> value
        is ConfigurationSection -> value.getValues(false)
        else -> null
    }

    private fun describeValue(value: Any?): String = describeConfigValue(value)

    fun parseMenuNode(
        menuYaml: Map<*, *>,
        npcId: String,
        path: String,
        shopDate: LocalDate = currentShopDate(),
        availabilityReport: ShopOfferAvailabilityReportAccumulator = ShopOfferAvailabilityReportAccumulator(shopDate),
        warnings: MutableList<Component> = mutableListOf(),
    ): Pair<NPCMenu?, List<Component>> {
        val rawType = menuYaml["type"]
        val type = rawType as? String ?: return Pair(
            null,
            listOf(
                validationDetail(
                    "$path.type",
                    "Missing or invalid field. " +
                        "Expected string, got ${describeValue(rawType)}. " +
                        "Available keys: ${menuYaml.keys.filterIsInstance<String>().sorted().joinToString(", ")}"
                )
            )
        )
        if (type.isBlank()) {
            return Pair(
                null,
                listOf(validationDetail("$path.type", "Invalid value. Expected non-blank string, got empty string."))
            )
        }

        return when (type.lowercase()) {
            "selection" -> parseSelectionMenu(menuYaml, npcId, path, shopDate, availabilityReport, warnings)
            "quest" -> parseQuestMenu(menuYaml, npcId, path)
            "shop" -> parseShopMenu(menuYaml, npcId, path, shopDate, availabilityReport)
            "custom" -> parseCustomMenu(menuYaml, npcId, path)
            "external" -> parseExternalMenu(menuYaml, path, warnings)
            "tailor" -> parseTailorMenu(menuYaml, path)
            "taxes" -> parseTaxesMenu(menuYaml, path)
            "bank" -> parseBankMenu(menuYaml, path)
            else -> Pair(null, listOf(validationDetail("$path.type", "Unknown menu type '$type'")))
        }
    }

    fun parseSelectionMenu(
        menuYaml: Map<*, *>,
        npcId: String,
        path: String,
        shopDate: LocalDate = currentShopDate(),
        availabilityReport: ShopOfferAvailabilityReportAccumulator = ShopOfferAvailabilityReportAccumulator(shopDate),
        warnings: MutableList<Component> = mutableListOf(),
    ): Pair<SelectionMenu?, List<Component>> {
        val errors = ValidationErrors()
        val allowedKeys = setOf("type", "gui", "options")
        val unknownKeys = menuYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
        if (unknownKeys.isNotEmpty()) {
            errors.add(path, "Unknown selection menu keys ${unknownKeys.joinToString(", ")}")
        }

        val guiId = menuYaml["gui"] as? String
        if (guiId.isNullOrBlank()) {
            errors.add("$path.gui", "Missing or invalid field")
        }

        val optionsYaml = menuYaml["options"] as? List<*>
        if (optionsYaml == null) {
            errors.add("$path.options", "Missing or invalid field")
            return Pair(null, errors)
        }
        if (optionsYaml.size != 4) {
            errors.add("$path.options", "Must contain exactly 4 entries (found ${optionsYaml.size})")
        }

        val options = mutableListOf<NPCMenu>()
        for ((index, optionEntry) in optionsYaml.withIndex()) {
            val optionMap = asObjectMap(optionEntry)
            if (optionMap == null) {
                errors.add("$path.options[$index]", "Option must be a menu object, got ${describeValue(optionEntry)}")
                continue
            }
            val (optionMenu, optionErrors) = parseMenuNode(
                optionMap,
                npcId,
                "$path.options[$index]",
                shopDate,
                availabilityReport,
                warnings,
            )
            errors.addAll(optionErrors)
            if (optionMenu != null) {
                options.add(optionMenu)
            }
        }

        if (errors.isNotEmpty()) {
            return Pair(null, errors.toList())
        }

        return Pair(SelectionMenu(guiId = guiId!!, options = options), errors.toList())
    }

    fun parseQuestMenu(menuYaml: Map<*, *>, npcId: String, path: String): Pair<QuestMenu?, List<Component>> {
        val errors = ValidationErrors()
        val allowedKeys = setOf("type", "quests")
        val unknownKeys = menuYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
        if (unknownKeys.isNotEmpty()) {
            errors.add(path, "Unknown quest menu keys ${unknownKeys.joinToString(", ")}")
        }

        val questsYaml = menuYaml["quests"] as? List<*> ?: run {
            errors.add("$path.quests", "Missing or invalid field")
            return Pair(null, errors)
        }
        if (questsYaml.isEmpty()) {
            errors.add("$path.quests", "List is empty")
            return Pair(null, errors)
        }

        val quests = mutableListOf<NPCQuest>()
        for ((questIndex, questEntry) in questsYaml.withIndex()) {
            val questMap = asObjectMap(questEntry)
            if (questMap == null) {
                errors.add("$path.quests[$questIndex]", "Quest must be an object, got ${describeValue(questEntry)}")
                continue
            }
            val (quest, questErrors) = parseQuestMenuQuest(questMap, npcId, "$path.quests[$questIndex]")
            if (questErrors.isNotEmpty()) {
                errors.addAll(questErrors)
                continue
            }
            if (quest != null) quests.add(quest)
        }
        if (quests.isEmpty()) {
            errors.add("$path.quests", "No valid quests found in list")
            return Pair(null, errors)
        }
        return Pair(QuestMenu(quests), errors.toList())
    }

    fun parseQuestMenuQuest(questYaml: Map<*, *>, npcId: String, path: String): Pair<NPCQuest?, List<Component>> {
        val errors = ValidationErrors()
        val allowedKeys = setOf("quest", "dialogue", "hint", "completion", "items", "reward")
        val unknownKeys = questYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
        if (unknownKeys.isNotEmpty()) {
            errors.add(path, "Unknown quest keys ${unknownKeys.joinToString(", ")}")
        }

        val questId = "$npcId-" + (questYaml["quest"] as? String ?: run {
            errors.add("$path.quest", "Missing or invalid field")
            return Pair(null, errors)
        })
        val dialogueId = questYaml["dialogue"] as? String ?: run {
            errors.add("$path.dialogue", "Missing or invalid field")
            return Pair(null, errors)
        }
        if (dialogueId.isBlank()) {
            errors.add("$path.dialogue", "Cannot be blank")
            return Pair(null, errors)
        }
        val (hint, hintErrors) = parseQuestMenuQuestHint(questYaml["hint"], "$path.hint")
        if (hintErrors.isNotEmpty()) {
            errors.addAll(hintErrors)
            return Pair(null, errors)
        }
        val (completion, completionErrors) = parseQuestMenuQuestTooltip(questYaml["completion"], "$path.completion", "completion")
        if (completionErrors.isNotEmpty()) {
            errors.addAll(completionErrors)
            return Pair(null, errors)
        }

        val itemsYaml = questYaml["items"] as? List<*> ?: run {
            errors.add("$path.items", "Missing or invalid field")
            return Pair(null, errors)
        }
        val itemCountErrors = validateQuestItemCount(itemsYaml, "$path.items")
        if (itemCountErrors.isNotEmpty()) {
            errors.addAll(itemCountErrors)
            return Pair(null, errors)
        }

        val items = mutableListOf<NPCQuestItem>()
        for ((itemIndex, itemEntry) in itemsYaml.withIndex()) {
            val itemMap = asObjectMap(itemEntry)
            if (itemMap == null) {
                errors.add("$path.items[$itemIndex]", "Item must be an object, got ${describeValue(itemEntry)}")
                continue
            }
            val (item, itemErrors) = parseQuestMenuQuestItem(itemMap, npcId, "$path.items[$itemIndex]")
            if (itemErrors.isNotEmpty()) {
                errors.addAll(itemErrors)
                continue
            }
            if (item != null) items.add(item)
        }

        val (rewards, rewardErrors) = parseQuestMenuQuestRewards(questYaml["reward"], "$path.reward")
        if (rewardErrors.isNotEmpty()) {
            errors.addAll(rewardErrors)
            return Pair(null, errors.toList())
        }

        if (errors.isNotEmpty()) return Pair(null, errors.toList())
        return Pair(NPCQuest(quest = questId, dialogue = dialogueId, hint = hint, completion = completion, items = items, rewards = rewards), errors.toList())
    }

    fun parseQuestMenuQuestHint(hintYaml: Any?, path: String): Pair<NPCQuestHint?, List<Component>> {
        return parseQuestMenuQuestTooltip(hintYaml, path, "hint")
    }

    fun parseQuestMenuQuestTooltip(hintYaml: Any?, path: String, configKey: String): Pair<NPCQuestHint?, List<Component>> {
        val errors = ValidationErrors()
        if (hintYaml == null) return Pair(null, errors)

        val hintMap = asObjectMap(hintYaml) ?: run {
            errors.add(path, "${configKey.replaceFirstChar { it.uppercase() }} must be an object, got ${describeValue(hintYaml)}")
            return Pair(null, errors)
        }
        val allowedKeys = setOf("title", "body")
        val unknownKeys = hintMap.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
        if (unknownKeys.isNotEmpty()) {
            errors.add(path, "Unknown quest $configKey keys ${unknownKeys.joinToString(", ")}")
        }

        val title = hintMap["title"] as? String ?: run {
            errors.add("$path.title", "Missing or invalid field")
            return Pair(null, errors)
        }
        if (title.isBlank()) {
            errors.add("$path.title", "Cannot be blank")
            return Pair(null, errors)
        }

        val bodyYaml = hintMap["body"] as? List<*> ?: run {
            errors.add("$path.body", "Missing or invalid field")
            return Pair(null, errors)
        }
        val body = mutableListOf<String>()
        for ((lineIndex, lineEntry) in bodyYaml.withIndex()) {
            val line = lineEntry as? String
            if (line == null) {
                errors.add("$path.body[$lineIndex]", "Expected string, got ${describeValue(lineEntry)}")
                continue
            }
            body.add(line)
        }
        if (errors.isNotEmpty()) return Pair(null, errors.toList())

        return Pair(NPCQuestHint(title = title, body = body), errors.toList())
    }

    fun parseQuestMenuQuestItem(itemYaml: Map<*, *>, npcId: String, path: String): Pair<NPCQuestItem?, List<Component>> {
        val errors = ValidationErrors()
        val allowedKeys = setOf("item", "amount")
        val unknownKeys = itemYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
        if (unknownKeys.isNotEmpty()) {
            errors.add(path, "Unknown quest item keys ${unknownKeys.joinToString(", ")}")
        }

        val itemId = itemYaml["item"] as? String ?: run {
            errors.add("$path.item", "Missing or invalid field")
            return Pair(null, errors)
        }
        val magicItem = MagicItems.getMagicItemFromString(itemId) ?: run {
            errors.add("$path.item", "Magic item '$itemId' not found")
            return Pair(null, errors)
        }
        val amount = when (val amountValue = itemYaml["amount"]) {
            is Int -> amountValue
            is String -> amountValue.toIntOrNull()
            is Number -> amountValue.toInt()
            else -> null
        } ?: run {
            errors.add("$path.amount", "Missing or invalid field")
            return Pair(null, errors)
        }
        if (amount <= 0) {
            errors.add("$path.amount", "Must be > 0")
            return Pair(null, errors)
        }

        val maxStackSize = magicItem.itemStack.maxStackSize
        if (amount > maxStackSize) {
            errors.add("$path.amount", "Must be <= $maxStackSize (max stack size of '$itemId'); use multiple item entries for larger requirements")
            return Pair(null, errors)
        }

        return Pair(NPCQuestItem(magicItem = magicItem, amount = amount), errors.toList())
    }

    fun parseQuestMenuQuestRewards(rawRewards: Any?, path: String): Pair<List<NPCQuestReward>, List<Component>> {
        return parseQuestMenuQuestRewardsConfig(
            rawRewards = rawRewards,
            path = path,
            itemLookup = { itemId -> MagicItems.getMagicItemFromString(itemId) },
            hasVariable = { variableName -> MoneyVariables.isMoney(variableName) || Variables.defined(variableName) },
            knowsUnit = ::knowsUnit,
        )
    }

    fun parseQuestMenuQuestReward(rewardYaml: Map<*, *>, path: String): Pair<NPCQuestReward?, List<Component>> {
        return parseQuestMenuQuestRewardConfig(
            rewardYaml = rewardYaml,
            path = path,
            itemLookup = { itemId -> MagicItems.getMagicItemFromString(itemId) },
            hasVariable = { variableName -> MoneyVariables.isMoney(variableName) || Variables.defined(variableName) },
            knowsUnit = ::knowsUnit,
        )
    }

    fun parseShopMenu(
        menuYaml: Map<*, *>,
        npcId: String,
        path: String,
        shopDate: LocalDate = currentShopDate(),
        availabilityReport: ShopOfferAvailabilityReportAccumulator = ShopOfferAvailabilityReportAccumulator(shopDate),
    ): Pair<ShopMenu?, List<Component>> {
        val errors = ValidationErrors()
        val allowedKeys = setOf("type", "items", "bankDisplay")
        val unknownKeys = menuYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
        if (unknownKeys.isNotEmpty()) {
            errors.add(path, "Unknown shop menu keys ${unknownKeys.joinToString(", ")}")
        }

        // `bankDisplay` is accepted and ignored: nothing showed it since NPC Screens 3, and balances are the economy's now.

        val itemsYaml = menuYaml["items"] as? List<*> ?: run {
            errors.add("$path.items", "Missing or invalid field")
            return Pair(null, errors)
        }
        if (itemsYaml.isEmpty()) {
            errors.add("$path.items", "List is empty")
            return Pair(null, errors)
        }
        val parsedItems = mutableListOf<ParsedShopMenuItem>()
        for ((itemIndex, itemEntry) in itemsYaml.withIndex()) {
            val itemMap = asObjectMap(itemEntry)
            if (itemMap == null) {
                errors.add("$path.items[$itemIndex]", "Item must be an object, got ${describeValue(itemEntry)}")
                continue
            }
            val (item, itemErrors) = parseShopMenuItem(itemMap, npcId, "$path.items[$itemIndex]")
            if (itemErrors.isNotEmpty()) {
                errors.addAll(itemErrors)
                continue
            }
            if (item != null) parsedItems.add(item)
        }

        if (parsedItems.isEmpty()) {
            errors.add("$path.items", "No valid shop items found")
            return Pair(null, errors)
        }

        val duplicateItemIds = parsedItems.groupingBy { it.menuItem.itemId }.eachCount()
            .filterValues { it > 1 }
            .keys
            .sorted()
        if (duplicateItemIds.isNotEmpty()) {
            errors.add(
                "$path.items",
                "Shop may not sell the same MagicItem more than once. Duplicates: ${duplicateItemIds.joinToString(", ")}"
            )
            return Pair(null, errors)
        }

        val availabilityResult = evaluateShopOfferAvailability(
            offers = parsedItems.map { parsedItem ->
                ConfiguredShopOfferAvailability(
                    offerId = parsedItem.offerId,
                    itemId = parsedItem.menuItem.itemId,
                    availability = parsedItem.availability,
                )
            },
            shopDate = shopDate,
            seedContext = ShopOfferAvailabilitySeedContext(
                npcId = npcId,
                shopMenuPath = normalizeConfigPath(path),
            ),
        )
        availabilityReport.record(availabilityResult)
        val visibleOfferIds = availabilityResult.visibleOfferIds.toSet()
        val visibleItems = parsedItems
            .filter { it.offerId in visibleOfferIds }
            .map { it.menuItem }

        return Pair(ShopMenu(items = visibleItems), errors.toList())
    }

    internal fun parseShopMenuItem(itemYaml: Map<*, *>, npcId: String, path: String): Pair<ParsedShopMenuItem?, List<Component>> {
        val errors = ValidationErrors()
        val allowedKeys = setOf("item", "buyStacks", "requirements", "limits", "availability", "price", "discount")
        val unknownKeys = itemYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
        if (unknownKeys.isNotEmpty()) {
            errors.add(path, "Unknown item keys ${unknownKeys.joinToString(", ")}")
        }

        val itemId = itemYaml["item"] as? String ?: run {
            errors.add("$path.item", "Missing or invalid field")
            return Pair(null, errors)
        }
        validateShopItemIdForStockPersistence(itemId)?.let { validationMessage ->
            errors.add("$path.item", validationMessage)
            return Pair(null, errors)
        }

        val magicItem = MagicItems.getMagicItemFromString(itemId) ?: run {
            errors.add("$path.item", "Magic item '$itemId' not found")
            return Pair(null, errors)
        }

        val buyStacks = when (val raw = itemYaml["buyStacks"]) {
            null -> stacksByDefault(itemId)
            is Boolean -> raw
            else -> {
                errors.add("$path.buyStacks", "Must be a boolean")
                false
            }
        }

        val requirements = mutableListOf<ShopItemRequirement>()
        val requirementsYaml = itemYaml["requirements"]
        if (requirementsYaml != null) {
            if (requirementsYaml !is List<*>) {
                errors.add("$path.requirements", "Must be a list")
            } else {
                for ((reqIndex, reqEntry) in requirementsYaml.withIndex()) {
                    val reqMap = asObjectMap(reqEntry)
                    if (reqMap == null) {
                        errors.add("$path.requirements[$reqIndex]", "Requirement must be an object, got ${describeValue(reqEntry)}")
                        continue
                    }
                    val (requirement, requirementErrors) = parseShopRequirementConfig(
                        requirementYaml = reqMap,
                        path = "$path.requirements[$reqIndex]",
                        hasVariable = { variableName -> MoneyVariables.isMoney(variableName) || Variables.defined(variableName) },
                    )
                    errors.addAll(requirementErrors)
                    if (requirement != null) requirements.add(requirement)
                }
            }
        }

        // A configured price is for buying only: selling still reads the item's stored value, so an item
        // without one (a SneakyPlots deed) stays unsellable.
        val priceFromConfig = itemYaml["price"] != null
        val price = if (priceFromConfig) {
            val (configuredPrice, priceErrors) = parseShopConfiguredPrice(
                rawPrice = itemYaml["price"],
                path = "$path.price",
                hasCurrency = ::isShopCurrency,
            )
            if (priceErrors.isNotEmpty() || configuredPrice == null) {
                errors.addAll(priceErrors)
                return Pair(null, errors)
            }
            configuredPrice
        } else {
            val itemMeta = magicItem.itemStack.itemMeta ?: run {
                errors.add(path, "Magic item '$itemId' has no item meta for pricing")
                return Pair(null, errors)
            }
            val pdc = itemMeta.persistentDataContainer
            val currencyId = pdc.get(storeCurrencyKey, PersistentDataType.STRING)?.takeIf { it.isNotBlank() } ?: run {
                val msKey = storeCurrencyKey.toString().substringAfter("_")
                errors.add("$path.price.currency", "Missing price currency PDC '$msKey' on '$itemId'")
                return Pair(null, errors)
            }
            if (!isShopCurrency(currencyId)) {
                errors.add("$path.price.currency", "Unknown currency '$currencyId' in item '$itemId'")
                return Pair(null, errors)
            }

            val amountRaw = pdc.get(storeAmountKey, PersistentDataType.STRING) ?: run {
                val msKey = storeAmountKey.toString().substringAfter("_")
                errors.add("$path.price.amount", "Missing price amount PDC '$msKey' on '$itemId'")
                return Pair(null, errors)
            }
            val (amount, amountErrors) = parseShopStoredPriceAmount(
                amountRaw = amountRaw,
                path = path,
                itemId = itemId,
                pdcKeyName = storeAmountKey.toString().substringAfter("_"),
            )
            if (amountErrors.isNotEmpty() || amount == null) {
                errors.addAll(amountErrors)
                return Pair(null, errors)
            }
            ShopPrice(currencyId = currencyId, amount = amount)
        }

        // A discount lowers what the shop charges; the regular price is kept to show struck through.
        val (prices, discountErrors) = parseShopOfferPrices(itemYaml, path, price)
        if (prices == null) {
            errors.addAll(discountErrors)
            return Pair(null, errors)
        }

        val (limits, limitErrors) = when (val rawLimits = itemYaml["limits"]) {
            null -> Pair(null, emptyList())
            else -> parseShopItemLimitConfig(rawLimits, "$path.limits")
        }
        if (limitErrors.isNotEmpty()) {
            errors.addAll(limitErrors)
            return Pair(null, errors.toList())
        }

        val (availability, availabilityErrors) = parseShopOfferAvailabilityConfig(
            rawAvailability = itemYaml["availability"],
            path = "$path.availability",
        )
        if (availabilityErrors.isNotEmpty()) {
            errors.addAll(availabilityErrors)
            return Pair(null, errors.toList())
        }

        return Pair(
            ParsedShopMenuItem(
                menuItem = ShopMenuItem(
                    itemId = itemId,
                    magicItem = magicItem,
                    stockEntryId = buildShopStockEntryId(path, itemId),
                    buyStacks = buyStacks,
                    requirements = requirements,
                    price = prices.charged,
                    regularPrice = prices.regular,
                    priceFromConfig = priceFromConfig,
                    limits = limits,
                ),
                offerId = buildShopOfferId(npcId, path.substringBeforeLast(".items["), itemId),
                availability = availability,
            ),
            errors.toList()
        )
    }

    fun parseCustomMenu(menuYaml: Map<*, *>, npcId: String, path: String): Pair<CustomMenu?, List<Component>> {
        val errors = ValidationErrors()
        val allowedKeys = setOf("type", "gui")
        val unknownKeys = menuYaml.keys.filterIsInstance<String>().filterNot { it in allowedKeys }
        if (unknownKeys.isNotEmpty()) {
            errors.add(path, "Unknown custom menu keys ${unknownKeys.joinToString(", ")}")
        }

        val guiId = menuYaml["gui"] as? String ?: run {
            errors.add("$path.gui", "Missing or invalid field")
            return Pair(null, errors)
        }
        if (guiId.isBlank()) {
            errors.add("$path.gui", "Cannot be blank")
            return Pair(null, errors)
        }
        return Pair(CustomMenu(guiId), errors.toList())
    }

    fun parseExternalMenu(
        menuYaml: Map<*, *>,
        path: String,
        warnings: MutableList<Component>,
    ): Pair<ExternalMenu?, List<Component>> {
        val (action, errors, parseWarnings) = parseExternalMenuConfig(menuYaml, path) { spellId ->
            MagicSpells.getSpellByInternalName(spellId)
        }
        warnings.addAll(parseWarnings)
        return Pair(action?.let(::ExternalMenu), errors)
    }

    fun parseTailorMenu(menuYaml: Map<*, *>, path: String): Pair<TailorMenu?, List<Component>> {
        return parseTailorMenuConfig(menuYaml, path, plugin.money::knowsUnit)
    }

    /** Taxes are not in the first version of the economy (statement 66): the menu only says they are coming soon. */
    fun parseTaxesMenu(menuYaml: Map<*, *>, path: String): Pair<TaxesMenu?, List<Component>> = Pair(TaxesMenu(), emptyList())

    fun parseBankMenu(menuYaml: Map<*, *>, path: String): Pair<BankMenu?, List<Component>> =
        parseBankMenuSettings(menuYaml = menuYaml, path = path)
}
