package io.github.ezn24.droidcar.notifications

import android.app.Notification
import io.github.ezn24.droidcar.safety.AppGatePolicy

internal fun shouldShowNotificationBanner(
    self: Boolean,
    ongoing: Boolean,
    summary: Boolean,
    media: Boolean,
    hasText: Boolean,
): Boolean = !self && !ongoing && !summary && !media && hasText

/** What a banner may show while driving (CarPlay guide pp.51-52). */
internal enum class DrivingBannerAction { SHOW, REDACT, HIDE }

/**
 * Driving notification policy (guide pp.51-52): communication, EV charging, parking, public safety and
 * driving-task notifications may appear; message content is never shown (REDACT to a generic title);
 * everything else is suppressed while moving. Android categories are the primary signal, with the
 * known chat/social package list as fallback for apps that leave the category unset. Pure, unit-tested.
 *
 * [redactEnabled] / [policyEnabled] are the two user switches; with both off this returns SHOW.
 */
internal fun drivingBannerAction(
    category: String?,
    packageName: String,
    driving: Boolean,
    redactEnabled: Boolean,
    policyEnabled: Boolean,
): DrivingBannerAction {
    if (!driving || (!redactEnabled && !policyEnabled)) return DrivingBannerAction.SHOW
    val messageLike =
        category == Notification.CATEGORY_MESSAGE ||
            category == Notification.CATEGORY_SOCIAL ||
            category == Notification.CATEGORY_EMAIL ||
            (category == null && packageName in AppGatePolicy.KNOWN_BLOCKED_PACKAGES)
    if (messageLike) return if (redactEnabled) DrivingBannerAction.REDACT else DrivingBannerAction.SHOW
    if (!policyEnabled) return DrivingBannerAction.SHOW
    return when (category) {
        // Allowed while driving: calls, navigation/driving task, alarms, reminders, events, status
        // (EV charging / parking apps post as status or service), public safety (alarm / error).
        Notification.CATEGORY_CALL,
        Notification.CATEGORY_NAVIGATION,
        Notification.CATEGORY_ALARM,
        Notification.CATEGORY_REMINDER,
        Notification.CATEGORY_EVENT,
        Notification.CATEGORY_STATUS,
        Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_ERROR,
        Notification.CATEGORY_SYSTEM,
        -> DrivingBannerAction.SHOW
        // Promo, recommendation, progress, workout and uncategorised noise wait until parked.
        else -> DrivingBannerAction.HIDE
    }
}
