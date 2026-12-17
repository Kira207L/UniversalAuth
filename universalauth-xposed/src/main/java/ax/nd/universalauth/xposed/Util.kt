package ax.nd.universalauth.xposed

import android.app.ActivityManager


object Util {
    private val activityManagerGetCurrentUser =
        ActivityManager::class.java.getDeclaredMethod("getCurrentUser").apply { isAccessible = true }

    fun getCurrentUser(): Int {
        return activityManagerGetCurrentUser.invoke(null) as Int
    }
}