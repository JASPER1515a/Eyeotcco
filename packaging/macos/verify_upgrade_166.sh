#!/bin/bash
# Run in a fresh macOS runner with the original signed release.
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
test "${RUNNER_OS:-}" = macOS
test "${GITHUB_REPOSITORY:-}" = JASPER1515a/Eyeotcco
test "$(uname -m)" = "$ARCH"
test "$GITHUB_REF" = refs/heads/main
test "$TARGET_VERSION" = 1.6.6
previous=1.6.5
jar_sha=258f43847734e977cdb67110157c6f3cd24394cf603088d20b08eaa1649f2b8b
notes_sha=7c6a808294cb60f1cf257f4a857967eb84d874ac1183a448306baea0a626d5ec
case "$ARCH" in
  arm64)
    old_sha=206f3b8402fa71668c86582596e25780e45ab83f6e132076098739a03e295486
    package_sha=81144598788bf9c32d04d4feeab7f99008d9618273796c64c9e72dd1762f4764
    package_size=336647199
    ;;
  x86_64)
    old_sha=0e193d3a7b510a9cdb09b189375be49919e67975ce908421fc678fadf2f5cce0
    package_sha=000e4c4d0919863c9e7a6dafe05ea02116388fc9dd2a6959e843c7618d94946b
    package_size=341150167
    ;;
  *) echo 'Expected an arm64 or x86_64 runner' >&2; exit 1 ;;
esac
for pin in "$jar_sha" "$notes_sha" "$package_sha"; do [[ "$pin" =~ ^[a-f0-9]{64}$ ]]; done
[[ "$package_size" =~ ^[1-9][0-9]*$ ]] && (( package_size <= 512 * 1024 * 1024 )) || exit 1

root=$(mktemp -d "$RUNNER_TEMP/Real Eyeotcco Upgrade.XXXXXX")
cd "$root"
mkdir 'Applications' 'user data'
origin=https://github.com/JASPER1515a/Eyeotcco/releases
curl -q --proto '=https' --proto-redir '=https' -fsSL --retry 3 --max-time 180 "$origin/download/v$previous/Eyeotcco-$previous-macOS-$ARCH.zip" -o old.zip
printf '%s  old.zip\n' "$old_sha" | shasum -a 256 -c -
ditto -x -k old.zip initial
app="$root/Applications/Eyeotcco.app"
data="$root/user data"
mv "initial/Eyeotcco-$previous-macOS/Eyeotcco.app" "$app"
c="$app/Contents"
version() { /usr/libexec/PlistBuddy -c 'Print :CFBundleVersion' "$c/Info.plist"; }
test "$(version)" = "$previous"
codesign --verify --deep --strict "$app"
lipo "$c/runtime/bin/java" -verify_arch "$ARCH"
cmp "$c/Resources/updater/update-public.der" "$GITHUB_WORKSPACE/packaging/macos/update-public.der"
test -s "$c/Resources/updater/MacUpdate.class"
test "$(shasum -a 256 "$c/Resources/app/Eyeotcco.jar" | cut -d' ' -f1)" = 47fd8ababc62bdd3b83bb615c0d8d7b3f6f37d378872f29331ddbae65b7bf72b
cp "$c/Resources/updater/update-public.der" original-public.der
# Wait for GitHub's public latest redirect. The worker fetches its own copy.
url="$origin/latest/download/latest-macos-$ARCH.txt"
ready=no
for ((i=0; i<65; ++i)); do
  if curl -q --proto '=https' --proto-redir '=https' -fsSL --max-time 10 --max-filesize 4096 "$url" -o public-feed.txt &&
      test "$(sed -n '2p' public-feed.txt)" = "$TARGET_VERSION"; then
    ready=yes
    break
  fi
  sleep 5
done
test "$ready" = yes
curl -q --proto '=https' --proto-redir '=https' -fsSL --max-time 30 --retry 3 --max-filesize 4096 \
  "$origin/download/v$TARGET_VERSION/latest-macos-$ARCH.txt" -o versioned-feed.txt
