package ax.nd.faceunlock.pref

import android.content.Context

class Prefs(context: Context) {
    // Retain the default preference file used by previous Astra versions.
    val store = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
    var unlockAnimation: String
        get() = store.getString(PrefKeys.UNLOCK_ANIMATION, null) ?: "mode_unlock_fading"
        set(value) { store.edit().putString(PrefKeys.UNLOCK_ANIMATION, value).apply() }
    var earlyUnlockHook: Boolean
        get() = store.getBoolean(PrefKeys.EARLY_UNLOCK_HOOK, false)
        set(value) { store.edit().putBoolean(PrefKeys.EARLY_UNLOCK_HOOK, value).apply() }
    var requireFirstUnlock: Boolean
        get() = store.getBoolean(PrefKeys.REQUIRE_FIRST_UNLOCK, true)
        set(value) { store.edit().putBoolean(PrefKeys.REQUIRE_FIRST_UNLOCK, value).apply() }
    var bypassKeyguard: Boolean
        get() = store.getBoolean(PrefKeys.BYPASS_KEYGUARD, true)
        set(value) { store.edit().putBoolean(PrefKeys.BYPASS_KEYGUARD, value).apply() }
}
