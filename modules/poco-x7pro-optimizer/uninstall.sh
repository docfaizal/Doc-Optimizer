#!/system/bin/sh
# ==============================================================================
# uninstall.sh - Executed when the module is removed from KernelSU Manager
# Target: Poco X7 Pro (rodin)
# ==============================================================================
MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"

OPT_TMP_DIR="/data/local/tmp/poco_optimizer"
STATE_FILE="$OPT_TMP_DIR/poco_cpu_cap_state"
PROP_STATE_FILE="$OPT_TMP_DIR/poco_opt_prop_state"
VM_STATE_FILE="$OPT_TMP_DIR/poco_vm_state"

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
if [ -f "$VM_STATE_FILE" ]; then
    while IFS='|' read -r kind target val; do
        case "$kind" in
            vm)
                [ -n "$target" ] && [ -e "$target" ] && [ -n "$val" ] && echo "$val" > "$target" 2>/dev/null
                ;;
            global)
                [ -n "$target" ] && [ -n "$val" ] && [ "$val" != "null" ] && settings put global "$target" "$val" 2>/dev/null
                ;;
        esac
    done < "$VM_STATE_FILE"
    rm -f "$VM_STATE_FILE"
fi

rm -f "$OPT_TMP_DIR/logs/${MODNAME}.log" "$OPT_TMP_DIR/logs/${MODNAME}_dryrun.log" 2>/dev/null
