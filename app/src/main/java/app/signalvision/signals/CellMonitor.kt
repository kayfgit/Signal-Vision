package app.signalvision.signals

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoTdscdma
import android.telephony.CellInfoWcdma
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the mobile network cells the phone hears (serving and neighbours), as the phone's modem
 * reports them. Only reads: nothing is sent to the network. Needs location permission, like Wi-Fi scans.
 */
class CellMonitor(context: Context) {
    private val app = context.applicationContext
    private val tm = app.getSystemService(TelephonyManager::class.java)

    fun hasPermission() =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Fresh readings where Android allows a refresh (Android 10+), the last known ones otherwise. */
    @SuppressLint("MissingPermission") // checked by hasPermission()
    suspend fun read(): List<CellReading> {
        if (tm == null || !hasPermission()) return emptyList()
        val infos: List<CellInfo> = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                    suspendCancellableCoroutine { cont ->
                        tm.requestCellInfoUpdate(
                            app.mainExecutor,
                            object : TelephonyManager.CellInfoCallback() {
                                override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                                    if (cont.isActive) cont.resume(cellInfo)
                                }

                                override fun onError(errorCode: Int, detail: Throwable?) {
                                    if (cont.isActive) cont.resume(tm.allCellInfo.orEmpty())
                                }
                            }
                        )
                    }
                } ?: tm.allCellInfo.orEmpty()
            } else {
                tm.allCellInfo.orEmpty()
            }
        } catch (_: SecurityException) {
            emptyList()
        }
        return Cells.sorted(infos.mapNotNull(::toReading))
    }

    private fun toReading(c: CellInfo): CellReading? {
        val reg = c.isRegistered
        val op = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> c.cellIdentity.operatorAlphaShort
            Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> null
            c is CellInfoLte -> c.cellIdentity.operatorAlphaShort
            c is CellInfoWcdma -> c.cellIdentity.operatorAlphaShort
            c is CellInfoGsm -> c.cellIdentity.operatorAlphaShort
            else -> null
        }?.toString()
        return when {
            c is CellInfoLte -> CellReading("LTE", c.cellSignalStrength.dbm, c.cellSignalStrength.level, reg, op)

            c is CellInfoWcdma -> CellReading("3G", c.cellSignalStrength.dbm, c.cellSignalStrength.level, reg, op)

            c is CellInfoGsm -> CellReading("2G", c.cellSignalStrength.dbm, c.cellSignalStrength.level, reg, op)

            c is CellInfoCdma -> CellReading("CDMA", c.cellSignalStrength.dbm, c.cellSignalStrength.level, reg, op)

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && c is CellInfoNr ->
                CellReading("5G", c.cellSignalStrength.dbm, c.cellSignalStrength.level, reg, op)

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && c is CellInfoTdscdma ->
                CellReading("3G", c.cellSignalStrength.dbm, c.cellSignalStrength.level, reg, op)

            else -> null
        }
    }

    private companion object {
        const val REFRESH_TIMEOUT_MS = 2_500L
    }
}
