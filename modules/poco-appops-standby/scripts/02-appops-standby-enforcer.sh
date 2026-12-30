#!/system/bin/sh
# ==============================================================================
# scripts/02-appops-standby-enforcer.sh - Universal AppOps Background Standby
# Target: Poco X7 Pro (rodin) / HyperOS 2.0 (Android 15)
# Safety: Pure RAM/userspace execution via cmd appops (Zero partition writes)
#
# v1.1.0: drift detection ([DRIFT] audit trail) + Mihon/extension whitelist.
# Re-assertion triggers: module boot + Doc Optimizer PACKAGE_REPLACED receiver
# + manual HARDEN NOW. NO screen-off re-apply (user runs foreground consults
# with frequent screen toggles; auto re-apply mid-session is unwanted).
# ==============================================================================

DRY_RUN="${DRY_RUN:-0}"

if ! command -v log_info >/dev/null 2>&1; then
    log_info() {
        echo "[$(date +%H:%M:%S)] $1"
    }
fi

if ! command -v safe_appops_freeze >/dev/null 2>&1; then
    SCRIPT_DIR="${0%/*}"
    if [ -f "$SCRIPT_DIR/lib.sh" ]; then
        . "$SCRIPT_DIR/lib.sh"
    fi
fi

log_info "--- [02] Applying Universal AppOps Background Standby ---"

# 1. Google Play Services Shielding (targeted ops ONLY - never RUN_*; FCM push
#    must keep working for every messaging app on the device)
# NOTE (verified 2026-11-06): something re-grants GMS ops within seconds in
# real time - these writes are best-effort; the Doc Optimizer census re-asserts.
if [ "$DRY_RUN" -eq 1 ]; then
    log_info "[DRY-RUN] Strip Play Services activity recognition and wakelocks"
else
    cmd appops set com.google.android.gms ACTIVITY_RECOGNITION ignore 2>/dev/null
    cmd appops set com.google.android.gms BODY_SENSORS ignore 2>/dev/null
    cmd appops set com.google.android.gms WAKE_LOCK ignore 2>/dev/null
    cmd appops set com.google.android.gms RUN_IN_BACKGROUND ignore 2>/dev/null
    cmd appops set com.google.android.gms WIFI_SCAN ignore 2>/dev/null
    log_info "[OK] Neutralized Google Play Services background sensor loops"
fi

is_whitelisted() {
    local target="$1"
    # Dynamic whitelist sync: check user customization from app (single source
    # of truth - the Doc Optimizer whitelist manager writes this file)
    if [ -f "/data/adb/modules/poco_appops_standby/whitelist.txt" ]; then
        if grep -q -x "$target" "/data/adb/modules/poco_appops_standby/whitelist.txt" 2>/dev/null; then
            return 0
        fi
    elif [ -f "/data/local/tmp/poco_optimizer/state/poco_whitelist.txt" ]; then
        if grep -q -x "$target" "/data/local/tmp/poco_optimizer/state/poco_whitelist.txt" 2>/dev/null; then
            return 0
        fi
    fi

    # Hardcoded list = FALLBACK ONLY, used just when the single-source file
    # /data/adb/modules/poco_appops_standby/whitelist.txt (written by the Doc
    # Optimizer whitelist manager) is missing. Keep it in step with that file.
    case "$target" in
        com.google.android.apps.messaging|\
        com.kotak811mobilebankingapp.instantsavingsupiscanandpayrecharge|\
        com.google.android.apps.nbu.paisa.user|\
        in.org.npci.upiapp|\
        com.brave.browser|\
        org.telegram.plus|\
        com.c3r5b8.telegram_monet|\
        com.android.deskclock|\
        com.android.phone|\
        com.android.dialer|\
        com.android.contacts|\
        com.google.android.contacts|\
        com.android.server.telecom|\
        app.morphe.android.youtube|\
        app.revanced.android.gms|\
        com.google.android.apps.authenticator2|\
        com.azure.authenticator|\
        com.vivi.vivimusic|\
        com.github.catfriend1.syncthingfork|\
        app.mihon|\
        com.miui.notes|\
        com.poco.opthelper|\
        com.poco.opthelper.next|\
        kqvdie.zeykvw.hpbcyd|\
        app.morphe.android.gms)
            return 0
            ;;
        eu.kanade.tachiyomi.extension.*)
            # Mihon source extensions: in-process libraries of app.mihon's UID,
            # no standalone networking; kept out of the freeze for cleanliness
            return 0
            ;;
        *)
            return 1
            ;;
    esac
}

