package com.jtn.opentaskmanager.data

import kotlinx.serialization.Serializable

@Serializable
data class CompanionFinding(
    val resource: String,
    val title: String,
    val detail: String,
    val severity: String,
)

@Serializable
data class CompanionHealth(
    val level: String,
    val headline: String,
    val findings: List<CompanionFinding> = emptyList(),
)

@Serializable
data class CompanionPing(
    val apiVersion: Int = 1,
    val appVersion: String = "",
    val hostName: String = "",
    val modelName: String = "",
    val chipName: String = "",
    val osVersion: String = "",
    val controlsAllowed: Boolean = false,
    val isPaused: Boolean = false,
)

@Serializable
data class CompanionCPUTier(
    val level: Int,
    val name: String,
    val logicalCPUs: Int,
    val physicalCPUs: Int,
)

@Serializable
data class CompanionCPU(
    val usage: Double,
    val user: Double,
    val system: Double,
    val coreUsage: List<Double> = emptyList(),
    val loadAverage: List<Double> = emptyList(),
    val physicalCores: Int = 0,
    val logicalCores: Int = 0,
    val tiers: List<CompanionCPUTier> = emptyList(),
    val tierForCPU: List<Int> = emptyList(),
)

@Serializable
data class CompanionMemory(
    val physicalBytes: Long,
    val usedBytes: Long,
    val appBytes: Long = 0,
    val wiredBytes: Long = 0,
    val compressedBytes: Long = 0,
    val cachedBytes: Long = 0,
    val freeBytes: Long = 0,
    val swapUsedBytes: Long = 0,
    val swapTotalBytes: Long = 0,
    val usedFraction: Double = 0.0,
    val pressure: String = "normal",
    val availablePercent: Int? = null,
)

@Serializable
data class CompanionGPU(
    val id: String,
    val name: String,
    val coreCount: Int? = null,
    val utilization: Double? = null,
    val memoryInUseBytes: Long? = null,
    val memoryAllocatedBytes: Long? = null,
    val frequencyMHz: Double? = null,
)

@Serializable
data class CompanionDisk(
    val bsdName: String,
    val name: String,
    val model: String? = null,
    val readBytesPerSec: Double = 0.0,
    val writeBytesPerSec: Double = 0.0,
    val activeFraction: Double = 0.0,
    val isInternal: Boolean? = null,
    val isSolidState: Boolean? = null,
)

@Serializable
data class CompanionVolume(
    val name: String,
    val mountPoint: String,
    val totalBytes: Long,
    val availableBytes: Long,
    val usedBytes: Long,
    val isInternal: Boolean = true,
    val isRoot: Boolean = false,
)

@Serializable
data class CompanionNetwork(
    val name: String,
    val displayName: String,
    val kind: String,
    val isUp: Boolean,
    val addresses: List<String> = emptyList(),
    val receivedBytesPerSec: Double = 0.0,
    val sentBytesPerSec: Double = 0.0,
    val isPrimary: Boolean = false,
)

@Serializable
data class CompanionBattery(
    val percent: Int,
    val isCharging: Boolean,
    val isPluggedIn: Boolean,
    val isFullyCharged: Boolean,
    val cycleCount: Int? = null,
    val healthFraction: Double? = null,
    val temperatureCelsius: Double? = null,
    val minutesRemaining: Int? = null,
    val watts: Double? = null,
)

@Serializable
data class CompanionPower(
    val systemWatts: Double? = null,
    val peakWatts: Double? = null,
    val thermalState: String = "nominal",
    val isLowPowerMode: Boolean = false,
    val cpuWatts: Double? = null,
    val gpuWatts: Double? = null,
    val aneWatts: Double? = null,
    val dramWatts: Double? = null,
    val battery: CompanionBattery? = null,
)

@Serializable
data class CompanionHistorySeries(
    val sampleIntervalSeconds: Double = 1.0,
    val cpu: List<Double> = emptyList(),
    val memory: List<Double> = emptyList(),
    val gpu: List<Double> = emptyList(),
    val power: List<Double> = emptyList(),
    val diskRead: List<Double> = emptyList(),
    val diskWrite: List<Double> = emptyList(),
    val networkIn: List<Double> = emptyList(),
    val networkOut: List<Double> = emptyList(),
)

@Serializable
data class CompanionTaskStatus(
    val cpuBenchmarkRunning: Boolean = false,
    val gpuBenchmarkRunning: Boolean = false,
    val diskSpeedRunning: Boolean = false,
    val networkQualityRunning: Boolean = false,
    val activeDescription: String? = null,
)

@Serializable
data class CompanionProcess(
    val pid: Int,
    val parentPid: Int = 0,
    val startTimeMs: Long? = null,
    val name: String,
    val displayName: String = name,
    val userName: String = "",
    val state: String = "running",
    val cpuPercent: Double = 0.0,
    val memoryBytes: Long = 0,
    val diskReadBytesPerSec: Double = 0.0,
    val diskWriteBytesPerSec: Double = 0.0,
    val powerWatts: Double? = null,
    val gpuFraction: Double? = null,
    val threadCount: Int = 0,
    val isApp: Boolean = false,
    val isSystem: Boolean = false,
    val isRestricted: Boolean = false,
    val executablePath: String? = null,
)

