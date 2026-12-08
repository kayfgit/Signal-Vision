package app.signalvision.detect

/**
 * Decides which [TorchPhase] a frame belongs to. Torches and cameras lag behind a switch command,
 * so frames shortly after a switch are [TorchPhase.TRANSITION] and ignored by blink-mode scoring.
 */
object TorchClock {
    /** How long the torch stays on, then off, in blink mode. */
    const val BLINK_MS = 700L

    /** Frames this soon after a switch may still show the old torch state. */
    const val SETTLE_MS = 300L

    fun phase(mode: ScanMode, torchOn: Boolean, msSinceSwitch: Long): TorchPhase = when {
        mode != ScanMode.GLINT_BLINK -> TorchPhase.NONE
        msSinceSwitch < SETTLE_MS -> TorchPhase.TRANSITION
        torchOn -> TorchPhase.ON
        else -> TorchPhase.OFF
    }
}
