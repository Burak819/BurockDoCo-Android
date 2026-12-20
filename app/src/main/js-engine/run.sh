#!/system/bin/sh
# yt-dlp starts this as its JavaScript engine. QuickJS-ng does the work; if it does not start, fails,
# hangs or cannot solve the script, the older QuickJS from the Python package does it in the same request.
dir=${0%/*}
out=${TMPDIR:-.}/js-engine.$$
trap 'rm -f "$out" "$out.err"' EXIT

timeout "${DOCO_JS_TIMEOUT:-120}" "$dir/libqjs-ng.so" "$@" >"$out" 2>"$out.err" </dev/null
code=$?

if [ "$1" = --help ]; then
    # yt-dlp reads the engine's name and version from the help text; its exit code means nothing.
    grep -q '^QuickJS-ng version' "$out" && { cat "$out"; exit 0; }
elif [ $code -eq 0 ] && [ -s "$out" ] && ! [ -s "$out.err" ] && ! grep -q '"type":"error"' "$out"; then
    cat "$out"
    exit 0
fi

# Anything on stderr would count as a failure for yt-dlp, so the reason goes into a file for the app's log.
[ -n "$DOCO_JS_FALLBACK" ] && echo "exit $code: $(head -c 300 "$out.err" | tr '\n' ' ')" >"$DOCO_JS_FALLBACK"
"$dir/libqjs.so" "$@"
