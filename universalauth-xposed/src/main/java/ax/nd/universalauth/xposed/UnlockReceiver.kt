package ax.nd.universalauth.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Context.RECEIVER_EXPORTED
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import ax.nd.universalauth.xposed.common.XposedConstants.ACTION_UNLOCK_DEVICE
import ax.nd.universalauth.xposed.common.XposedConstants.ACTION_WAIT_FOR_SWIPE
import ax.nd.universalauth.xposed.common.XposedConstants.ACTION_CONFIRM_SWIPE
import ax.nd.universalauth.xposed.common.XposedConstants.PERMISSION_UNLOCK_DEVICE
import de.robv.android.xposed.XposedHelpers

object UnlockReceiver {
    private val TAG = UnlockReceiver::class.simpleName
    private val ATTACH_KEY = "${UnlockReceiver::class.qualifiedName}.attach-key"

    fun setup(context: Context, attachTo: Any, exec: (intent: Intent, receiver: BroadcastReceiver) -> Boolean): BroadcastReceiver {
        val intentFilter = IntentFilter(ACTION_UNLOCK_DEVICE).apply {
            addAction(ACTION_WAIT_FOR_SWIPE)
            addAction(ACTION_CONFIRM_SWIPE)
        }
        val unlockReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!isOrderedBroadcast || !intentFilter.hasAction(intent.action)) return
                try {
                    resultCode = if (exec(intent, this)) android.app.Activity.RESULT_OK
                        else android.app.Activity.RESULT_FIRST_USER
                } catch (throwable: Throwable) {
                    Log.e(TAG, "Failed to unlock device!", throwable)
                }
            }
        }

        // Register broadcastReceiver for IPC
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(unlockReceiver, intentFilter, PERMISSION_UNLOCK_DEVICE, null, RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(unlockReceiver, intentFilter, PERMISSION_UNLOCK_DEVICE, null)
        }

        XposedHelpers.setAdditionalInstanceField(attachTo, ATTACH_KEY, unlockReceiver)

        return unlockReceiver
    }

    fun teardown(context: Context, attachTo: Any) {
        val receiver = XposedHelpers.removeAdditionalInstanceField(attachTo, ATTACH_KEY) as BroadcastReceiver?
        if (receiver != null) {
            try {
                context.unregisterReceiver(receiver)
            } catch(e: IllegalArgumentException) {
                // Receiver never registered?
                Log.w(TAG, "Failed to unregister unlock receiver", e)
            }
        }
    }
}