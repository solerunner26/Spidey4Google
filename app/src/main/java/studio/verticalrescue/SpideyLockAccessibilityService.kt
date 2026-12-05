package studio.verticalrescue

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings as SystemSettings
import android.view.accessibility.AccessibilityEvent

/**
 * Minimal, privacy-safe AccessibilityService used strictly to lock the Pixel 10 Pro screen
 * via GLOBAL_ACTION_LOCK_SCREEN when the user double-taps empty Home Screen wallpaper.
 *
 * Unlike legacy DeviceAdmin lockNow(), GLOBAL_ACTION_LOCK_SCREEN preserves Ultrasonic
 * Fingerprint Unlock and Face Unlock. canRetrieveWindowContent is explicitly false.
 */
class SpideyLockAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally unused: this service never reads or inspects screen content.
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: SpideyLockAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabled = SystemSettings.Secure.getString(
                context.contentResolver,
                SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val expected = ComponentName(context, SpideyLockAccessibilityService::class.java).flattenToString()
            val shortName = ComponentName(context, SpideyLockAccessibilityService::class.java).flattenToShortString()
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) || it.equals(shortName, ignoreCase = true) }
        }

        fun lockScreen(): Boolean {
            val svc = instance ?: return false
            return svc.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }
    }
}
