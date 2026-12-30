#!/bin/bash
# Run in a fresh macOS runner with the original signed release.
set -euo pipefail
test "$(uname -m)" = "$ARCH"
root=$(mktemp -d "$RUNNER_TEMP/Real Eyeotcco Upgrade.XXXXXX")
cd "$root"
mkdir 'Applications' 'user data'
origin=https://github.com/JASPER1515a/Eyeotcco/releases
curl -q --proto '=https' --proto-redir '=https' -fsSL --retry 3 --max-time 180 "$origin/download/v1.6.3/Eyeotcco-1.6.3-macOS-$ARCH.zip" -o old.zip
printf '%s  old.zip\n' "$OLD_SHA" | shasum -a 256 -c -
ditto -x -k old.zip initial
app="$root/Applications/Eyeotcco.app"
data="$root/user data"
mv initial/Eyeotcco-1.6.3-macOS/Eyeotcco.app "$app"
c="$app/Contents"
version() { /usr/libexec/PlistBuddy -c 'Print :CFBundleVersion' "$c/Info.plist"; }
test "$(version)" = 1.6.3
codesign --verify --deep --strict "$app"
lipo "$c/runtime/bin/java" -verify_arch "$ARCH"
cmp "$c/Resources/updater/update-public.der" "$GITHUB_WORKSPACE/packaging/macos/update-public.der"
test -s "$c/Resources/updater/MacUpdate.class"
cp "$c/Resources/updater/update-public.der" original-public.der
# Wait for GitHub's public latest redirect. The worker fetches its own copy.
url="$origin/latest/download/latest-macos-$ARCH.txt"
ready=no
for ((i=0; i<65; ++i)); do
  if curl -q --proto '=https' --proto-redir '=https' -fsSL --max-time 10 --max-filesize 4096 "$url" -o public-feed.txt &&
      test "$(sed -n '2p' public-feed.txt)" = 1.6.4; then
    ready=yes
    break
  fi
  sleep 5
done
test "$ready" = yes
cmp public-feed.txt "$GITHUB_WORKSPACE/packaging/feeds/1.6.4/latest-macos-$ARCH.txt"
test "$(sed -n '1p' public-feed.txt)" = "Eyeotcco/macos/$ARCH/stable/1"
mkdir -p "$data/user-data"
printf '%s\n' 'preserve this user preference marker' > "$data/user-data/keep"
marker=$(shasum -a 256 "$data/user-data/keep")
printf 'ui.language=ko\napp.dls_file=@sorisomun-soundbank\nui.seenRelease=1.6.3\n' > "$data/user-data/.mabiicco.config"
printf 'MML@cdefgab,,;\n' > "$data/example.mml"
preserved=$(shasum -a 256 "$data/user-data/.mabiicco.config" "$data/example.mml")
# Hold the same shared record lock as an open editor.
python3 - "$data" <<'PY' &
import fcntl, pathlib, sys, time
data = pathlib.Path(sys.argv[1])
with (data / "editors.lock").open("a+b") as lock:
    fcntl.lockf(lock, fcntl.LOCK_SH)
    (data / "reader-ready").touch()
    deadline = time.monotonic() + 540
    while not (data / "reader-quit").exists() and time.monotonic() < deadline:
        time.sleep(0.1)
PY
reader=$!
trap 'touch "$data/reader-quit"' EXIT
for ((i=0; i<100; ++i)); do [[ ! -e "$data/reader-ready" ]] || break; sleep 0.1; done
test -e "$data/reader-ready"
"$c/runtime/bin/java" -cp "$c/Resources/updater" MacUpdate --worker "$app" "$data" >worker.log 2>&1 &
worker=$!
status="$data/last-update.txt"
for ((i=0; i<360; ++i)); do
  if [[ -f "$status" ]] && grep -Fq 'Downloaded 1.6.4; will install after all editor windows close.' "$status"; then break; fi
  if ! kill -0 "$worker" 2>/dev/null; then break; fi
  sleep 1
done
cat "$status" worker.log || true
grep -Fq 'Downloaded 1.6.4; will install after all editor windows close.' "$status"
test "$(version)" = 1.6.3
# While waiting for the exclusive lock the worker retains the exact descriptor
# whose RSA signature it accepted with the original app's public key.
cmp public-feed.txt "$data/updates"/download-*/feed
downloaded="$data/updates/Eyeotcco-1.6.4-macOS-$ARCH.zip"
test -s "$downloaded"
test "$(stat -f '%z' "$downloaded")" = "$(sed -n '3p' public-feed.txt)"
downloaded_sha=$(shasum -a 256 "$downloaded" | cut -d' ' -f1)
test "$downloaded_sha" = "$(sed -n '4p' public-feed.txt)"
quarantine=$(xattr -p com.apple.quarantine "$downloaded")
test -n "$quarantine"
unzip -p "$downloaded" Eyeotcco-1.6.4-macOS/Eyeotcco.app/Contents/Resources/app/Eyeotcco.jar > expected.jar
unzip -p expected.jar META-INF/MANIFEST.MF | tr -d '\r' | grep -Fx 'Implementation-Version: 1.6.4'
unzip -p expected.jar eyeotcco/RELEASE.md > notes.md
grep -Fq '1.6.4' notes.md
test "$(version)" = 1.6.3
touch "$data/reader-quit"
wait "$reader"
wait "$worker"
cat "$status"
grep -Eq ' Installed 1\.6\.4$' "$status"
test "$(version)" = 1.6.4
test "$(plutil -extract CFBundleShortVersionString raw "$c/Info.plist")" = 1.6.4
test "$(plutil -extract CFBundleIdentifier raw "$c/Info.plist")" = io.github.jasper1515a.eyeotcco
codesign --verify --deep --strict "$app"
lipo "$c/runtime/bin/java" -verify_arch "$ARCH"
lipo "$c/MacOS/Eyeotcco" -verify_arch "$ARCH"
printf '%s  expected.jar\n' "$TARGET_JAR_SHA" | shasum -a 256 -c -
cmp expected.jar "$c/Resources/app/Eyeotcco.jar"
cmp original-public.der "$c/Resources/updater/update-public.der"
test "$(xattr -p com.apple.quarantine "$app")" = "$quarantine"
test ! -e "$downloaded"
test "$(shasum -a 256 "$data/user-data/keep")" = "$marker"
test "$(shasum -a 256 "$data/user-data/.mabiicco.config" "$data/example.mml")" = "$preserved"
cmp notes.md "$GITHUB_WORKSPACE/RELEASE.md"
python3 - "$c/Resources/soundpack" "$GITHUB_WORKSPACE/packaging/soundbanks.json" <<'PY'
import hashlib, json, pathlib, sys
root, manifest = map(pathlib.Path, sys.argv[1:])
banks = json.loads(manifest.read_text())
assert len(banks) == 6
for bank in banks:
    path = root/bank["path"]
    assert path.stat().st_size == bank["bytes"]
    assert hashlib.sha256(path.read_bytes()).hexdigest() == bank["sha256"]
print("PASS original macOS 1.6.3 updater installed 1.6.4, all six DLS files and local settings verified.")
PY
printf 'macOS %s upgraded from 1.6.3 to 1.6.4 after editor lock release. Verified signed feed, ZIP SHA-256 %s, code signature, installed editor, quarantine and preserved preferences.\n' "$ARCH" "$downloaded_sha" >> "$GITHUB_STEP_SUMMARY"
