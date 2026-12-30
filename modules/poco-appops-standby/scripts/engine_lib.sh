#!/system/bin/sh
# ==============================================================================
# scripts/engine_lib.sh - Module-Led Engine Primitives (HyperOS 3/4 + GhostLock)
# Target: Poco X7 Pro (rodin, mt6899, kernel android15-6.6 / 6.6.118)
# Safety: Strictly POSIX sh, LF endings, RAM-only, no sleep > 60s, no block writes
# ==============================================================================

ENGINE_ROOT="${ENGINE_ROOT:-/data/local/tmp/poco_optimizer}"
ENGINE_STATE_DIR="${ENGINE_STATE_DIR:-$ENGINE_ROOT/state}"
ENGINE_LOG_DIR="${ENGINE_LOG_DIR:-$ENGINE_ROOT/logs}"
ENGINE_STATUS_JSON="${ENGINE_STATUS_JSON:-$ENGINE_STATE_DIR/engine_status.json}"
ENGINE_LOG_FILE="${ENGINE_LOG_FILE:-$ENGINE_LOG_DIR/engine.log}"
ENGINE_LOCK_DIR="${ENGINE_LOCK_DIR:-$ENGINE_STATE_DIR/engine.lock}"
ENGINE_LOG_MAX_BYTES=1048576

engine_init_dirs() {
    mkdir -p "$ENGINE_STATE_DIR" "$ENGINE_LOG_DIR" 2>/dev/null
}

# Rotate log at 1 MB (Rodin-Essential cherry-pick: bounded disk usage)
engine_log_rotate() {
    _lf="$1"
    [ -f "$_lf" ] || return 0
    _sz="$(wc -c < "$_lf" 2>/dev/null | tr -d ' \t\r\n')"
    case "$_sz" in
        ''|*[!0-9]*) return 0 ;;
    esac
    if [ "$_sz" -ge "$ENGINE_LOG_MAX_BYTES" ]; then
        mv -f "$_lf" "${_lf}.1" 2>/dev/null
    fi
}

engine_log() {
    engine_init_dirs
    _ts="$(date +%H:%M:%S 2>/dev/null)"
    [ -z "$_ts" ] && _ts="00:00:00"
    engine_log_rotate "$ENGINE_LOG_FILE"
    printf '[%s] %s\n' "$_ts" "$1" >> "$ENGINE_LOG_FILE"
}

get_boot_id() {
    if [ -r /proc/sys/kernel/random/boot_id ]; then
        tr -d ' \t\r\n' < /proc/sys/kernel/random/boot_id 2>/dev/null
    else
        echo "unknown"
    fi
}

get_now_ms() {
    _s="$(date +%s 2>/dev/null)"
    case "$_s" in
        ''|*[!0-9]*) echo "0" ;;
        *) echo "$((_s * 1000))" ;;
    esac
}

# Atomic mkdir lock with boot_id + dead-PID stale lock recovery
engine_lock_acquire() {
    engine_init_dirs
    _cur_boot="$(get_boot_id)"
    if mkdir "$ENGINE_LOCK_DIR" 2>/dev/null; then
        printf '%s|%s\n' "$$" "$_cur_boot" > "$ENGINE_LOCK_DIR/owner" 2>/dev/null
        return 0
    fi

    # Check if existing lock is stale (different boot or dead PID)
    if [ -f "$ENGINE_LOCK_DIR/owner" ]; then
        _owner="$(cat "$ENGINE_LOCK_DIR/owner" 2>/dev/null)"
        _opid="${_owner%%|*}"
        _oboot="${_owner#*|}"
        if [ "$_oboot" != "$_cur_boot" ]; then
            engine_log "[LOCK] Clearing stale lock from prior boot ($_oboot)"
            rm -rf "$ENGINE_LOCK_DIR" 2>/dev/null
        elif [ -n "$_opid" ] && ! kill -0 "$_opid" 2>/dev/null; then
            engine_log "[LOCK] Clearing stale lock from dead PID $_opid"
            rm -rf "$ENGINE_LOCK_DIR" 2>/dev/null
        else
            engine_log "[LOCK] Engine already running (PID $_opid); skipping"
            return 1
        fi
    else
        # Orphan empty dir left behind
        rm -rf "$ENGINE_LOCK_DIR" 2>/dev/null
    fi

    if mkdir "$ENGINE_LOCK_DIR" 2>/dev/null; then
        printf '%s|%s\n' "$$" "$_cur_boot" > "$ENGINE_LOCK_DIR/owner" 2>/dev/null
        return 0
    fi
    return 1
}

