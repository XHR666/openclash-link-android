#!/bin/sh
# Shared JSON helpers, secret redaction, and safe process helpers for OpenClash Link router companion.

json_escape() {
  printf '%s' "$1" | awk '
    BEGIN { ORS="" }
    {
      if (NR > 1) printf "\\n"
      gsub(/\\/, "\\\\")
      gsub(/"/, "\\\"")
      gsub(/\t/, "\\t")
      gsub(/[\001-\037]/, "")
      print
    }
  '
}

json_str() {
  # Pure-shell fast path avoids spawning awk for plain ASCII/UTF-8 strings without special JSON chars
  case "$1" in
    *'"'*|*'\\'*|*'	'*|*'
'*) printf '"%s"' "$(json_escape "$1")" ;;
    *) printf '"%s"' "$1" ;;
  esac
}

json_bool() {
  case "$1" in
    1|true|TRUE|yes|on) printf 'true' ;;
    *) printf 'false' ;;
  esac
}

json_int() {
  local v="$1" def="${2:-0}" trimmed
  case "$v" in
    0) printf '0' ;;
    -[0-9]*)
      trimmed="${v#-}"
      case "$trimmed" in
        ''|*[!0-9]*) printf '%s' "$def" ;;
        0*)
          trimmed="${trimmed#${trimmed%%[!0]*}}"
          [ -n "$trimmed" ] && printf -- '-%s' "$trimmed" || printf '0'
          ;;
        *) printf -- '-%s' "$trimmed" ;;
      esac
      ;;
    [0-9]*)
      case "$v" in
        *[!0-9]*) printf '%s' "$def" ;;
        0*)
          trimmed="${v#${v%%[!0]*}}"
          [ -n "$trimmed" ] && printf '%s' "$trimmed" || printf '0'
          ;;
        *) printf '%s' "$v" ;;
      esac
      ;;
    *) printf '%s' "$def" ;;
  esac
}

json_err() {
  # Usage: json_err <error_msg> [code] [stage] [retryable] [rolled_back] [extra_json_fields]
  local msg code stage retry rolled extra
  msg=$1
  code=${2:-ERR_UNKNOWN}
  stage=${3:-}
  retry=$(json_bool "${4:-false}")
  rolled=$(json_bool "${5:-false}")
  extra=${6:-}
  printf '{"ok":false,"error":%s,"code":%s,"stage":%s,"retryable":%s,"rolled_back":%s%s}\n' \
    "$(json_str "$msg")" "$(json_str "$code")" "$(json_str "$stage")" "$retry" "$rolled" "${extra:+,$extra}"
}

mask_url() {
  # Redact credentials (user:pass@), query parameters, and path tokens from subscription URLs.
  printf '%s' "$1" | awk '
    {
      u = $0
      sub(/\?.*$/, "?***", u)
      sub(/:\/\/[^\/@]+@/, "://***@", u)
      if (match(u, /^https?:\/\/[^\/]+/)) {
        host = substr(u, RSTART, RLENGTH)
        rest = substr(u, RLENGTH + 1)
        if (length(rest) > 1) {
          if (rest ~ /\?\*\*\*$/) rest = "/***?***"
          else rest = "/***"
        }
        print host rest
      } else {
        print "***"
      }
    }
  '
}

