#!/bin/bash
set -euo pipefail

archive=$1
arch=$2
evidence=$3
mkdir -p "$evidence"
test "$(uname -m)" = "$arch"
sw_vers | tee "$evidence/macos.txt"
shasum -a 256 "$archive" | tee "$evidence/archive-sha256.txt"
unpacked=$(mktemp -d "$RUNNER_TEMP/Unpacked Eyeotcco.XXXXXX")
/usr/bin/ditto -x -k "$archive" "$unpacked"
apps=("$unpacked"/*/Eyeotcco.app)
test "${#apps[@]}" -eq 1
bundle=${apps[0]}
contents="$bundle/Contents"
plutil -lint "$contents/Info.plist"
test -x "$contents/MacOS/Eyeotcco"
/usr/bin/lipo "$contents/MacOS/Eyeotcco" -verify_arch "$arch"
/bin/sh -n "$contents/Resources/Eyeotcco-launch.sh"
resource="$contents/Resources"
app="$resource/app"
bank="$resource/soundpack/Eopneunbyeol.dls"
python3 packaging/verify_playback_soundpack.py "$resource/soundpack" | tee "$evidence/recording-provenance.txt"
classes=$(mktemp -d "$RUNNER_TEMP/eyeotcco-tests.XXXXXX")
probe=$(mktemp -d "$RUNNER_TEMP/eyeotcco-awt.XXXXXX")
renders=$(mktemp -d "$RUNNER_TEMP/eyeotcco-audio.XXXXXX")
cp="$app/Eyeotcco.jar:$app/MabiIcco.jar:$app/lib/commons-compress/*:$app/lib/flatlaf/*"
"$JAVA_HOME/bin/javac" -encoding UTF-8 --add-exports java.desktop/com.sun.media.sound=ALL-UNNAMED \
    -cp "$cp" -d "$classes" tests/MacRuntimeSmoke.java tests/CapturedPlaybackRegression.java
"$JAVA_HOME/bin/javac" -encoding UTF-8 -d "$probe" tests/MacEditorWindow.java
"$contents/runtime/bin/java" "@$resource/java-options" -Djava.awt.headless=true \
    -cp "$classes:$cp" MacRuntimeSmoke "$bank" "$renders" | tee "$evidence/audio.txt"
isolated=$(mktemp -d "$RUNNER_TEMP/eyeotcco-slur.XXXXXX")
"$contents/runtime/bin/java" "@$resource/java-options" -Djava.awt.headless=true "-Duser.home=$isolated" \
    "-Deyeotcco.bundledSoundbank=$bank" -cp "$classes:$cp" CapturedPlaybackRegression \
    "$bank" "$renders/slurs" piano | tee "$evidence/slurs.txt"

# LaunchServices opens the original app bundle. The test observer watches the
# resulting Swing frame without setting language, audio preferences or app.path.
test ! -f "$HOME/Library/Application Support/Eyeotcco/user-data/.mabiicco.config"
test ! -f "$HOME/.mabiicco.config"
system_profiler SPAudioDataType > "$evidence/audio-devices.txt"
device=("$contents/runtime/bin/java" "@$resource/java-options" -Djava.awt.headless=true -cp "$classes:$cp" MacRuntimeSmoke --output-device)
if ! "${device[@]}" > "$evidence/output-device.log" 2>&1; then
    brew install --cask blackhole-2ch
    brew install switchaudio-osx
    sudo killall coreaudiod
    for ((i = 0; i < 15; ++i)); do
        if SwitchAudioSource -t output -s 'BlackHole 2ch'; then break; fi
        sleep 1
    done
    test "$(SwitchAudioSource -t output -c)" = 'BlackHole 2ch'
    system_profiler SPAudioDataType > "$evidence/audio-devices.txt"
    "${device[@]}" >> "$evidence/output-device.log" 2>&1
fi
# Exercise the Mac's normal system-language detection on both verified builds.
if [[ "$arch" == arm64 ]]; then language=ko; else language=en; fi
/usr/bin/defaults write -g AppleLanguages -array "$language"
/usr/bin/open -n --env "EYEOTCCO_CONTENTS=$contents" --env "EYEOTCCO_EVIDENCE=$evidence" \
    --env "EYEOTCCO_EXPECTED_LANGUAGE=$language" \
    --env "JAVA_TOOL_OPTIONS=-Xbootclasspath/a:\"$probe\" -Djavax.accessibility.assistive_technologies=MacEditorWindow" \
    --stdout "$evidence/launch.log" --stderr "$evidence/launch-errors.log" "$bundle"
for ((i = 0; i < 120; ++i)); do
    if [[ -s "$evidence/window.txt" ]]; then
        cat "$evidence/window.txt"
        test -s "$evidence/editor.png"
        exit 0
    fi
    sleep 1
done
cat "$evidence/launch.log" "$evidence/launch-errors.log" >&2
echo "Timed out waiting for the native editor window and soundbank checks" >&2
exit 1
