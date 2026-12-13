package io.github.ezn24.droidcar.notifications

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationBannerPolicyTest {
    @Test
    fun onlyContentNotificationsBecomeBanners() {
        assertTrue(shouldShowNotificationBanner(false, false, false, false, true))
        assertFalse(shouldShowNotificationBanner(true, false, false, false, true))
        assertFalse(shouldShowNotificationBanner(false, true, false, false, true))
        assertFalse(shouldShowNotificationBanner(false, false, true, false, true))
        assertFalse(shouldShowNotificationBanner(false, false, false, true, true))
        assertFalse(shouldShowNotificationBanner(false, false, false, false, false))
    }

    @Test
    fun drivingPolicyRedactsMessagesAndHidesNoise() {
        fun action(
            category: String?,
            pkg: String = "com.example.app",
            driving: Boolean = true,
            redact: Boolean = true,
            policy: Boolean = true,
        ) = drivingBannerAction(category, pkg, driving, redact, policy)

        // Message content never shows while driving (guide p.51).
        assertEquals(DrivingBannerAction.REDACT, action(Notification.CATEGORY_MESSAGE))
        assertEquals(DrivingBannerAction.REDACT, action(Notification.CATEGORY_SOCIAL))
        assertEquals(DrivingBannerAction.REDACT, action(Notification.CATEGORY_EMAIL))
        assertEquals(DrivingBannerAction.REDACT, action(null, "com.whatsapp"))
        // Driving-relevant categories pass (communication / navigation / EV-parking status / safety).
        assertEquals(DrivingBannerAction.SHOW, action(Notification.CATEGORY_CALL))
        assertEquals(DrivingBannerAction.SHOW, action(Notification.CATEGORY_NAVIGATION))
        assertEquals(DrivingBannerAction.SHOW, action(Notification.CATEGORY_STATUS))
        assertEquals(DrivingBannerAction.SHOW, action(Notification.CATEGORY_ALARM))
        // Everything else waits until parked.
        assertEquals(DrivingBannerAction.HIDE, action(Notification.CATEGORY_PROMO))
        assertEquals(DrivingBannerAction.HIDE, action(null))
        // Parked or switches off: unchanged behavior.
        assertEquals(DrivingBannerAction.SHOW, action(Notification.CATEGORY_MESSAGE, driving = false))
        assertEquals(DrivingBannerAction.SHOW, action(Notification.CATEGORY_MESSAGE, redact = false, policy = false))
        assertEquals(DrivingBannerAction.SHOW, action(Notification.CATEGORY_PROMO, policy = false))
    }
}