engine_lock_release() {
    rm -rf "$ENGINE_LOCK_DIR" 2>/dev/null
}

# WAIT_SETTLE: GhostLock / HyperOS 3-4 safe readiness wait (<=5s ticks, max 120s)
wait_for_ghostlock_settle() {
    _max_ticks=24
    _t=0
    engine_log "[WAIT_SETTLE] Waiting for boot_completed + binder + SELinux settle"
    while [ "$_t" -lt "$_max_ticks" ]; do
        _bc="$(getprop sys.boot_completed 2>/dev/null)"
        if [ "$_bc" = "1" ]; then
            if cmd package list packages android >/dev/null 2>&1; then
                break
            fi
        fi
        sleep 5
        _t=$((_t + 1))
    done

    # Wait briefly if GhostLock handoff is still restoring SELinux enforcing
    _sel_t=0
    while [ "$_sel_t" -lt 6 ]; do
        if [ -r /sys/fs/selinux/enforce ]; then
            _enf="$(tr -d ' \t\r\n' < /sys/fs/selinux/enforce 2>/dev/null)"
            [ "$_enf" = "1" ] && break
            sleep 5
        else
            break
        fi
        _sel_t=$((_sel_t + 1))
    done

    _bc="$(getprop sys.boot_completed 2>/dev/null)"
    _enf="unknown"
    [ -r /sys/fs/selinux/enforce ] && _enf="$(tr -d ' \t\r\n' < /sys/fs/selinux/enforce 2>/dev/null)"
    engine_log "[WAIT_SETTLE] Ready after $((_t * 5))s (boot_completed=$_bc, selinux=$_enf)"
    [ "$_bc" = "1" ]
}

# Safe capability probe helpers
probe_node_readable() {
    [ -r "$1" ]
}

probe_node_writable() {
    [ -e "$1" ] && [ -w "$1" ]
}

# Direct write for /proc/sys/vm/* (never calls chmod; verified on 6.6.118)
# Echoes status token: APPLIED | DRIFTED | HAL_OWNED | UNSUPPORTED
apply_vm_node_verified() {
    _path="$1"
    _want="$2"
    _dry="${3:-0}"
    if [ ! -e "$_path" ]; then
        echo "UNSUPPORTED"
        return 0
    fi
    if [ "$_dry" -eq 1 ]; then
        echo "APPLIED"
        return 0
    fi
    if ! printf '%s\n' "$_want" > "$_path" 2>/dev/null; then
        echo "UNSUPPORTED"
        return 0
    fi
    _got="$(tr -d ' \t\r\n' < "$_path" 2>/dev/null)"
    if [ "$_got" = "$_want" ]; then
        echo "APPLIED"
    else
        echo "DRIFTED"
    fi
}

# Global setting apply + read-back verification
# Echoes status token: APPLIED | DRIFTED | UNSUPPORTED
apply_global_setting_verified() {
    _key="$1"
    _want="$2"
    _dry="${3:-0}"
    if ! command -v settings >/dev/null 2>&1; then
        echo "UNSUPPORTED"
        return 0
    fi
    if [ "$_dry" -eq 1 ]; then
        echo "APPLIED"
        return 0
    fi
    if ! settings put global "$_key" "$_want" 2>/dev/null; then
        echo "UNSUPPORTED"
        return 0
    fi
    _got="$(settings get global "$_key" 2>/dev/null | tr -d '\r\n')"
    if [ "$_got" = "$_want" ]; then
        echo "APPLIED"
    else
        echo "DRIFTED"
    fi
}

# Minimal POSIX JSON string escaper (backslashes, quotes, control chars)
json_escape() {
    printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g; s/	/ /g' | tr -d '\r\n'
}

