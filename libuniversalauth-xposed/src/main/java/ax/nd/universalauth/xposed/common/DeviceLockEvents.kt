package ax.nd.universalauth.xposed.common

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.lang.reflect.Proxy
import java.util.concurrent.Executor

/** Public API 36.1, called reflectively while Astra targets SDK 35.
 * Only hosts already authorized by Android can subscribe. Older ROMs rely on
 * protected screen events and explicit KeyguardManager queries instead.
 */
object DeviceLockEvents {
    @JvmStatic
    fun subscribe(context: Context, callback: Runnable): Runnable? {
        if (Build.VERSION.SDK_INT < 36 || context.checkSelfPermission(
                "android.permission.SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE") != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            val manager = context.getSystemService(KeyguardManager::class.java)
            val api = KeyguardManager::class.java
            val type = Class.forName("android.app.KeyguardManager\$DeviceLockedStateListener")
            val listener = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                when (method.name) {
                    "onDeviceLockedStateChanged" -> { callback.run(); null }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    "toString" -> "AstraDeviceLockListener"
                    else -> null
                }
            }
            val remove = api.getMethod("removeDeviceLockedStateListener", type)
            api.getMethod("addDeviceLockedStateListener", Executor::class.java, type)
                .invoke(manager, context.mainExecutor, listener)
            Runnable { runCatching { remove.invoke(manager, listener) } }
        }.getOrNull()
    }
}
