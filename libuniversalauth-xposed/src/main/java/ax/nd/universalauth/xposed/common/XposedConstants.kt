package ax.nd.universalauth.xposed.common

object XposedConstants {
    const val EXTRA_VERIFIED = "ax.nd.universalauth.verified"
    const val EXTRA_LOCKED_AT = "ax.nd.universalauth.locked-at"
    const val EXTRA_ISSUED = "ax.nd.universalauth.issued"
    const val EXTRA_USER = "ax.nd.universalauth.user"
    // Separate actions ensure an older module cannot mistake a wait for an immediate unlock.
    const val ACTION_WAIT_FOR_SWIPE = "ax.nd.universalauth.wait-swipe"
    const val ACTION_CONFIRM_SWIPE = "ax.nd.universalauth.confirm-swipe"
    const val EXTRA_SWIPE_CALLBACK = "ax.nd.universalauth.swipe-callback"
    const val SWIPE_LISTENING = 1
    const val SWIPE_UNAVAILABLE = 2
    const val SWIPE_OBSERVED = 3
    const val SWIPE_CONTROL_ONLY = 4
    const val SWIPE_CONTROL_UP = 5
    const val SWIPE_CONTROL_OBSERVED = 6
    const val EXTRA_SWIPE_CONTROL = "ax.nd.universalauth.swipe-control"
    // Only non-sensitive capability flags are returned to the signed app.
    const val EXTRA_SWIPE_PROTOCOL = "ax.nd.universalauth.swipe-protocol"
    const val SWIPE_PROTOCOL = 2
    const val EXTRA_CONTROL_STATUS = "ax.nd.universalauth.control-status"
    const val CONTROL_OFF = 0
    const val CONTROL_VERIFIED = 1
    const val CONTROL_UNKNOWN = 2
    const val CONTROL_CONFLICT = 3
    const val EXTRA_CONTROL_UID = "ax.nd.universalauth.control-uid"
    const val ACTION_UNLOCK_DEVICE = "ax.nd.universalauth.unlock-device"
    const val EXTRA_UNLOCK_MODE = "ax.nd.universalauth.unlock-device.unlock-mode"
    const val EXTRA_BYPASS_KEYGUARD = "ax.nd.universalauth.unlock-device.bypass-keyguard"
    const val ACTION_EARLY_UNLOCK = "ax.nd.universalauth.early-unlock"
    const val EXTRA_EARLY_UNLOCK_MODE = "ax.nd.universalauth.early-unlock.mode"

    const val PERMISSION_UNLOCK_DEVICE = "ax.nd.universalauth.permission.SIGNED_UNLOCK"

    /**
     * From com.android.systemui.statusbar.phone.BiometricUnlockController
     */
    const val MODE_NONE = 0
    const val MODE_WAKE_AND_UNLOCK = 1 // No animation
    const val MODE_WAKE_AND_UNLOCK_PULSING = 2 // No animation
    const val MODE_UNLOCK_COLLAPSING = 5
    const val MODE_UNLOCK_FADING = 7 // Animated
    const val MODE_DISMISS_BOUNCER = 8
}