# Result buffer helpers (pipe-separated key|status|expected|observed)
ENGINE_RESULTS_FILE=""
results_reset() {
    ENGINE_RESULTS_FILE="$ENGINE_STATE_DIR/.results.$$"
    : > "$ENGINE_RESULTS_FILE"
}

results_add() {
    _k="$1"
    _st="$2"
    _exp="$3"
    _obs="$4"
    printf '%s|%s|%s|%s\n' "$_k" "$_st" "$_exp" "$_obs" >> "$ENGINE_RESULTS_FILE"
}

# Atomically write engine_status.json (temp file + mv)
write_engine_status_json() {
    _phase="$1"
    _elapsed_ms="$2"
    _dry="${3:-0}"
    engine_init_dirs

    _boot="$(get_boot_id)"
    _kern="$(uname -r 2>/dev/null)"
    [ -z "$_kern" ] && _kern="unknown"
    _ts="$(date -u +%Y-%m-%dT%H:%M:%SZ 2>/dev/null)"
    [ -z "$_ts" ] && _ts="unknown"
    _enf="unknown"
    [ -r /sys/fs/selinux/enforce ] && _enf="$(tr -d ' \t\r\n' < /sys/fs/selinux/enforce 2>/dev/null)"

    _c_app=0
    _c_dri=0
    _c_hal=0
    _c_uns=0
    _c_unk=0

    _items_tmp="$ENGINE_STATE_DIR/.items.$$"
    : > "$_items_tmp"
    _first=1
    if [ -f "$ENGINE_RESULTS_FILE" ]; then
        while IFS='|' read -r _k _st _exp _obs; do
            [ -z "$_k" ] && continue
            case "$_st" in
                APPLIED) _c_app=$((_c_app + 1)) ;;
                DRIFTED) _c_dri=$((_c_dri + 1)) ;;
                HAL_OWNED) _c_hal=$((_c_hal + 1)) ;;
                UNSUPPORTED) _c_uns=$((_c_uns + 1)) ;;
                *) _c_unk=$((_c_unk + 1)); _st="UNKNOWN" ;;
            esac
            [ "$_first" -eq 0 ] && printf ',\n' >> "$_items_tmp"
            _first=0
            printf '    {"key":"%s","status":"%s","expected":"%s","observed":"%s"}' \
                "$(json_escape "$_k")" \
                "$(json_escape "$_st")" \
                "$(json_escape "$_exp")" \
                "$(json_escape "$_obs")" >> "$_items_tmp"
        done < "$ENGINE_RESULTS_FILE"
    fi

    _tmp_json="${ENGINE_STATUS_JSON}.tmp.$$"
    {
        printf '{\n'
        printf '  "schemaVersion": 1,\n'
        printf '  "track": "temproot",\n'
        printf '  "phase": "%s",\n' "$(json_escape "$_phase")"
        printf '  "timestamp": "%s",\n' "$(json_escape "$_ts")"
        printf '  "bootId": "%s",\n' "$(json_escape "$_boot")"
        printf '  "kernel": "%s",\n' "$(json_escape "$_kern")"
        printf '  "selinuxEnforce": "%s",\n' "$(json_escape "$_enf")"
        if [ "$_dry" -eq 1 ]; then
            printf '  "dryRun": true,\n'
        else
            printf '  "dryRun": false,\n'
        fi
        printf '  "elapsedMs": %s,\n' "${_elapsed_ms:-0}"
        printf '  "counts": {"applied":%d,"drifted":%d,"halOwned":%d,"unsupported":%d,"unknown":%d},\n' \
            "$_c_app" "$_c_dri" "$_c_hal" "$_c_uns" "$_c_unk"
        printf '  "items": [\n'
        cat "$_items_tmp"
        printf '\n  ]\n'
        printf '}\n'
    } > "$_tmp_json"

    mv -f "$_tmp_json" "$ENGINE_STATUS_JSON"
    rm -f "$_items_tmp" "$ENGINE_RESULTS_FILE" 2>/dev/null
    engine_log "[PERSIST_STATUS] phase=$_phase applied=$_c_app drifted=$_c_dri halOwned=$_c_hal unsupported=$_c_uns unknown=$_c_unk"
}
