package com.danidipp.sneakynpcs.shop

import com.sneakyvariables.api.BlockPos
import com.sneakyvariables.api.BlockVariable
import com.sneakyvariables.api.OwnerRef
import com.sneakyvariables.api.VariableOwner

/** SneakyVariables' global values in memory. With [works] false it takes no writes, as for a name it has no definition of. */
internal class FakeGlobals(var works: Boolean = true) : VariableOwner {
    val numbers = mutableMapOf<String, Double>()

    override fun ref(): OwnerRef = OwnerRef.global()
    override fun isLoaded() = true
    override fun getNumber(name: String) = numbers[name] ?: 0.0
    override fun setNumber(name: String, value: Double): Double {
        if (works) numbers[name] = value
        return getNumber(name)
    }

    override fun getString(name: String) = error("not used")
    override fun add(name: String, delta: Double) = error("not used")
    override fun setString(name: String, value: String) = error("not used")
    override fun reset(name: String) = error("not used")
    override fun block(name: String, pos: BlockPos): BlockVariable = error("not used")
    override fun blocks(name: String): Map<BlockPos, Any> = error("not used")
    override fun values(): Map<String, Any> = numbers
}
