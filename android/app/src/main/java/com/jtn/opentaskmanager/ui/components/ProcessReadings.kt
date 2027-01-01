package com.jtn.opentaskmanager.ui.components

import com.jtn.opentaskmanager.data.CompanionProcess
import com.jtn.opentaskmanager.data.CompanionProcessList
import com.jtn.opentaskmanager.data.PROCESS_REQUEST_LIMIT

fun CompanionProcess.diskRateText(rate: Double): String = if (isRestricted) "—" else OtmFormat.rate(rate)
fun CompanionProcess.threadCountText(): String = if (isRestricted && threadCount == 0) "—" else "$threadCount"
fun CompanionProcess.memoryKindText(): String = if (isRestricted) "Resident memory" else "Memory footprint"
fun CompanionProcess.diskMeterFraction(ceiling: Double): Float =
    if (isRestricted) 0f else ((diskReadBytesPerSec + diskWriteBytesPerSec) / ceiling).coerceIn(0.0, 1.0).toFloat()

val CompanionProcessList.mayBeTruncated: Boolean get() =
    matchCount?.let { it > processes.size } ?: (processes.size >= PROCESS_REQUEST_LIMIT)

fun CompanionProcessList.rowCountText(filtered: Boolean): String = when {
    matchCount != null && matchCount > processes.size -> "${processes.size} of $matchCount matching"
    matchCount == null && processes.size >= PROCESS_REQUEST_LIMIT ->
        if (filtered) "${processes.size} shown · more may match" else "${processes.size} of $totalCount · limit reached"
    filtered -> "${processes.size} shown"
    else -> "${processes.size} of $totalCount"
}

fun missingProcessText(mayBeTruncated: Boolean): String = if (mayBeTruncated) {
    "This process is not in the rows shown. Showing its last readings."
} else "This process is no longer in the current list. Showing its last readings."
