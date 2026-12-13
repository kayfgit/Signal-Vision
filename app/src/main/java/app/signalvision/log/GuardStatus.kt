package app.signalvision.log

/** Why Tracker Guard can't check, in plain words, with what fixes it. */
enum class GuardProblem(val text: String, val action: String?) {
    NO_LOCATION_PERMISSION("Needs location access", "Allow"),
    NO_BACKGROUND_LOCATION("Needs location set to “Allow all the time”", "Allow"),
    NO_BLUETOOTH_PERMISSION("Needs nearby-devices access", "Allow"),
    BLUETOOTH_OFF("Bluetooth is off", "Turn on"),
    LOCATION_OFF("Location is off", "Turn on"),
    NO_FIX("Couldn't get your location last time", null),
    NO_BLUETOOTH("This phone has no Bluetooth LE", null)
}

/**
 * Tracker Guard's state, as shown: whether it's on, and how the last background check went.
 * @property lastCheckWallMs clock time of the last check, or null if none ran yet.
 * @property trackersHeard trackers heard in the last check.
 * @property problem why the last check couldn't run (or couldn't place what it heard).
 */
data class GuardStatus(
    val enabled: Boolean = false,
    val lastCheckWallMs: Long? = null,
    val trackersHeard: Int = 0,
    val problem: GuardProblem? = null
) {
    /** "Checked 4 min ago · 1 tracker nearby". */
    fun summary(nowWallMs: Long): String {
        if (!enabled) return "Off"
        val last = lastCheckWallMs ?: return "On · first check within 15 min"
        val ago = ((nowWallMs - last) / 60_000L).coerceAtLeast(0)
        val whenText = when {
            ago < 1 -> "just now"
            ago < 60 -> "$ago min ago"
            ago < 48 * 60 -> "${ago / 60} h ago"
            else -> "${ago / (24 * 60)} days ago"
        }
        val heard = when (trackersHeard) {
            0 -> "no trackers nearby"
            1 -> "1 tracker nearby"
            else -> "$trackersHeard trackers nearby"
        }
        return "Checked $whenText · $heard"
    }

    /** Android delays checks when the phone is idle; much longer than that without one means something stops them. */
    fun overdue(nowWallMs: Long): Boolean = enabled && lastCheckWallMs != null && nowWallMs - lastCheckWallMs > OVERDUE_MS

    companion object {
        const val OVERDUE_MS = 3 * 60 * 60_000L
    }
}
