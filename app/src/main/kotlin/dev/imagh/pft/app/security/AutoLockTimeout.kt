package dev.imagh.pft.app.security

import java.util.concurrent.TimeUnit

private const val HALF_MINUTE_SECONDS = 30
private const val ONE_MINUTE_SECONDS = 60
private const val FIVE_MINUTES_SECONDS = 300
private const val FIFTEEN_MINUTES_SECONDS = 900

/**
 * "Lock after": how long the app may be in the background before it locks again (plan HD6).
 *
 * The choice is stored as a number of seconds under the setting [AutoLockTimeout.SETTING_KEY]; [parse] and [format] are
 * the two ends of that. The entries are fixed: each one's [seconds] is what a stored value must match.
 *
 * @property seconds the time in the background, in seconds, from which a return finds the app locked.
 */
enum class AutoLockTimeout(
    val seconds: Int,
) {
    /** Any trip to the background locks. */
    IMMEDIATELY(0),

    /** Thirty seconds. */
    S30(HALF_MINUTE_SECONDS),

    /** One minute, the default. */
    M1(ONE_MINUTE_SECONDS),

    /** Five minutes. */
    M5(FIVE_MINUTES_SECONDS),

    /** Fifteen minutes. */
    M15(FIFTEEN_MINUTES_SECONDS),
    ;

    /** [seconds] in milliseconds, the unit of the lock's ticker. */
    val millis: Long get() = TimeUnit.SECONDS.toMillis(seconds.toLong())

    /** The stored form: see [SETTING_KEY] and [parse]. */
    companion object {
        /** The key of the setting that holds the choice, read and written only through `SettingsService`. */
        const val SETTING_KEY = "auto_lock_seconds"

        /**
         * The option for a stored value, which is untrusted. Null (nothing chosen yet, or before setup) is the
         * default, [M1]. A value that is not exactly one [format] writes is [IMMEDIATELY], so a tampered or garbled
         * value can only make the lock stricter. It never throws.
         */
        fun parse(stored: String?): AutoLockTimeout =
            if (stored == null) M1 else entries.firstOrNull { format(it) == stored } ?: IMMEDIATELY

        /** The value to store for [option]: its seconds in decimal. */
        fun format(option: AutoLockTimeout): String = option.seconds.toString()
    }
}
