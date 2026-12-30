#!/bin/sh
# ==============================================================================
# tests/shell_safety_check.sh - Static Safety, POSIX & Dry-Run Verification
# Runs on Linux CI (GitHub Actions) or Git Bash; zero Android SDK needed.
# ==============================================================================
set -u

FAIL=0
pass() { printf '[PASS] %s\n' "$1"; }
fail() { printf '[FAIL] %s\n' "$1"; FAIL=1; }

TARGET_DIRS="modules/poco-appops-standby modules/poco-x7pro-optimizer tests"

# 1. Check LF line endings on all .sh, .prop, .list, .txt
crlf_found=0
for d in $TARGET_DIRS; do
    [ -d "$d" ] || continue
    for f in $(find "$d" -type f \( -name '*.sh' -o -name '*.prop' -o -name '*.list' -o -name '*.txt' \) | sort); do
        if grep -q "$(printf '\r')" "$f" 2>/dev/null; then
            fail "CRLF line ending detected: $f"
            crlf_found=1
        fi
    done
done
[ "$crlf_found" -eq 0 ] && pass "All module & test files use LF endings"

# 2. POSIX syntax check (sh -n) & no bash shebangs
sh_err=0
for d in $TARGET_DIRS; do
    [ -d "$d" ] || continue
    for f in $(find "$d" -type f -name '*.sh' | sort); do
        first_line="$(head -n 1 "$f")"
        case "$first_line" in
            *bash*)
                fail "Forbidden bash shebang in $f: $first_line"
                sh_err=1
                ;;
        esac
        if ! sh -n "$f"; then
            fail "POSIX syntax check failed: $f"
            sh_err=1
        fi
    done
done
[ "$sh_err" -eq 0 ] && pass "All .sh files pass sh -n with non-bash shebangs"

# 3. Forbidden destructive patterns (scan only non-comment lines)
FORBIDDEN_RE='mount[[:space:]]+-o[[:space:]]+rw|remount|dd[[:space:]]+if=|/dev/block/|flash_image|bootctl|magiskboot|lptools|superrepack|simg2img|avbctl|blockdev[[:space:]]+--setrw|drop_caches|wfc_ims_mode=0|mkswap|swapoff'
bad_pat=0
for d in modules/poco-appops-standby modules/poco-x7pro-optimizer; do
    [ -d "$d" ] || continue
    for f in $(find "$d" -type f -name '*.sh' | sort); do
        hits="$(sed 's/^[[:space:]]*#.*//' "$f" | grep -n -E "$FORBIDDEN_RE" || true)"
        if [ -n "$hits" ]; then
            fail "Forbidden pattern in $f:"
            printf '%s\n' "$hits"
            bad_pat=1
        fi
    done
done
[ "$bad_pat" -eq 0 ] && pass "Zero forbidden destructive patterns in module scripts"

# 4. No sleep > 60 seconds in module scripts
bad_sleep=0
for d in modules/poco-appops-standby modules/poco-x7pro-optimizer; do
    [ -d "$d" ] || continue
    for f in $(find "$d" -type f -name '*.sh' | sort); do
        sed 's/^[[:space:]]*#.*//' "$f" | grep -oE 'sleep[[:space:]]+[0-9]+' | while read -r _ sec; do
            if [ "$sec" -gt 60 ] 2>/dev/null; then
                echo "BAD_SLEEP:$f:$sec"
            fi
        done > /tmp/.sleep_check.$$
        if [ -s /tmp/.sleep_check.$$ ]; then
            fail "Sleep > 60s found:"
            cat /tmp/.sleep_check.$$
            bad_sleep=1
        fi
        rm -f /tmp/.sleep_check.$$
    done
done
[ "$bad_sleep" -eq 0 ] && pass "No sleep > 60s in module scripts"

# 5. Confirm VoWiFi module absent on kotlin-temproot
if [ -d "modules/poco-vowifi-forcer" ]; then
    fail "modules/poco-vowifi-forcer should be removed on v2 branch"
else
    pass "VoWiFi module excluded from v2 branch"
fi

# 6. Confirm spoofed KSU-Next manager whitelisted
if grep -q '^kqvdie\.zeykvw\.hpbcyd$' modules/poco-appops-standby/whitelist.txt; then
    pass "KSU-Next manager (kqvdie.zeykvw.hpbcyd) whitelisted"
else
    fail "KSU-Next manager missing from whitelist.txt"
