package com.shizu.power.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.DeadObjectException
import android.os.IBinder
import android.os.RemoteException
import com.shizu.power.BuildConfig
import com.shizu.power.IShizuShellService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.io.InputStream
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class ShizukuErrorKind {
    NONE,
    NOT_INSTALLED,
    NOT_RUNNING,
    PERMISSION_DENIED,
    SERVICE_STOPPED,
    BIND_TIMED_OUT,
    BIND_FAILED,
}

data class ShizukuConnectionState(
    val isShizukuInstalled: Boolean = false,
    val isBinderAlive: Boolean = false,
    val hasPermission: Boolean = false,
    val isServiceBound: Boolean = false,
    val usingRemoteProcessFallback: Boolean = false,
    val isBinding: Boolean = false,
    val bindTimedOut: Boolean = false,
    val shizukuVersion: Int = -1,
    val serviceUid: Int = -1,
    val errorKind: ShizukuErrorKind = ShizukuErrorKind.NONE,
    val errorDetail: String? = null,
) {
    val isReady: Boolean
        get() = isBinderAlive && hasPermission && (isServiceBound || usingRemoteProcessFallback)
}

class ShizukuManager(private val appContext: Context) : ShellExecutor {

    private val _state = MutableStateFlow(ShizukuConnectionState())
    val state: StateFlow<ShizukuConnectionState> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<CommandLogEntry>>(emptyList())
    val logs: StateFlow<List<CommandLogEntry>> = _logs.asStateFlow()

    private val logIdGen = AtomicLong(1L)
    private val commandMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var shellService: IShizuShellService? = null

    @Volatile
    private var remoteProcessActive = false

    @Volatile
    private var isBindingRequested = false