@Serializable
data class CompanionOverview(
    val apiVersion: Int = 1,
    val timestampMs: Long = 0,
    val uptimeSeconds: Double = 0.0,
    val intervalSeconds: Double = 1.0,
    val sampleAgeSeconds: Double? = null,
    val isPaused: Boolean = false,
    val controlsAllowed: Boolean = false,
    val hostName: String = "",
    val modelName: String = "",
    val chipName: String = "",
    val osVersion: String = "",
    val health: CompanionHealth = CompanionHealth("ok", "Healthy"),
    val cpu: CompanionCPU = CompanionCPU(0.0, 0.0, 0.0),
    val memory: CompanionMemory = CompanionMemory(0, 0),
    val gpus: List<CompanionGPU> = emptyList(),
    val disks: List<CompanionDisk> = emptyList(),
    val volumes: List<CompanionVolume> = emptyList(),
    val network: List<CompanionNetwork> = emptyList(),
    val power: CompanionPower = CompanionPower(),
    val topProcesses: List<CompanionProcess> = emptyList(),
    val processCount: Int = 0,
    val threadCount: Int = 0,
    val history: CompanionHistorySeries = CompanionHistorySeries(),
    val activeTasks: CompanionTaskStatus = CompanionTaskStatus(),
)

@Serializable
data class CompanionProcessList(
    val timestampMs: Long = 0,
    val totalCount: Int = 0,
    val matchCount: Int? = null,
    val logicalCores: Int = 1,
    val controlsAllowed: Boolean = false,
    val processes: List<CompanionProcess> = emptyList(),
)

@Serializable
data class CompanionSensorReading(
    val id: String,
    val group: String,
    val label: String,
    val unit: String,
    val value: Double? = null,
    val minValue: Double? = null,
    val maxValue: Double? = null,
    val note: String? = null,
    val source: String = "",
)

@Serializable
data class CompanionSensorList(
    val timestampMs: Long = 0,
    val thermalState: String = "nominal",
    val readings: List<CompanionSensorReading> = emptyList(),
)

@Serializable
data class CompanionSystemSummary(
    val hostName: String = "",
    val modelName: String = "",
    val modelIdentifier: String = "",
    val chipName: String = "",
    val architecture: String = "",
    val physicalCores: Int = 0,
    val logicalCores: Int = 0,
    val memoryBytes: Long = 0,
    val osName: String = "macOS",
    val osVersion: String = "",
    val osBuild: String = "",
    val uptimeSeconds: Double = 0.0,
    val gpuNames: List<String> = emptyList(),
    val volumes: List<CompanionVolume> = emptyList(),
    val networkInterfaces: List<CompanionNetwork> = emptyList(),
    val battery: CompanionBattery? = null,
)

@Serializable
data class CompanionBenchmarkResult(
    val kind: String,
    val timestampMs: Long,
    val headline: String,
    val detail: String,
)

@Serializable
data class CompanionBenchmarkSummary(
    val controlsAllowed: Boolean = false,
    val activeTasks: CompanionTaskStatus = CompanionTaskStatus(),
    val results: List<CompanionBenchmarkResult> = emptyList(),
    val failures: Map<String, String> = emptyMap(),
    val failureTimestampsMs: Map<String, Long> = emptyMap(),
)

@Serializable
data class CompanionProcessActionRequest(
    val pid: Int,
    val startTimeMs: Long? = null,
    val action: String,
)

@Serializable
data class CompanionSampleProcessRequest(
    val pid: Int,
    val startTimeMs: Long? = null,
    val durationSeconds: Int = 2,
)

@Serializable
data class CompanionSampleProcessResponse(
    val pid: Int,
    val processName: String,
    val output: String,
)

@Serializable
data class CompanionBenchmarkRequest(
    val kind: String,
    val action: String,
)

@Serializable
data class CompanionActionResponse(
    val ok: Boolean,
    val message: String,
)

@Serializable
data class CompanionPauseRequest(
    val paused: Boolean,
)

@Serializable
data class CompanionHistoryPoint(
    val timestampMs: Long,
    val cpu: Double? = null,
    val cpuPeak: Double? = null,
    val memory: Double? = null,
    val gpu: Double? = null,
    val systemWatts: Double? = null,
    val chipCelsius: Double? = null,
)

@Serializable
data class CompanionHistoryEvent(
    val timestampMs: Long,
    val kind: String,
    val name: String = "",
    val detail: String = "",
)

@Serializable
data class CompanionFlightHistory(
    val range: String = "1h",
    val available: Boolean = false,
    val recorderFailure: String? = null,
    val recordedSeconds: Double = 0.0,
    val bucketSeconds: Double = 10.0,
    val points: List<CompanionHistoryPoint> = emptyList(),
    val events: List<CompanionHistoryEvent> = emptyList(),
)

@Serializable
data class CompanionDataSourceEntry(
    val id: String,
    val name: String,
    val status: String,
    val detail: String,
)

@Serializable
data class CompanionDataSourceHealth(
    val sources: List<CompanionDataSourceEntry> = emptyList(),
    val recorderFailure: String? = null,
)
