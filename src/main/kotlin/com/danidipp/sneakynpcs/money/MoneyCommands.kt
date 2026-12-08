package com.danidipp.sneakynpcs.money

/**
 * Console commands in NPC and dialogue files that moved old money: `ms variable modify <bank variable> <player> <n>` and
 * `ms magicitem <cash item> [n] [player]`. Run as they are, the first would change a variable nothing reads any more and
 * the second would make coins outside the economy. So at load such a command is not kept as a command: a plain add of
 * a whole amount, or a give of a cash item, becomes the same economy payment a typed reward makes; anything else that
 * names a money variable or gives cash is skipped. Two patterns, deliberately not a command parser.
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

    private val MODIFY = Regex("""^/?(?:ms|magicspells)\s+variable\s+modify\s+(\S+)\s+\S+\s+\+?(\d+)$""", RegexOption.IGNORE_CASE)
    private val MAGICITEM = Regex("""^/?(?:ms|magicspells)\s+magicitem\s+(\S+)(?:\s+(\d+))?(?:\s+\S+)?$""", RegexOption.IGNORE_CASE)
    private val MAGICITEM_START = Regex("""^/?(?:ms|magicspells)\s+magicitem\s+(\S+)""", RegexOption.IGNORE_CASE)

    fun classify(command: String, isCash: (String) -> Boolean): Found {
        val line = command.trim()
        MODIFY.matchEntire(line)?.let { m ->
            val variable = m.groupValues[1]
            if (MoneyVariables.isMoney(variable)) {
                val amount = m.groupValues[2].toLongOrNull() ?: return Found.Skip("amount too large")
                return if (amount > 0) Found.Variable(variable, amount) else Found.Skip("adds nothing")
            }
        }
        MAGICITEM_START.find(line)?.let { start ->
            val item = start.groupValues[1]
            if (isCash(item)) {
                val m = MAGICITEM.matchEntire(line) ?: return Found.Skip("unreadable give of cash")
                val amount = m.groupValues[2].ifEmpty { "1" }.toIntOrNull() ?: return Found.Skip("amount too large")
                return if (amount > 0) Found.Cash(item, amount) else Found.Skip("gives nothing")
            }
        }
        val words = line.split(Regex("""[\s:=+\-*/]+"""))
        val named = words.firstOrNull(MoneyVariables::isMoney)
        if (named != null) return Found.Skip("changes $named in a way that can't be paid through the economy")
        return Found.NotMoney
    }

    /** How to write [found] now, for the load warning. */
    fun howToWrite(found: Found): String = when (found) {
        is Found.Variable -> "paid through the economy; write it as a reward `variable: ${found.variable}, operation: add, amount: ${found.amount}`"
        is Found.Cash -> "issued through the economy; write it as an item reward `item: ${found.item}, amount: ${found.amount}`"
        is Found.Skip -> "skipped (${found.why}); write it as an item or money reward"
        Found.NotMoney -> ""
    }
}
