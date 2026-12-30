#!/system/bin/sh
# ==============================================================================
# scripts/01-doze-whitelist-cleaner.sh - Cleans Doze Battery Optimization Whitelist
# Target: Poco X7 Pro (rodin) / HyperOS 2.0 (Android 15)
# Preserves: Kotak811, GPay, Messages, Brave, Telegram, Phone, Clock
# NOTE: WhatsApp / WhatsApp Business are PERMANENT enforcement targets
# (user ruling 2026-11-13): they must NEVER be protected or whitelisted here.
# If they ever land on the doze whitelist, this cleaner strips them.
# ==============================================================================

if ! command -v safe_whitelist_remove >/dev/null 2>&1; then
    SCRIPT_DIR="${0%/*}"
    if [ -f "$SCRIPT_DIR/lib.sh" ]; then
        . "$SCRIPT_DIR/lib.sh"
    fi
fi

log_info "--- [01] Cleaning Non-Essential Apps from Doze Whitelist ---"

# F17 (2026-11-13 audit): one dumpsys capture for every safe_whitelist_remove
# call in this script (lib.sh honors WL_DUMP) - the old flow spawned one
# dumpsys per package. Removal-only flow: a stale entry just re-issues a
# no-op removal, so the cache is safe here.
WL_DUMP="$(dumpsys deviceidle whitelist 2>/dev/null)"

# Explicitly strip confirmed background wake culprits from user whitelist
for pkg in \
    com.miui.msa.global \
    com.miui.analytics \
    com.xiaomi.xmsf \
    com.xiaomi.account \
    com.xiaomi.discover \
    com.xiaomi.aicr \
    com.miui.weather2 \
    com.lbe.security.miui \
    app.mihon \
    com.shrey.androiddex \
    com.vythera.stride \
    com.jio.myjio \
    com.jpl.jiomart \
    com.android.providers.calendar; do
    safe_whitelist_remove "$pkg"
done

is_protected_app() {
    local target="$1"
    # Check dynamic user whitelist if available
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
        com.miui.notes|\
        com.poco.opthelper)
            return 0
            ;;
        *)
            return 1
            ;;
    esac
}

# Dynamic scan: Iterate through all user-whitelisted packages
# (reuses the F17 WL_DUMP capture; already-stripped targets re-issue a no-op)
USER_WHITELIST="$(echo "$WL_DUMP" | grep '^user,' | cut -d',' -f2)"

for pkg in $USER_WHITELIST; do
    if is_protected_app "$pkg"; then
        log_info "[PROTECTED] Retained on whitelist: $pkg"
    else
        safe_whitelist_remove "$pkg"
    fi
done

log_info "[OK] Doze whitelist cleanup complete"
