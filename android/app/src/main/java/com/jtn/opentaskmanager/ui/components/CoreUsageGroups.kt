package com.jtn.opentaskmanager.ui.components

import com.jtn.opentaskmanager.data.CompanionCPUTier

data class CoreUsageGroup(val tier: CompanionCPUTier?, val cpuIndices: List<Int>)

/** CPU numbers are slowest-first on older Macs; presentation is always fastest-first. */
fun coreUsageGroups(
    count: Int,
    tiers: List<CompanionCPUTier>,
    tierForCPU: List<Int>,
): List<CoreUsageGroup> {
    if (count == 0) return emptyList()
    val byLevel = tiers.associateBy { it.level }
    val validTiers = tiers.isNotEmpty() && byLevel.size == tiers.size && tiers.all { it.level >= 0 }
    val mapping = when {
        validTiers && tierForCPU.size == count && tierForCPU.all { it in byLevel } -> tierForCPU
        validTiers && tiers.all { it.logicalCPUs >= 0 } && tiers.sumOf { it.logicalCPUs.toLong() } == count.toLong() ->
            tiers.sortedByDescending { it.level }.flatMap { tier -> List(tier.logicalCPUs) { tier.level } }
        else -> return listOf(CoreUsageGroup(null, (0 until count).toList()))
    }
    return mapping.indices.groupBy { mapping[it] }.toSortedMap().map { (level, indices) ->
        CoreUsageGroup(byLevel.getValue(level), indices)
    }
}