redact_secrets() {
  sed -E \
    -e 's/([?&](t|token|secret|key|password|pass|aes|age)=)[^&[:space:]"'"'"']+/\1***REDACTED***/gi' \
    -e 's|(://)[^/@[:space:]"'"'"']+:[^/@[:space:]"'"'"']+@|\1***REDACTED***@|g' \
    -e 's/(Authorization:[[:space:]]*Bearer[[:space:]]+)[^[:space:]"'"'"']+/\1***REDACTED***/gi' \
    -e 's/(X-OC-Token:[[:space:]]*)[^[:space:]"'"'"']+/\1***REDACTED***/gi' \
    -e 's/(X-Age-Public-Key:[[:space:]]*)[^[:space:]"'"'"']+/\1***REDACTED***/gi' \
    -e 's/(AGE-SECRET-KEY-)[A-Za-z0-9]+/\1***REDACTED***/g' \
    -e 's/((PrivateKey|PreSharedKey)[[:space:]]*=[[:space:]]*)[^[:space:]]+/\1***REDACTED***/gi' \
    -e 's/(option[[:space:]]+(key|password|secret|dashboard_password)[[:space:]]+)[^[:space:]]+/\1***REDACTED***/gi' \
    -e 's/((private-key|password|uuid|secret|pre-shared-key|aes-key|age-secret-key):[[:space:]]*)[^[:space:]]+/\1***REDACTED***/gi' \
    -e 's/(^|[[:space:]])(-k[[:space:]]*)[^[:space:]]+/\1\2***REDACTED***/g' \
    -e 's/(^|[[:space:]])(--key([[:space:]]+|=))[^[:space:]]+/\1\2***REDACTED***/g' \
    -e 's/(pass:)[^[:space:]"'"'"']+/\1***REDACTED***/g' \
    -e 's/(^|[[:space:]])(-[uU][[:space:]]+)[^[:space:]]+/\1\2***REDACTED***/g'
}

redact_process_urls() {
  sed -E 's|(https?://[^/[:space:]"'"'"']+)/[^[:space:]"'"'"']+|\1/***REDACTED***|g'
}

run_detached() {
  # Detached background execution that works whether or not setsid is installed.
  local logf="$1"
  shift
  if command -v setsid >/dev/null 2>&1; then
    setsid "$@" >"$logf" 2>&1 </dev/null &
  else
    nohup "$@" >"$logf" 2>&1 </dev/null &
  fi
}

b64_encode_stdin() {
  # Portable Base64 encoder (no line wraps): works on BusyBox/OpenWrt even without coreutils-base64.
  if command -v base64 >/dev/null 2>&1; then
    base64 | tr -d '\r\n'
  elif command -v ucode >/dev/null 2>&1; then
    ucode -e 'import { stdin } from "fs"; printf("%s", b64enc(stdin.read("all")));'
  elif command -v openssl >/dev/null 2>&1; then
    openssl base64 -A
  elif command -v python3 >/dev/null 2>&1; then
    python3 -c 'import sys,base64; sys.stdout.write(base64.b64encode(sys.stdin.buffer.read()).decode("ascii"))'
  else
    # Pure POSIX/BusyBox fallback using od + awk
    od -An -tx1 -v | awk '
      BEGIN {
        b64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        for (i = 0; i < 16; i++) hex[substr("0123456789abcdef", i+1, 1)] = i
        n = 0
      }
      {
        for (i = 1; i <= NF; i++) {
          h = tolower($i)
          b[n++] = hex[substr(h,1,1)] * 16 + hex[substr(h,2,1)]
        }
      }
      END {
        out = ""
        for (i = 0; i < n; i += 3) {
          b0 = b[i]
          has1 = (i + 1 < n); b1 = has1 ? b[i+1] : 0
          has2 = (i + 2 < n); b2 = has2 ? b[i+2] : 0
          c0 = int(b0 / 4)
          c1 = (b0 % 4) * 16 + int(b1 / 16)
          c2 = (b1 % 16) * 4 + int(b2 / 64)
          c3 = b2 % 64
          out = out substr(b64, c0+1, 1) substr(b64, c1+1, 1)
          out = out (has1 ? substr(b64, c2+1, 1) : "=")
          out = out (has2 ? substr(b64, c3+1, 1) : "=")
        }
        printf "%s", out
      }
    '
  fi
}

b64_encode_str() {
  printf '%s' "$1" | b64_encode_stdin
}

b64_encode_file() {
  [ -r "$1" ] || return 0
  b64_encode_stdin < "$1"
}
