package com.poco.opthelper.next.core.switchboard

import com.poco.opthelper.next.core.root.EngineClient
import com.poco.opthelper.next.core.root.RootExecutor

data class SwitchboardState(
    val wifiScanOn: Boolean? = null,
    val castBlocked: Boolean? = null,
    val gmsBodySensorsAllowed: Boolean? = null,
    val locationOn: Boolean? = null,
    val nfcOn: Boolean? = null,
    val bluetoothOn: Boolean? = null,
    val mobileDataOn: Boolean? = null,
    val dozeState: String = "UNKNOWN",
    val forceIdle: Boolean? = null,
    val refreshMode60Hz: Boolean? = null,
    val hmaOssStatus: String = "UNKNOWN"
)

/**
 * Exact HyperOS-verified individual switches, 3 one-tap profiles,
 * HyperOS interference probe (POKE), and read-only HMA-OSS status reader.
 */
class SwitchboardController(private val root: RootExecutor) {
    companion object {
        const val CAST_FLAG = "/data/adb/modules/poco_appops_standby/cast_blocked"
        const val REFRESH_SCRIPT = "/data/adb/modules/poco_x7pro_optimizer/scripts/04-display-refresh.sh"
    }

    suspend fun readState(): SwitchboardState {
        val script = """
            echo "WIFI_SCAN=${'$'}(settings get global wifi_scan_always_enabled 2>/dev/null)"
            echo "CAST_CNT=${'$'}(iptables -S OUTPUT 2>/dev/null | grep -c '224.0.0.251' || true)"
            echo "BODY_S=${'$'}(dumpsys package com.google.android.gms 2>/dev/null | grep -c 'android.permission.BODY_SENSORS: granted=true' || true)"
            echo "LOC=${'$'}(cmd location is-location-enabled 2>/dev/null)"
            echo "NFC=${'$'}(dumpsys nfc 2>/dev/null | grep -c 'mState=on' || true)"
            echo "BT=${'$'}(settings get global bluetooth_on 2>/dev/null)"
            echo "DATA=${'$'}(settings get global mobile_data 2>/dev/null)"
            echo "DOZE=${'$'}(dumpsys deviceidle get deep 2>/dev/null)"
            echo "FORCE=${'$'}(dumpsys deviceidle get force 2>/dev/null)"
            echo "SMART_FPS=${'$'}(settings get system is_smart_fps 2>/dev/null)"
            echo "URR=${'$'}(settings get secure user_refresh_rate 2>/dev/null)"
            if [ -d /data/adb/modules/hma_oss_zygisk ]; then
              if [ -f /data/adb/modules/hma_oss_zygisk/disable ]; then echo "HMA=DISABLED"; else echo "HMA=ACTIVE"; fi
            else
              echo "HMA=ABSENT"
            fi
        """.trimIndent()
        val res = root.runScript(script, timeoutSeconds = 15L)
        if (!res.isSuccess) return SwitchboardState()
        val m = res.output.lineSequence()
            .filter { it.contains("=") }
            .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }

