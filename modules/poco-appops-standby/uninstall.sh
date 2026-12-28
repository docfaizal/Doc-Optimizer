#!/system/bin/sh
# ==============================================================================
# uninstall.sh - Restores Stock AppOps Permissions on Module Removal
# ==============================================================================

# 0. Disable opt-in locks so nothing outlives the module
cmd netpolicy set restrict-background false 2>/dev/null
KILL_FILE="/data/adb/modules/poco_appops_standby/killlist.txt"
if [ -f "$KILL_FILE" ]; then
    while IFS= read -r pkg; do
        [ -z "$pkg" ] && continue
        case "$pkg" in \#*) continue ;; esac
        uid="$(pm list packages -U 2>/dev/null | grep "package:$pkg " | grep -oE "uid:[0-9]+" | cut -d: -f2)"
        [ -z "$uid" ] && continue
        for ipt in iptables ip6tables; do
            "$ipt" -D OUTPUT -m owner --uid-owner "$uid" -j DROP 2>/dev/null
        done
    done < "$KILL_FILE"
fi

# Restore Google Play Services
cmd appops set com.google.android.gms ACTIVITY_RECOGNITION allow 2>/dev/null
cmd appops set com.google.android.gms BODY_SENSORS allow 2>/dev/null
cmd appops set com.google.android.gms WAKE_LOCK allow 2>/dev/null
cmd appops set com.google.android.gms RUN_IN_BACKGROUND allow 2>/dev/null

# Restore user packages
# F8 (2026-11-13): the old hardcoded ~24-name list restored only what the
# author remembered - the enforcer touches EVERY third-party app, so the
# uninstall restore must too. Dynamic: every -3 package gets the 4 ops back
# to allow and is un-idled. Idempotent; untouched apps are no-ops.
pm list packages -3 2>/dev/null | sed 's/^package://' | while IFS= read -r pkg; do
    [ -z "$pkg" ] && continue
    cmd appops set "$pkg" WAKE_LOCK allow 2>/dev/null
    cmd appops set "$pkg" RUN_IN_BACKGROUND allow 2>/dev/null
    cmd appops set "$pkg" RUN_ANY_IN_BACKGROUND allow 2>/dev/null
    cmd appops set "$pkg" BOOT_COMPLETED allow 2>/dev/null
    am set-inactive "$pkg" false 2>/dev/null
done

exit 0
