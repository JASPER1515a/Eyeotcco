#!/bin/bash
set -euo pipefail

bundle=${1:?expected an extracted Eyeotcco.app path}
arch=${2:-$(uname -m)}
[[ "$(uname -s)" == Darwin && "$(uname -m)" == "$arch" ]]
case "$arch" in arm64|x86_64) ;; *) exit 2 ;; esac
qa=$(cd "$(dirname "$0")" && pwd -P)
updater="$bundle/Contents/Resources/updater"
java="$bundle/Contents/runtime/bin/java"
javac="${JAVA_HOME:?a Java 17 or newer JDK is required}/bin/javac"
tmp=$(mktemp -d "${TMPDIR:-/tmp}/Eyeotcco update test.XXXXXXXX")
trap 'chmod -R u+rwX "$tmp" 2>/dev/null || true; rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/suite" "$tmp/archive/Eyeotcco.app/Contents/MacOS"
test -r "$updater/MacUpdate.class"
test -r "$updater/exchange.js"
test -x "$java"

# The test signer exists only in the test JVM. The distributed downloader never
# receives a key override, external feed URL, or a special test command line.
printf '%s\n' '#!/bin/sh' 'exit 0' > "$tmp/archive/Eyeotcco.app/Contents/MacOS/Eyeotcco"
chmod +x "$tmp/archive/Eyeotcco.app/Contents/MacOS/Eyeotcco"
cp "$bundle/Contents/Info.plist" "$tmp/archive/Eyeotcco.app/Contents/Info.plist"
/usr/bin/ditto -c -k --keepParent "$tmp/archive/Eyeotcco.app" "$tmp/package.zip"
"$javac" --release 17 -encoding UTF-8 -cp "$updater" -d "$tmp/classes" "$qa/MacUpdateFixture.java"
"$java" -cp "$tmp/classes:$updater" MacUpdateFixture "$tmp/suite" "$arch" "$updater/exchange.js" "$tmp/package.zip"