fi

# 6b. Confirm zero module/app files written directly to /data/local/tmp root
tmp_root_hits="$(
    for d in modules/poco-appops-standby modules/poco-x7pro-optimizer app-next/app/src; do
        [ -d "$d" ] || continue
        find "$d" -type f \( -name '*.sh' -o -name '*.kt' \) | sort | while read -r f; do
            sed 's/^[[:space:]]*#.*//' "$f" | grep -n '/data/local/tmp/' | grep -v '/data/local/tmp/poco_optimizer' | sed "s|^|$f:|" || true
        done
    done
)"
if [ -z "$tmp_root_hits" ]; then
    pass "Zero /data/local/tmp root paths outside /data/local/tmp/poco_optimizer/"
else
    fail "Found /data/local/tmp root paths outside poco_optimizer/:"
    printf '%s\n' "$tmp_root_hits"
fi

# 7. Stubbed dry-run smoke test of harden.sh -> engine_status.json
TMP_TEST="$(mktemp -d)"
STUB_BIN="$TMP_TEST/bin"
mkdir -p "$STUB_BIN" "$TMP_TEST/opt/state" "$TMP_TEST/opt/logs"

cat <<'EOF' > "$STUB_BIN/cmd"
#!/bin/sh
exit 0
EOF
cat <<'EOF' > "$STUB_BIN/pm"
#!/bin/sh
[ "$1" = "list" ] && echo "package:com.poco.opthelper"
exit 0
EOF
cat <<'EOF' > "$STUB_BIN/am"
#!/bin/sh
exit 0
EOF
cat <<'EOF' > "$STUB_BIN/dumpsys"
#!/bin/sh
echo ""
EOF
cat <<'EOF' > "$STUB_BIN/getprop"
#!/bin/sh
[ "$1" = "sys.boot_completed" ] && echo "1" || echo ""
EOF
cat <<'EOF' > "$STUB_BIN/resetprop"
#!/bin/sh
exit 0
EOF
cat <<'EOF' > "$STUB_BIN/settings"
#!/bin/sh
if [ "$1" = "get" ]; then
    case "$3" in
        disable_window_blurs) echo "1" ;;
        support_dynamic_island_blur) echo "1" ;;
        *) echo "1" ;;
    esac
fi
exit 0
EOF
chmod +x "$STUB_BIN"/*

# Redirect /data/local/tmp via env overrides in engine_lib.sh
if [ -d /data/local/tmp ] || mkdir -p "$TMP_TEST/dl" 2>/dev/null; then
    ENGINE_ROOT="$TMP_TEST/opt" \
    ENGINE_STATE_DIR="$TMP_TEST/opt/state" \
    ENGINE_LOG_DIR="$TMP_TEST/opt/logs" \
    ENGINE_STATUS_JSON="$TMP_TEST/opt/state/engine_status.json" \
    ENGINE_LOG_FILE="$TMP_TEST/opt/logs/engine.log" \
    ENGINE_LOCK_DIR="$TMP_TEST/opt/state/engine.lock" \
    PATH="$STUB_BIN:$PATH" \
    sh modules/poco-appops-standby/scripts/harden.sh --boot --dry-run >/dev/null 2>&1 || true

    JSON_OUT="$TMP_TEST/opt/state/engine_status.json"
    if [ -s "$JSON_OUT" ]; then
        if command -v python3 >/dev/null 2>&1; then
            if python3 - "$JSON_OUT" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
by_key = {i["key"]: i["status"] for i in d.get("items", [])}
assert by_key.get("whitelist.ksu_manager") == "APPLIED", f"B3 regression: whitelist.ksu_manager={by_key.get('whitelist.ksu_manager')}"
PY
            then
                pass "harden.sh --boot --dry-run produced valid JSON & whitelist.ksu_manager=APPLIED"
            else
                fail "engine_status.json invalid or B3 MODDIR clobber regression:"
                cat "$JSON_OUT"
            fi
        else
            pass "harden.sh --boot --dry-run produced non-empty engine_status.json"
        fi
    else
        fail "harden.sh --boot --dry-run did not produce engine_status.json"
    fi
fi

rm -rf "$TMP_TEST"

if [ "$FAIL" -ne 0 ]; then
    printf '\n=== SAFETY CHECK FAILED ===\n'
    exit 1
fi
printf '\n=== ALL SHELL SAFETY CHECKS PASSED ===\n'
exit 0
