package de.sonosmusiccontroller.app.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

enum class SimpleCallState {
    IDLE,
    RINGING,
    OFFHOOK,
}

sealed class CallTransition {
    data object None : CallTransition()
    data object PausePlaying : CallTransition()
    data class Resume(val deviceIds: List<String>) : CallTransition()
}

/**
 * Reine JVM-testbare Zustandsmaschine für automatisches Pausieren und Fortsetzen bei Anrufen.
 */
class CallPauseStateMachine(
    private val pausedDeviceIds: MutableList<String> = mutableListOf(),
) {
    private var currentState: SimpleCallState = SimpleCallState.IDLE
    private var pausedForCurrentCall: Boolean = false

    fun onCallStateChanged(
        newState: SimpleCallState,
        enabled: Boolean,
        resumeAfterCall: Boolean,
    ): CallTransition {
        val previousState = currentState
        currentState = newState

        if (!enabled) {
            clear()
            return CallTransition.None
        }

        return when (newState) {
            SimpleCallState.RINGING, SimpleCallState.OFFHOOK -> {
                if (previousState == SimpleCallState.IDLE && !pausedForCurrentCall) {
                    pausedForCurrentCall = true
                    CallTransition.PausePlaying
                } else {
                    CallTransition.None
                }
            }

            SimpleCallState.IDLE -> {
                val wasInCall = previousState == SimpleCallState.RINGING ||
                    previousState == SimpleCallState.OFFHOOK ||
                    pausedForCurrentCall
                pausedForCurrentCall = false
                if (wasInCall && resumeAfterCall && pausedDeviceIds.isNotEmpty()) {
                    val toResume = pausedDeviceIds.toList()
                    pausedDeviceIds.clear()
                    CallTransition.Resume(toResume)
                } else {
                    pausedDeviceIds.clear()
                    CallTransition.None
                }
            }
        }
    }

    fun recordPausedDevices(deviceIds: List<String>) {
        pausedDeviceIds.clear()
        pausedDeviceIds.addAll(deviceIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct())
    }

    fun clear() {
        pausedDeviceIds.clear()
        pausedForCurrentCall = false
    }
}

class CallStateMonitor(
    private val context: Context,
    private val onPausePlaying: () -> Unit,
    private val onResume: (List<String>) -> Unit,
) {
    private val appContext = context.applicationContext
    private val telephonyManager: TelephonyManager? =
        appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val stateMachine = CallPauseStateMachine()

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var resumeAfterCall: Boolean = true

    @Volatile
    private var registered: Boolean = false

    private var telephonyCallback: Any? = null

    @Suppress("DEPRECATION")
    private var legacyListener: PhoneStateListener? = null

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun updateConfig(enabled: Boolean, resumeAfterCall: Boolean) {
        this.enabled = enabled
        this.resumeAfterCall = resumeAfterCall
        if (!enabled) {
            stop()
        } else {
            startIfPermitted()
        }
    }

    fun recordPausedDevices(ids: List<String>) {
        synchronized(stateMachine) {
            stateMachine.recordPausedDevices(ids)
        }
    }

    fun stop() {
        val tm = telephonyManager
        if (tm != null && registered) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = telephonyCallback as? TelephonyCallback
                if (cb != null) {
                    runCatching { tm.unregisterTelephonyCallback(cb) }
                }
                telephonyCallback = null
            } else {
                @Suppress("DEPRECATION")
                val listener = legacyListener
                if (listener != null) {
                    @Suppress("DEPRECATION")
                    runCatching { tm.listen(listener, PhoneStateListener.LISTEN_NONE) }
                }
                legacyListener = null
            }
        }
        registered = false
        synchronized(stateMachine) {
            stateMachine.clear()
        }
    }

    private fun startIfPermitted() {
        if (registered) return
        if (!hasPermission()) return
        val tm = telephonyManager ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            registerModernCallback(tm)
        } else {
            registerLegacyListener(tm)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerModernCallback(tm: TelephonyManager) {
        val callback = ModernCallStateCallback { state -> handleTelephonyState(state) }
        runCatching {
            tm.registerTelephonyCallback(appContext.mainExecutor, callback)
            telephonyCallback = callback
            registered = true
        }
    }

    @Suppress("DEPRECATION")
    private fun registerLegacyListener(tm: TelephonyManager) {
        val listener = object : PhoneStateListener() {
            @Deprecated("Deprecated in Java")
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                handleTelephonyState(state)
            }
        }
        runCatching {
            tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            legacyListener = listener
            registered = true
        }
    }

    private fun handleTelephonyState(telephonyState: Int) {
        val simpleState = when (telephonyState) {
            TelephonyManager.CALL_STATE_IDLE -> SimpleCallState.IDLE
            TelephonyManager.CALL_STATE_RINGING -> SimpleCallState.RINGING
            TelephonyManager.CALL_STATE_OFFHOOK -> SimpleCallState.OFFHOOK
            else -> return
        }
        val transition = synchronized(stateMachine) {
            stateMachine.onCallStateChanged(
                newState = simpleState,
                enabled = enabled,
                resumeAfterCall = resumeAfterCall,
            )
        }
        when (transition) {
            CallTransition.None -> Unit
            CallTransition.PausePlaying -> onPausePlaying()
            is CallTransition.Resume -> onResume(transition.deviceIds)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private class ModernCallStateCallback(
        private val onStateChanged: (Int) -> Unit,
    ) : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            onStateChanged(state)
        }
    }
}