    @Volatile
    private var bindWatchdogJob: Job? = null

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(appContext.packageName, ShizukuShellService::class.java.name)
        )
            .tag(SERVICE_TAG)
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val iface = IShizuShellService.Stub.asInterface(service)
            if (iface == null) {
                handleBindFailure("Null AIDL interface returned")
                return
            }
            scope.launch {
                val uid = withContext(Dispatchers.IO) {
                    runCatching { iface.uid }.getOrElse { err ->
                        if (err is DeadObjectException || err is RemoteException) Int.MIN_VALUE else -1
                    }
                }
                if (uid == Int.MIN_VALUE) {
                    handleBindFailure("UserService died immediately after connect")
                    return@launch
                }
                bindWatchdogJob?.cancel()
                isBindingRequested = false
                shellService = iface
                remoteProcessActive = false
                _state.update {
                    it.copy(
                        isServiceBound = true,
                        usingRemoteProcessFallback = false,
                        isBinding = false,
                        bindTimedOut = false,
                        serviceUid = if (uid >= 0) uid else it.serviceUid,
                        errorKind = ShizukuErrorKind.NONE,
                        errorDetail = null,
                    )
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bindWatchdogJob?.cancel()
            isBindingRequested = false
            shellService = null
            _state.update {
                it.copy(
                    isServiceBound = false,
                    isBinding = false,
                    serviceUid = if (remoteProcessActive) it.serviceUid else -1,
                )
            }
            if (!remoteProcessActive) {
                scope.launch {
                    val binderAlive = withContext(Dispatchers.IO) {
                        runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                    }
                    if (binderAlive && !tryActivateRemoteProcessFallback()) {
                        ensureServiceBound()
                    }
                }
            }
        }

        override fun onBindingDied(name: ComponentName?) {
            handleBindFailure("UserService binding died")
        }

        override fun onNullBinding(name: ComponentName?) {
            handleBindFailure("UserService returned null binder")
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        clearConnectionHandles(
            errorKind = ShizukuErrorKind.SERVICE_STOPPED,
            binderAlive = false,
            hasPerm = false,
        )
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    clearConnectionHandles(
                        errorKind = ShizukuErrorKind.PERMISSION_DENIED,
                        binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false),
                        hasPerm = false,
                    )
                } else {
                    _state.update {
                        it.copy(
                            hasPermission = true,
                            bindTimedOut = false,
                            errorKind = ShizukuErrorKind.NONE,
                            errorDetail = null,
                        )
                    }
                    ensureServiceBound()
                }
            }
        }

    init {
        // Register dead/permission listeners before sticky binder listener so callbacks never race.
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
    }

    fun refreshStatus() {
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                val installed = binderAlive || detectInstalledProviderPackage() != null
                val version = if (binderAlive) runCatching { Shizuku.getVersion() }.getOrDefault(-1) else -1
                val hasPerm = if (binderAlive) {
                    runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
                        .getOrDefault(false)
                } else {
                    false
                }
                Triple(installed, binderAlive to version, hasPerm)
            }
            val installed = snapshot.first
            val binderAlive = snapshot.second.first
            val version = snapshot.second.second
            val hasPerm = snapshot.third

            if (!binderAlive || !hasPerm) {
                bindWatchdogJob?.cancel()
                isBindingRequested = false
                shellService = null
                remoteProcessActive = false
            }

            _state.update { prev ->
                val activeBind = binderAlive && hasPerm
                val nextErrorKind = when {
                    !installed -> ShizukuErrorKind.NOT_INSTALLED
                    !binderAlive -> ShizukuErrorKind.NOT_RUNNING
                    !hasPerm -> if (prev.errorKind == ShizukuErrorKind.PERMISSION_DENIED) {
                        ShizukuErrorKind.PERMISSION_DENIED
                    } else {
                        ShizukuErrorKind.NONE
                    }
                    prev.bindTimedOut -> prev.errorKind
                    else -> ShizukuErrorKind.NONE
                }
                prev.copy(
                    isShizukuInstalled = installed,
                    isBinderAlive = binderAlive,
                    shizukuVersion = version,
                    hasPermission = hasPerm,
                    isServiceBound = if (activeBind) prev.isServiceBound else false,
                    usingRemoteProcessFallback = if (activeBind) prev.usingRemoteProcessFallback else false,
                    isBinding = if (activeBind) prev.isBinding else false,
                    bindTimedOut = if (activeBind) prev.bindTimedOut else false,
                    serviceUid = if (activeBind) prev.serviceUid else -1,
                    errorKind = nextErrorKind,
                    errorDetail = if (activeBind && prev.bindTimedOut) prev.errorDetail else null,
                )
            }

            if (binderAlive && hasPerm && shellService == null && !remoteProcessActive && !isBindingRequested) {
                ensureServiceBound()
            }
        }
    }

    fun requestPermission() {
        scope.launch {
            val binderAlive = withContext(Dispatchers.IO) {
                runCatching { Shizuku.pingBinder() }.getOrDefault(false)
            }
            if (!binderAlive) {
                refreshStatus()
                return@launch
            }
            val granted = withContext(Dispatchers.IO) {
                runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
                    .getOrDefault(false)
            }
            if (granted) {
                _state.update {
                    it.copy(
                        hasPermission = true,
                        errorKind = ShizukuErrorKind.NONE,
                        errorDetail = null,
                    )
                }
                ensureServiceBound()
                return@launch
            }

            runCatching {
                Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        errorKind = ShizukuErrorKind.BIND_FAILED,
                        errorDetail = err.message ?: err.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun ensureServiceBound() {
        if (shellService != null || remoteProcessActive || isBindingRequested) return
        scope.launch {
            if (shellService != null || remoteProcessActive || isBindingRequested) return@launch
            val (binderAlive, granted) = withContext(Dispatchers.IO) {
                val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                val perm = alive && runCatching {
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                }.getOrDefault(false)
                alive to perm
            }
            if (!binderAlive || !granted) return@launch
            startBindAttempt()
        }
    }

    fun retryServiceBind() {
        bindWatchdogJob?.cancel()
        isBindingRequested = false
        shellService = null
        remoteProcessActive = false
        runCatching {
            Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
        }
        _state.update {
            it.copy(
                isServiceBound = false,
                usingRemoteProcessFallback = false,
                isBinding = false,
                bindTimedOut = false,
                errorKind = ShizukuErrorKind.NONE,
                errorDetail = null,
            )
        }
        refreshStatus()
    }

    fun detectInstalledProviderPackage(): String? {
        return PROVIDER_PACKAGES.firstOrNull { pkg ->
            runCatching {
                appContext.packageManager.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
        }
    }

    private fun startBindAttempt() {
        isBindingRequested = true
        _state.update {
            it.copy(
                isBinding = true,
                bindTimedOut = false,
                errorKind = ShizukuErrorKind.NONE,
                errorDetail = null,
            )
        }

        runCatching {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        }.onFailure { err ->
            handleBindFailure(err.message ?: err.javaClass.simpleName)
            return
        }

        bindWatchdogJob?.cancel()
        bindWatchdogJob = scope.launch {
            delay(FALLBACK_PROBE_DELAY_MS)
            if (shellService != null) return@launch

            if (tryActivateRemoteProcessFallback()) {
                return@launch
            }

            runCatching {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, false)
                Shizuku.bindUserService(userServiceArgs, serviceConnection)
            }

            delay(RETRY_TIMEOUT_MS)
            if (shellService != null || remoteProcessActive) return@launch

            if (tryActivateRemoteProcessFallback()) {
                return@launch
            }

            isBindingRequested = false
            val ver = withContext(Dispatchers.IO) {
                runCatching { Shizuku.getVersion() }.getOrDefault(-1)
            }
            _state.update {
                it.copy(
                    isBinding = false,
                    bindTimedOut = true,
                    errorKind = ShizukuErrorKind.BIND_TIMED_OUT,
                    errorDetail = "API $ver",
                )
            }
        }
    }

    private fun handleBindFailure(reason: String) {
        bindWatchdogJob?.cancel()
        isBindingRequested = false
        bindWatchdogJob = scope.launch {
            if (shellService != null || tryActivateRemoteProcessFallback()) return@launch
            _state.update {
                it.copy(
                    isBinding = false,
                    bindTimedOut = true,
                    errorKind = ShizukuErrorKind.BIND_FAILED,
                    errorDetail = reason,
                )
            }
        }
    }

    private suspend fun tryActivateRemoteProcessFallback(): Boolean {
        val probe = withContext(Dispatchers.IO) {
            executeViaRemoteProcess("id -u")
        }
        val binderStillAlive = withContext(Dispatchers.IO) {
            runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        }
        if (!binderStillAlive || shellService != null) return false
        if (probe == null || !probe.isSuccess) return false

        val uid = probe.stdout.trim().toIntOrNull()
            ?: withContext(Dispatchers.IO) { runCatching { Shizuku.getUid() }.getOrDefault(2000) }
        remoteProcessActive = true
        isBindingRequested = false
        _state.update {
            it.copy(
                usingRemoteProcessFallback = true,
                isBinding = false,
                bindTimedOut = false,
                serviceUid = uid,
                errorKind = ShizukuErrorKind.NONE,
                errorDetail = null,
            )
        }
        return true
    }

    private fun clearConnectionHandles(
        errorKind: ShizukuErrorKind,
        binderAlive: Boolean,
        hasPerm: Boolean,
        detail: String? = null,
    ) {
        bindWatchdogJob?.cancel()
        isBindingRequested = false
        shellService = null
        remoteProcessActive = false
        _state.update {
            it.copy(
                isBinderAlive = binderAlive,
                hasPermission = hasPerm,
                isServiceBound = false,
                usingRemoteProcessFallback = false,
                isBinding = false,
                bindTimedOut = false,
                serviceUid = -1,
                errorKind = errorKind,
                errorDetail = detail,
            )
        }
    }

    override suspend fun run(command: String): ShellResult =
        executeInternal(command, recordLog = true)

    override suspend fun runQuiet(command: String): ShellResult =
        executeInternal(command, recordLog = false)

    private suspend fun executeInternal(command: String, recordLog: Boolean): ShellResult =
        commandMutex.withLock {
            val service = shellService
            val result = if (service != null) {
                executeOnUserService(service, command)
            } else if (remoteProcessActive) {
                withContext(Dispatchers.IO) {
                    executeViaRemoteProcess(command) ?: ShellResult(
                        command = command,
                        exitCode = -1,
                        stdout = "",
                        stderr = "Shizuku remote process unavailable.",
                    )
                }
            } else {
                ShellResult(
                    command = command,
                    exitCode = -1,
                    stdout = "",
                    stderr = "Shizuku shell service is not connected.",
                )
            }

            if (recordLog || !result.isSuccess) {
                appendLog(result)
            }
            result
        }

    private suspend fun executeOnUserService(service: IShizuShellService, command: String): ShellResult {
        val rawAttempt = withContext(Dispatchers.IO) {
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
            }
        }
        return rawAttempt.getOrElse { err ->
            if (err is DeadObjectException || !service.asBinder().pingBinder()) {
                if (shellService === service) {
                    shellService = null
                    _state.update { it.copy(isServiceBound = false) }
                }
                val fallback = withContext(Dispatchers.IO) { executeViaRemoteProcess(command) }
                if (fallback != null && _state.value.hasPermission && _state.value.isBinderAlive) {
                    remoteProcessActive = true
                    _state.update {
                        it.copy(
                            usingRemoteProcessFallback = true,
                            serviceUid = if (fallback.uid >= 0) fallback.uid else it.serviceUid,
                        )
                    }
                    return fallback
                }
                ensureServiceBound()
            }
            ShellResult(
                command = command,
                exitCode = -1,
                stdout = "",
                stderr = err.message ?: "Remote execution error",
            )
        }
    }

    private fun executeViaRemoteProcess(command: String): ShellResult? {
        if (command.isBlank()) {
            return ShellResult(command = command, exitCode = -1, stdout = "", stderr = "Empty command")
        }
        val method = newProcessMethod ?: return null
        val startedAt = System.nanoTime()
        var process: ShizukuRemoteProcess? = null
        return try {
            val started = method.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                null,
            ) as ShizukuRemoteProcess
            process = started
            runCatching { started.outputStream.close() }

            val stdoutBuffer = StringBuffer()
            val stderrBuffer = StringBuffer()
            val outThread = Thread {
                readBoundedStream(started.inputStream, stdoutBuffer, MAX_OUTPUT_CHARS)
            }
            val errThread = Thread {
                readBoundedStream(started.errorStream, stderrBuffer, MAX_OUTPUT_CHARS)
            }
            outThread.start()
            errThread.start()

            val finished = try {
                started.waitForTimeout(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            } finally {
                // Ensure remote process does not linger if interrupted or timed out
            }
            if (!finished) {
                runCatching { started.destroy() }
            }
            outThread.join(1_000)
            errThread.join(1_000)
            runCatching { started.inputStream.close() }
            runCatching { started.errorStream.close() }

            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            val uid = runCatching { Shizuku.getUid() }.getOrDefault(2000)
            ShellResult(
                command = command,
                exitCode = if (finished) started.exitValue() else -2,
                stdout = stdoutBuffer.toString().trimEnd(),
                stderr = if (finished) {
                    stderrBuffer.toString().trimEnd()
                } else {
                    "Command timed out after ${COMMAND_TIMEOUT_SECONDS}s"
                },
                uid = uid,
                durationMs = durationMs,
            )
        } catch (t: Throwable) {
            runCatching { process?.destroy() }
            val cause = if (t is InvocationTargetException) t.cause ?: t else t
            when {
                cause is SecurityException -> {
                    clearConnectionHandles(
                        errorKind = ShizukuErrorKind.PERMISSION_DENIED,
                        binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false),
                        hasPerm = false,
                        detail = cause.message,
                    )
                    ShellResult(
                        command = command,
                        exitCode = -1,
                        stdout = "",
                        stderr = cause.message ?: "Shizuku permission revoked",
                    )
                }
                cause is DeadObjectException || !runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> {
                    clearConnectionHandles(
                        errorKind = ShizukuErrorKind.SERVICE_STOPPED,
                        binderAlive = false,
                        hasPerm = false,
                        detail = cause.message,
                    )
                    null
                }
                else -> null
            }
        }
    }

    private fun readBoundedStream(stream: InputStream, target: StringBuffer, maxChars: Int) {
        runCatching {
            stream.bufferedReader().use { reader ->
                val buf = CharArray(4096)
                var truncated = false
                while (true) {
                    val count = reader.read(buf)
                    if (count < 0) break
                    if (!truncated) {
                        val remaining = maxChars - target.length
                        if (remaining > 0) {
                            target.append(buf, 0, minOf(count, remaining))
                        }
                        if (target.length >= maxChars) {
                            truncated = true
                            target.append("\n...[truncated]")
                        }
                    }
                }
            }
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun destroy() {
        bindWatchdogJob?.cancel()
        scope.cancel()
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        runCatching {
            if (shellService != null || isBindingRequested) {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
            }
        }
        shellService = null
        remoteProcessActive = false
        isBindingRequested = false
    }

    private fun appendLog(result: CommandLogEntry) {
        _logs.update { current ->
            (listOf(result) + current).take(MAX_LOG_ENTRIES)
        }
    }

    private fun appendLog(result: ShellResult) {
        appendLog(
            CommandLogEntry(
                id = logIdGen.getAndIncrement(),
                timestampMs = System.currentTimeMillis(),
                command = result.command,
                exitCode = result.exitCode,
                stdout = result.stdout,
                stderr = result.stderr,
                uid = result.uid,
                durationMs = result.durationMs,
            )
        )
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private val PROVIDER_PACKAGES = listOf(
            "moe.shizuku.privileged.api",
            "eu.darken.porter",
            "roro.stellar.manager",
        )
        private const val SERVICE_TAG = "shizupulse-shell"
        private const val REQUEST_CODE_SHIZUKU = 2001
        private const val FALLBACK_PROBE_DELAY_MS = 2_500L
        private const val RETRY_TIMEOUT_MS = 3_500L
        private const val COMMAND_TIMEOUT_SECONDS = 12L
        private const val MAX_OUTPUT_CHARS = 128_000
        private const val MAX_LOG_ENTRIES = 120

        private val newProcessMethod: Method? by lazy {
            runCatching {
                Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java,
                ).apply { isAccessible = true }
            }.getOrNull()
        }
    }
}
