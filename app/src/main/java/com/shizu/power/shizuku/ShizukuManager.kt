package com.shizu.power.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.shizu.power.BuildConfig
import com.shizu.power.IShizuShellService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicLong

data class ShizukuConnectionState(
    val isShizukuInstalled: Boolean = false,
    val isBinderAlive: Boolean = false,
    val hasPermission: Boolean = false,
    val isServiceBound: Boolean = false,
    val shizukuVersion: Int = -1,
    val serviceUid: Int = -1,
    val errorMessage: String? = null,
) {
    val isReady: Boolean get() = isBinderAlive && hasPermission && isServiceBound
}

class ShizukuManager(private val appContext: Context) : ShellExecutor {

    private val _state = MutableStateFlow(ShizukuConnectionState())
    val state: StateFlow<ShizukuConnectionState> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<CommandLogEntry>>(emptyList())
    val logs: StateFlow<List<CommandLogEntry>> = _logs.asStateFlow()

    private val logIdGen = AtomicLong(1L)
    private val commandMutex = Mutex()

    @Volatile
    private var shellService: IShizuShellService? = null

    private var isBindingRequested = false

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(appContext.packageName, ShizukuShellService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            isBindingRequested = false
            val iface = IShizuShellService.Stub.asInterface(service)
            shellService = iface
            val uid = runCatching { iface?.uid ?: -1 }.getOrDefault(-1)
            _state.update {
                it.copy(
                    isServiceBound = iface != null,
                    serviceUid = uid,
                    errorMessage = null,
                )
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBindingRequested = false
            shellService = null
            _state.update {
                it.copy(
                    isServiceBound = false,
                    serviceUid = -1,
                )
            }
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        isBindingRequested = false
        shellService = null
        _state.update {
            it.copy(
                isBinderAlive = false,
                isServiceBound = false,
                serviceUid = -1,
                errorMessage = "Shizuku service stopped. Start Shizuku and return to Shizu.",
            )
        }
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                _state.update {
                    it.copy(
                        hasPermission = granted,
                        errorMessage = if (granted) null else "Shizuku permission was denied.",
                    )
                }
                if (granted) {
                    ensureServiceBound()
                }
            }
        }

    init {
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        refreshStatus()
    }

    fun refreshStatus() {
        val installed = isShizukuPackageInstalled()
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val version = if (binderAlive) runCatching { Shizuku.getVersion() }.getOrDefault(-1) else -1
        val hasPerm = if (binderAlive) {
            runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
                .getOrDefault(false)
        } else {
            false
        }

        _state.update {
            it.copy(
                isShizukuInstalled = installed,
                isBinderAlive = binderAlive,
                shizukuVersion = version,
                hasPermission = hasPerm,
                errorMessage = when {
                    !installed -> "Shizuku app is not installed."
                    !binderAlive -> "Shizuku is not running. Start it via Wireless Debugging or ADB."
                    else -> null
                },
            )
        }

        if (binderAlive && hasPerm && shellService == null) {
            ensureServiceBound()
        }
    }

    fun requestPermission() {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!binderAlive) {
            refreshStatus()
            return
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        if (granted) {
            _state.update { it.copy(hasPermission = true, errorMessage = null) }
            ensureServiceBound()
            return
        }

        runCatching {
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
        }.onFailure { err ->
            _state.update { it.copy(errorMessage = err.message ?: "Unable to request permission") }
        }
    }

    fun ensureServiceBound() {
        if (shellService != null || isBindingRequested) return
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!binderAlive) return
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) return

        isBindingRequested = true
        runCatching {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        }.onFailure { err ->
            isBindingRequested = false
            _state.update {
                it.copy(errorMessage = "Failed to bind Shizuku shell service: ${err.message}")
            }
        }
    }

    override suspend fun run(command: String): ShellResult =
        executeInternal(command, recordLog = true)

    override suspend fun runQuiet(command: String): ShellResult =
        executeInternal(command, recordLog = false)

    private suspend fun executeInternal(command: String, recordLog: Boolean): ShellResult =
        commandMutex.withLock {
            val service = shellService
            if (service == null) {
                val result = ShellResult(
                    command = command,
                    exitCode = -1,
                    stdout = "",
                    stderr = "Shizuku shell service is not connected.",
                )
                if (recordLog) appendLog(result)
                return@withLock result
            }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bundle = service.runCommand(command)
                    ShellResult(
                        command = command,
                        exitCode = bundle.getInt(ShizukuShellService.KEY_EXIT_CODE, -1),
                        stdout = bundle.getString(ShizukuShellService.KEY_STDOUT).orEmpty(),
                        stderr = bundle.getString(ShizukuShellService.KEY_STDERR).orEmpty(),
                        uid = bundle.getInt(ShizukuShellService.KEY_UID, -1),
                        durationMs = bundle.getLong(ShizukuShellService.KEY_DURATION_MS, 0L),
                    )
                }.getOrElse { err ->
                    ShellResult(
                        command = command,
                        exitCode = -1,
                        stdout = "",
                        stderr = err.message ?: "Remote execution error",
                    )
                }
            }
            if (recordLog || !result.isSuccess) {
                appendLog(result)
            }
            result
        }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun destroy() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        runCatching {
            if (shellService != null) {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
            }
        }
        shellService = null
    }

    private fun appendLog(result: ShellResult) {
        val entry = CommandLogEntry(
            id = logIdGen.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            command = result.command,
            exitCode = result.exitCode,
            stdout = result.stdout,
            stderr = result.stderr,
            uid = result.uid,
            durationMs = result.durationMs,
        )
        _logs.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }

    private fun isShizukuPackageInstalled(): Boolean {
        return runCatching {
            appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val REQUEST_CODE_SHIZUKU = 2001
        private const val MAX_LOG_ENTRIES = 120
    }
}
