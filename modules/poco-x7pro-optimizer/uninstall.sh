#!/system/bin/sh
# ==============================================================================
# uninstall.sh - Executed when the module is removed from KernelSU Manager
# Target: Poco X7 Pro (rodin)
# ==============================================================================
MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"

# Restore state recorded by scripts/05-thermal-logreduce.sh (v1.2.1 port):
# CPU freq caps and RAM-only logging props go back to their boot-time values.
# State lives in the poco_optimizer staging dir (user rule: never dump into
# /data/local/tmp root).
OPT_TMP_DIR="/data/local/tmp/poco_optimizer"
STATE_FILE="$OPT_TMP_DIR/poco_cpu_cap_state"
PROP_STATE_FILE="$OPT_TMP_DIR/poco_opt_prop_state"
if [ -f "$STATE_FILE" ]; then
    while IFS='|' read -r node val; do
        [ -n "$node" ] && [ -e "$node" ] && echo "$val" > "$node" 2>/dev/null
    done < "$STATE_FILE"
    rm -f "$STATE_FILE"
fi
if [ -f "$PROP_STATE_FILE" ]; then
    if command -v resetprop >/dev/null 2>&1; then
        while IFS='|' read -r prop val; do
            [ -n "$prop" ] && resetprop -n "$prop" "$val" 2>/dev/null
        done < "$PROP_STATE_FILE"
    fi
    rm -f "$PROP_STATE_FILE"
fi

rm -f "/data/local/tmp/${MODNAME}.log" "/data/local/tmp/${MODNAME}_dryrun.log" 2>/dev/null
