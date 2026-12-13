package io.github.ezn24.droidcar.safety

import android.content.pm.ApplicationInfo

/**
 * Park-gate policy (CarPlay guide pp.5-8: no gaming/social, nothing unrelated to driving while moving).
 * Conservative by design: only known video/game/social/chat apps are blocked while driving. Maps, music,
 * car-app hosts and DroidCar itself always pass, an explicit user allowlist wins, and apps whose category
 * is undeclared (the majority) pass — ApplicationInfo.category is developer-declared and too sparse to be
 * the sole gate. Pure function, pinned by unit tests.
 */
enum class GateDecision { ALLOW, BLOCK_PARKED }

object AppGatePolicy {
    /** Well-known video / social / chat packages whose category metadata is often missing or misleading. */
    val KNOWN_BLOCKED_PACKAGES: Set<String> =
        setOf(
            // Video
            "com.google.android.youtube",
            "com.netflix.mediaclient",
            "com.disney.disneyplus",
            "com.amazon.avod.thirdpartyclient",
            "com.hbo.hbonow",
            "tv.twitch.android.app",
            // Social / short video
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.instagram.android",
            "com.facebook.katana",
            "com.twitter.android",
            "com.x.android",
            "com.snapchat.android",
            "com.reddit.frontpage",
            "com.pinterest",
            // Chat (typing/reading while driving; calls stay available through the call card)
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "jp.naver.line.android",
            "com.facebook.orca",
            "org.thoughtcrime.securesms",
            "com.discord",
            "com.tencent.mm",
            "com.kakao.talk",
            "com.viber.voip",
            "com.skype.raider",
        )

    private val BLOCKED_CATEGORIES: Set<Int> =
        setOf(
            ApplicationInfo.CATEGORY_VIDEO,
            ApplicationInfo.CATEGORY_GAME,
            ApplicationInfo.CATEGORY_SOCIAL,
        )

    fun decide(
        packageName: String,
        category: Int,
        isMap: Boolean,
        isMusic: Boolean,
        isOwnPackage: Boolean,
        driving: Boolean,
        restrictionsEnabled: Boolean,
        userAllowed: Set<String> = emptySet(),
    ): GateDecision {
        if (!driving || !restrictionsEnabled) return GateDecision.ALLOW
        if (isOwnPackage || isMap || isMusic) return GateDecision.ALLOW
        if (packageName in userAllowed) return GateDecision.ALLOW
        if (packageName in KNOWN_BLOCKED_PACKAGES) return GateDecision.BLOCK_PARKED
        if (category in BLOCKED_CATEGORIES) return GateDecision.BLOCK_PARKED
        return GateDecision.ALLOW
    }
}
