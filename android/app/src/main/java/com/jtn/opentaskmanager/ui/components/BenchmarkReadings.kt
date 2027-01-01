package com.jtn.opentaskmanager.ui.components

import com.jtn.opentaskmanager.data.CompanionBenchmarkSummary

fun CompanionBenchmarkSummary.currentFailure(kind: String): String? {
    val failure = failures[kind] ?: return null
    val failureTime = failureTimestampsMs[kind] ?: return failure
    val successTime = results.filter { it.kind == kind }.maxOfOrNull { it.timestampMs }
    return failure.takeUnless { successTime != null && successTime > failureTime }
}