# 2. Key Xiaomi Telemetry & Sync Daemons + HyperCool-equivalent debloat set
#    (v1.2.2, 2026-11-28: daemon/bugreport/systemAdSolution + the three
#    Facebook preloaders added per user ruling "freeze + network jail" -
#    they are system apps, so the third-party dynamic scan never covered them;
#    their network side is jailed via killlist.txt / 04-killlist-jail.sh)
for pkg in \
    com.miui.msa.global \
    com.miui.analytics \
    com.miui.daemon \
    com.miui.bugreport \
    com.miui.systemAdSolution \
    com.facebook.appmanager \
    com.facebook.services \
    com.facebook.system \
    com.xiaomi.xmsf \
    com.xiaomi.discover \
    com.xiaomi.account \
    com.miui.weather2 \
    com.lbe.security.miui; do
    if ! is_whitelisted "$pkg"; then
        safe_appops_freeze "$pkg"
    fi
done

# 3. Dynamic Scan: Full AppOps Optimization for ALL Third-Party Apps (Except Whitelist)
#    Expected end-state per app: WAKE_LOCK/RUN_IN_BACKGROUND/RUN_ANY_IN_BACKGROUND/
#    BOOT_COMPLETED = ignore, standby bucket = RESTRICTED. Any pre-existing
#    deviation is logged as [DRIFT] (audit trail for the Insights tab).
ENF_STATE_DIR="${ENGINE_STATE_DIR:-/data/local/tmp/poco_optimizer/state}"
ENF_LIST="$ENF_STATE_DIR/appops_enforced.list"
ENF_TMP="$ENF_LIST.tmp"
if [ "$DRY_RUN" -eq 0 ]; then
    mkdir -p "$ENF_STATE_DIR" 2>/dev/null
    CUR_BOOT="$(tr -d '\r\n' < /proc/sys/kernel/random/boot_id 2>/dev/null || true)"
    printf '#boot_id=%s\n' "${CUR_BOOT:-unknown}" > "$ENF_TMP" 2>/dev/null
fi

ALL_THIRD_PARTY="$(pm list packages -3 2>/dev/null | sed 's/package://')"
for pkg in $ALL_THIRD_PARTY; do
    if is_whitelisted "$pkg"; then
        log_info "[PROTECTED] Preserved on default appops: $pkg"
    else
        PRE_CUR="$(cmd appops get "$pkg" RUN_ANY_IN_BACKGROUND 2>/dev/null | head -n 1 | sed 's/.*: //;s/;.*//')"
        DRIFTED_NOW=0
        if [ -n "$PRE_CUR" ] && [ "$PRE_CUR" != "ignore" ]; then
            log_info "[DRIFT] $pkg RUN_ANY_IN_BACKGROUND was '$PRE_CUR' (re-asserting)"
            DRIFTED_NOW=1
        fi
        safe_appops_freeze "$pkg"
        if [ "$DRY_RUN" -eq 0 ]; then
            if [ "$DRIFTED_NOW" -eq 1 ]; then
                POST_CUR="$(cmd appops get "$pkg" RUN_ANY_IN_BACKGROUND 2>/dev/null | head -n 1 | sed 's/.*: //;s/;.*//')"
                if [ -n "$POST_CUR" ] && [ "$POST_CUR" != "ignore" ]; then
                    log_info "[WARN] $pkg RUN_ANY_IN_BACKGROUND stayed '$POST_CUR' after freeze"
                fi
            fi
            echo "$pkg" >> "$ENF_TMP" 2>/dev/null
        fi
    fi
done

if [ "$DRY_RUN" -eq 0 ] && [ -f "$ENF_TMP" ]; then
    mv -f "$ENF_TMP" "$ENF_LIST" 2>/dev/null
    chmod 0644 "$ENF_LIST" 2>/dev/null
fi

log_info "[OK] AppOps background standby enforcement complete"
