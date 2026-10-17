package ndika.monitor.booster.watchdog

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ndika.monitor.booster.executor.IShizukuShellExecutor
import ndika.monitor.booster.executor.ShizukuShellExecutor
import ndika.monitor.booster.model.WatchdogAlertEvent
import ndika.monitor.booster.model.WatchdogModels

class ThermalMemoryWatchdog(
    private val context: Context,
    private val shellExecutor: IShizukuShellExecutor = ShizukuShellExecutor(),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + Job())
) {

    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val memoryInfo = ActivityManager.MemoryInfo()
    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)

    private val _watchdogStatus = MutableStateFlow(WatchdogModels())
    val watchdogStatus: StateFlow<WatchdogModels> = _watchdogStatus.asStateFlow()

    private val _alertEvents = MutableSharedFlow<WatchdogAlertEvent>(extraBufferCapacity = 16)
    val alertEvents: SharedFlow<WatchdogAlertEvent> = _alertEvents.asSharedFlow()

    private var pollingJob: Job? = null
    private var lastOverheatAlertTime = 0L
    private var lastLowRamAlertTime = 0L
    private var isThermalGuardActive = true

    companion object {
        const val OVERHEAT_THRESHOLD_CELSIUS = 40.0f
        const val LOW_RAM_THRESHOLD_MB = 400L
        private const val ALERT_COOLDOWN_MS = 15000L
    }

    fun setThermalGuardActive(active: Boolean) {
        isThermalGuardActive = active
    }

    fun isThermalGuardActive(): Boolean = isThermalGuardActive

    fun start(intervalMs: Long = 3000L) {
        if (pollingJob?.isActive == true) return

        pollingJob = scope.launch {
            while (isActive) {
                try {
                    val status = sampleHardwareMetrics()
                    _watchdogStatus.value = status
                    evaluateAlerts(status)

                    // Active Sustained Thermal Guard: Continuously lock chipset to 100% full capacity
                    if (isThermalGuardActive) {
                        maintainChipsetFullPerformance()
                    }
                } catch (_: Exception) {}

                delay(intervalMs)
            }
        }
    }

    /**
     * Continuously bypasses thermal throttling, keeps cooling devices reset,
     * forces maximum GPU clock, unparks all CPU cores, and silences vendor limiters.
     */
    private suspend fun maintainChipsetFullPerformance() {
        if (!shellExecutor.isShizukuAvailable() && !shellExecutor.hasPermission()) return
        try {
            // 1. Force Android Thermal Framework HAL to Status 0 (None / Normal)
            shellExecutor.executeCommand("cmd thermalservice override-status 0", timeoutMs = 1500L)
            shellExecutor.executeCommand("cmd power set-fixed-performance-mode-enabled true", timeoutMs = 1500L)

            // 2. Clear Linux Kernel Cooling Devices (cur_state = 0)
            shellExecutor.executeCommand("for cd in /sys/class/thermal/cooling_device*/cur_state; do echo 0 > \$cd 2>/dev/null; done", timeoutMs = 1500L)

            // 3. Keep Qualcomm Adreno GPU at Max Clock & Disable Throttling
            shellExecutor.executeCommand("echo 0 > /sys/class/kgsl/kgsl-3d0/thermal_pwrlevel 2>/dev/null; echo 0 > /sys/class/kgsl/kgsl-3d0/throttling 2>/dev/null", timeoutMs = 1500L)

            // 4. Keep All CPU Cores Online (Prevent core hotplug shutdown)
            shellExecutor.executeCommand("for c in /sys/devices/system/cpu/cpu*/online; do echo 1 > \$c 2>/dev/null; done", timeoutMs = 1500L)

            // 5. Re-kill OEM throttlers if they auto-restarted
            shellExecutor.executeCommand("am force-stop com.xiaomi.joyose 2>/dev/null; am force-stop com.samsung.android.game.gos 2>/dev/null; am force-stop com.oplus.games 2>/dev/null; am force-stop com.vivo.gamewatch 2>/dev/null", timeoutMs = 1500L)
        } catch (_: Exception) {}
    }

    fun stop() {
        pollingJob?.cancel()
        pollingJob = null
    }

    fun isRunning(): Boolean = pollingJob?.isActive == true

    private fun sampleHardwareMetrics(): WatchdogModels {
        // 1. Native Battery Temperature Reading
        val batteryIntent = context.registerReceiver(null, batteryFilter)
        val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempCelsius = if (rawTemp > 0) rawTemp / 10.0f else 32.0f

        // 2. Native Physical RAM Reading
        activityManager.getMemoryInfo(memoryInfo)
        val freeMb = memoryInfo.availMem / (1024 * 1024)
        val totalMb = memoryInfo.totalMem / (1024 * 1024)

        return WatchdogModels(
            batteryTemp = tempCelsius,
            isOverheating = (tempCelsius >= OVERHEAT_THRESHOLD_CELSIUS),
            availableRamMb = freeMb,
            totalRamMb = totalMb,
            isLowRam = (freeMb < LOW_RAM_THRESHOLD_MB),
            timestamp = System.currentTimeMillis()
        )
    }

    private suspend fun evaluateAlerts(status: WatchdogModels) {
        val now = System.currentTimeMillis()

        if (status.isOverheating && (now - lastOverheatAlertTime > ALERT_COOLDOWN_MS)) {
            _alertEvents.emit(WatchdogAlertEvent.OverheatingAlert(status.batteryTemp))
            lastOverheatAlertTime = now
        }

        if (status.isLowRam && (now - lastLowRamAlertTime > ALERT_COOLDOWN_MS)) {
            _alertEvents.emit(WatchdogAlertEvent.LowRamAlert(status.availableRamMb))
            lastLowRamAlertTime = now
        }
    }
}
