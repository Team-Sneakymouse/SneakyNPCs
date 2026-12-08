package com.danidipp.sneakynpcs.money

/**
 * Console commands in NPC and dialogue files that moved old money: `ms variable modify <bank variable> <player> <n>` and
 * `ms magicitem <cash item> [n] [player]`. Run as they are, the first would change a variable nothing reads any more and
 * the second would make coins outside the economy. So at load such a command is not kept as a command: a plain add of
 * a whole amount, or a give of a cash item, to the talking player becomes the same economy payment a typed reward makes;
 * anything else that names a money variable or gives cash is skipped. Two patterns, deliberately not a command parser.
 */
object MoneyCommands {
    sealed interface Found {
        /** Not money: run the command as before. */
        data object NotMoney : Found
        /** Add [amount] of the old money [variable] (paid as [MoneyVariables] says). */
        data class Variable(val variable: String, val amount: Long) : Found
        /** Give [amount] of cash item [item], issued by the economy. */
        data class Cash(val item: String, val amount: Int) : Found
        /** Moves money in a way that can't be mapped: dropped. */
        data class Skip(val why: String) : Found
    }

    /** How a file names the player who is talking; any other player name can't be mapped onto them. */
    private val TALKING_PLAYER = setOf("%player%", "%player_name%", "{player}")

    private val MODIFY = Regex("""^/?(?:ms|magicspells)\s+variable\s+modify\s+(\S+)\s+(\S+)\s+\+?(\d+)$""", RegexOption.IGNORE_CASE)
    private val MAGICITEM = Regex("""^/?(?:ms|magicspells)\s+magicitem\s+(\S+)(?:\s+(\d+))?(?:\s+(\S+))?$""", RegexOption.IGNORE_CASE)
    private val MAGICITEM_START = Regex("""^/?(?:ms|magicspells)\s+magicitem\s+(\S+)""", RegexOption.IGNORE_CASE)

    fun classify(command: String, isCash: (String) -> Boolean): Found {
        val line = command.trim()
        MODIFY.matchEntire(line)?.let { m ->
            val variable = m.groupValues[1]
            if (MoneyVariables.isMoney(variable)) {
                if (m.groupValues[2].lowercase() !in TALKING_PLAYER) return Found.Skip("names the player '${m.groupValues[2]}', not the one talking")
                val amount = m.groupValues[3].toLongOrNull() ?: return Found.Skip("amount too large")
                return if (amount > 0) Found.Variable(variable, amount) else Found.Skip("adds nothing")
            }
        }
        MAGICITEM_START.find(line)?.let { start ->
            val item = start.groupValues[1]
            if (isCash(item)) {
                val m = MAGICITEM.matchEntire(line) ?: return Found.Skip("unreadable give of cash")
                val target = m.groupValues[3]
                if (target.isNotEmpty() && target.lowercase() !in TALKING_PLAYER) return Found.Skip("names the player '$target', not the one talking")
                val amount = m.groupValues[2].ifEmpty { "1" }.toIntOrNull() ?: return Found.Skip("amount too large")
                return if (amount > 0) Found.Cash(item, amount) else Found.Skip("gives nothing")
            }
        }
        val words = line.split(Regex("""[\s:=+\-*/]+"""))
        val named = words.firstOrNull(MoneyVariables::isMoney)
        if (named != null) return Found.Skip("changes $named in a way that can't be paid through the economy")
        return Found.NotMoney
    }

    /** How to write [found] now in a quest's YAML ([json] false) or a dialogue file ([json] true), for the load warning. */
    fun howToWrite(found: Found, json: Boolean): String = when (found) {
        is Found.Variable -> "paid through the economy; write it as ${MoneyVariables.typed(found.variable, found.amount, json)}"
        is Found.Cash -> "issued through the economy; write it as ${TypedMoney.item(found.item, found.amount.toLong(), json)}"
        is Found.Skip -> "skipped (${found.why}); write it as ${TypedMoney.money("coin", "gold", 1, json)} or ${TypedMoney.item("money-gold", 1, json)}"
        Found.NotMoney -> ""
    }
}

/**
 * The typed money rewards NPC authors write, which load without a warning: a currency id (and, for coin, a unit) and an
 * amount, or a cash item id and a count. In a quest's YAML: `currency: coin, unit: gold, amount: 5`,
 * `currency: dragoncoins, amount: 300`, `item: money-gold, amount: 3`. In a dialogue file:
 * `{"type": "money", "currency": "coin", "unit": "gold", "amount": 5}`, `{"type": "money", "currency": "dragoncoins",
 * "amount": 300}`, `{"type": "item", "item": "money-gold", "amount": 3}`.
 */
object TypedMoney {
    fun money(currency: String, unit: String?, amount: Long, json: Boolean): String {
        val withUnit = unit != null && unit != currency
        return if (json) {
            "{\"type\": \"money\", \"currency\": \"$currency\"" + (if (withUnit) ", \"unit\": \"$unit\"" else "") + ", \"amount\": $amount}"
        } else {
            // a flow map: valid YAML exactly as printed, after the list's "- "
            "`{currency: $currency" + (if (withUnit) ", unit: $unit" else "") + ", amount: $amount}`"
        }
    }

    fun item(item: String, amount: Long, json: Boolean): String =
        if (json) "{\"type\": \"item\", \"item\": \"$item\", \"amount\": $amount}" else "`{item: $item, amount: $amount}`"
}