cmp public-feed.txt versioned-feed.txt
test "$(sed -n '3p' public-feed.txt)" = "$package_size"
test "$(sed -n '4p' public-feed.txt)" = "$package_sha"
test "$(sed -n '1p' public-feed.txt)" = "Eyeotcco/macos/$ARCH/stable/1"
mkdir -p "$data/user-data"
printf '%s\n' 'preserve this user preference marker' > "$data/user-data/keep"
marker=$(shasum -a 256 "$data/user-data/keep")
printf 'ui.language=ko\nui.new_visual=true\nui.laf=DARK\nui.track_sidebar=true\nui.track_panel.compact=true\nui.white_palette=7355B7,6545AC,F5F2FB\napp.dls_file=@sorisomun-soundbank\nui.seenRelease=%s\n' "$previous" > "$data/user-data/.mabiicco.config"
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
  if [[ -f "$status" ]] && grep -Fq "Downloaded $TARGET_VERSION; will install after all editor windows close." "$status"; then break; fi
  if ! kill -0 "$worker" 2>/dev/null; then break; fi
  sleep 1
done
cat "$status" worker.log || true
grep -Fq "Downloaded $TARGET_VERSION; will install after all editor windows close." "$status"
test "$(version)" = "$previous"
# While waiting for the exclusive lock the worker retains the exact descriptor
# whose RSA signature it accepted with the original app's public key.
cmp public-feed.txt "$data/updates"/download-*/feed
downloaded="$data/updates/Eyeotcco-$TARGET_VERSION-macOS-$ARCH.zip"
test -s "$downloaded"
test "$(stat -f '%z' "$downloaded")" = "$(sed -n '3p' public-feed.txt)"
downloaded_sha=$(shasum -a 256 "$downloaded" | cut -d' ' -f1)
test "$downloaded_sha" = "$(sed -n '4p' public-feed.txt)"
quarantine=$(xattr -p com.apple.quarantine "$downloaded")
test -n "$quarantine"
unzip -p "$downloaded" "Eyeotcco-$TARGET_VERSION-macOS/Eyeotcco.app/Contents/Resources/app/Eyeotcco.jar" > expected.jar
unzip -p expected.jar META-INF/MANIFEST.MF | tr -d '\r' | grep -Fx "Implementation-Version: $TARGET_VERSION"
unzip -p expected.jar eyeotcco/RELEASE.md > notes.md
grep -Fq "$TARGET_VERSION" notes.md
test "$(version)" = "$previous"
touch "$data/reader-quit"
wait "$reader"
wait "$worker"
cat "$status"
grep -Fq " Installed $TARGET_VERSION" "$status"
test "$(version)" = "$TARGET_VERSION"
test "$(plutil -extract CFBundleShortVersionString raw "$c/Info.plist")" = "$TARGET_VERSION"
test "$(plutil -extract CFBundleIdentifier raw "$c/Info.plist")" = io.github.jasper1515a.eyeotcco
codesign --verify --deep --strict "$app"
lipo "$c/runtime/bin/java" -verify_arch "$ARCH"
lipo "$c/MacOS/Eyeotcco" -verify_arch "$ARCH"
printf '%s  expected.jar\n' "$jar_sha" | shasum -a 256 -c -
cmp expected.jar "$c/Resources/app/Eyeotcco.jar"
cmp original-public.der "$c/Resources/updater/update-public.der"
test "$(xattr -p com.apple.quarantine "$app")" = "$quarantine"
test ! -e "$downloaded"
test "$(shasum -a 256 "$data/user-data/keep")" = "$marker"
test "$(shasum -a 256 "$data/user-data/.mabiicco.config" "$data/example.mml")" = "$preserved"
printf '%s  notes.md\n' "$notes_sha" | shasum -a 256 -c -
python3 - "$c/Resources/soundpack" "$GITHUB_WORKSPACE/packaging/soundbanks.json" <<'PY'
import hashlib, json, pathlib, sys
root, manifest = map(pathlib.Path, sys.argv[1:])
banks = json.loads(manifest.read_text())
assert len(banks) == 6
for bank in banks:
    path = root/bank["path"]
    assert path.stat().st_size == bank["bytes"]
    assert hashlib.sha256(path.read_bytes()).hexdigest() == bank["sha256"]
print("PASS macOS 1.6.5 to 1.6.6, all six DLS files and local settings verified.")
PY
printf 'macOS %s upgraded from %s to %s after editor lock release. Verified signed feed, ZIP SHA-256 %s, code signature, installed editor, quarantine and preserved preferences.\n' "$ARCH" "$previous" "$TARGET_VERSION" "$downloaded_sha" >> "$GITHUB_STEP_SUMMARY"