        return SwitchboardState(
            wifiScanOn = m["WIFI_SCAN"]?.let { it == "1" },
            castBlocked = m["CAST_CNT"]?.toIntOrNull()?.let { it > 0 },
            gmsBodySensorsAllowed = m["BODY_S"]?.toIntOrNull()?.let { it > 0 },
            locationOn = m["LOC"]?.contains("true"),
            nfcOn = m["NFC"]?.toIntOrNull()?.let { it > 0 },
            bluetoothOn = m["BT"]?.let { if (it == "1") true else if (it == "0") false else null },
            mobileDataOn = m["DATA"]?.let { it == "1" || it == "2" },
            dozeState = m["DOZE"]?.ifBlank { "UNKNOWN" } ?: "UNKNOWN",
            forceIdle = m["FORCE"]?.let { if (it == "true") true else if (it == "false") false else null },
            refreshMode60Hz = if (m["SMART_FPS"] == "0" && m["URR"] == "60") true else if (m["SMART_FPS"] == "1" && m["URR"] == "120") false else null,
            hmaOssStatus = m["HMA"]?.ifBlank { "UNKNOWN" } ?: "UNKNOWN"
        )
    }

    suspend fun setWifiScan(on: Boolean): Boolean =
        root.runScript("settings put global wifi_scan_always_enabled ${if (on) 1 else 0}").isSuccess

    suspend fun setCastBlocked(block: Boolean): Boolean {
        val script = if (block) {
            """
            touch $CAST_FLAG 2>/dev/null || true
            UID="${'$'}(pm list packages -U 2>/dev/null | grep 'package:com.google.android.gms ' | grep -oE 'uid:[0-9]+' | cut -d: -f2)"
            if [ -n "${'$'}UID" ]; then
              iptables -C OUTPUT -m owner --uid-owner "${'$'}UID" -d 224.0.0.251 -j DROP 2>/dev/null || iptables -I OUTPUT -m owner --uid-owner "${'$'}UID" -d 224.0.0.251 -j DROP
              ip6tables -C OUTPUT -m owner --uid-owner "${'$'}UID" -d ff02::fb -j DROP 2>/dev/null || ip6tables -I OUTPUT -m owner --uid-owner "${'$'}UID" -d ff02::fb -j DROP
            fi
            """.trimIndent()
        } else {
            """
            rm -f $CAST_FLAG 2>/dev/null || true
            UID="${'$'}(pm list packages -U 2>/dev/null | grep 'package:com.google.android.gms ' | grep -oE 'uid:[0-9]+' | cut -d: -f2)"
            if [ -n "${'$'}UID" ]; then
              iptables -D OUTPUT -m owner --uid-owner "${'$'}UID" -d 224.0.0.251 -j DROP 2>/dev/null || true
              ip6tables -D OUTPUT -m owner --uid-owner "${'$'}UID" -d ff02::fb -j DROP 2>/dev/null || true
            fi
            """.trimIndent()
        }
        return root.runScript(script).isSuccess
    }

    suspend fun setGmsBodySensors(allow: Boolean): Boolean =
        root.runScript("pm ${if (allow) "grant" else "revoke"} com.google.android.gms android.permission.BODY_SENSORS").isSuccess

    suspend fun setLocation(on: Boolean): Boolean =
        root.runScript("cmd location set-location-enabled ${if (on) "true" else "false"}").isSuccess

    suspend fun setNfc(on: Boolean): Boolean =
        root.runScript("svc nfc ${if (on) "enable" else "disable"}").isSuccess

    suspend fun setBluetooth(on: Boolean): Boolean =
        root.runScript("svc bluetooth ${if (on) "enable" else "disable"}").isSuccess

    suspend fun setMobileData(on: Boolean): Boolean =
        root.runScript("svc data ${if (on) "enable" else "disable"}").isSuccess

    suspend fun messagingBoost(): Boolean {
        // Fixed B2: correct arg order (`am set-inactive <pkg> false`) + lift bucket & bg ops
        val script = """
            for p in com.whatsapp com.whatsapp.w4b com.google.android.apps.messaging; do
              if pm list packages 2>/dev/null | grep -q "^package:${'$'}p${'$'}"; then
                am set-inactive "${'$'}p" false 2>/dev/null || true
                am set-standby-bucket "${'$'}p" active 2>/dev/null || true
                cmd appops set "${'$'}p" RUN_IN_BACKGROUND allow 2>/dev/null || true
                cmd appops set "${'$'}p" RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true
              fi
            done
        """.trimIndent()
        return root.runScript(script).isSuccess
    }

    suspend fun setNightDoze(engage: Boolean): Boolean =
        root.runScript(if (engage) "dumpsys deviceidle force-idle deep" else "dumpsys deviceidle unforce").isSuccess

    suspend fun dailySaver(): Boolean {
        setWifiScan(false)
        return root.runScript("sh ${EngineClient.HARDEN_SCRIPT} --now", timeoutSeconds = 55L).isSuccess
    }

    suspend fun setRefreshMode(mode60Hz: Boolean): Boolean {
        val flag = if (mode60Hz) "--set-60" else "--set-dynamic"
        return root.runScript("sh $REFRESH_SCRIPT $flag").isSuccess
    }

    suspend fun runInterferenceProbe(): String {
        val script = """
            echo "-- PowerKeeper / MIUI battery components --"
            ps -A -o USER,PID,TIME,ARGS | grep -E 'powerkeeper|joyose|securitycenter${'$'}|miui.daemon' | grep -v grep || echo "(none running)"
            echo "-- Doze controller --"
            dumpsys deviceidle 2>/dev/null | grep -E 'mState=|mLightState=|mDeepEnabled|mLightEnabled' | head -n 4
            echo "-- GMS op re-grant check (writes ACTIVITY_RECOGNITION ignore) --"
            cmd appops set com.google.android.gms ACTIVITY_RECOGNITION ignore 2>/dev/null
            MODE="${'$'}(cmd appops get com.google.android.gms ACTIVITY_RECOGNITION 2>/dev/null)"
            echo "${'$'}MODE"
            case "${'$'}MODE" in
              *allow*) echo ">> RE-GRANTED INSTANTLY: active component resetting GMS ops." ;;
              *) echo ">> Mode held - re-granter not active right now." ;;
            esac
        """.trimIndent()
        return root.runScript(script, timeoutSeconds = 20L).output.trim().ifEmpty { "Probe returned no output." }
    }
}
