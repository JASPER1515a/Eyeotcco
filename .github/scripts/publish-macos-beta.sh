#!/bin/bash
set -euo pipefail
if [[ "$GITHUB_EVENT_NAME" == push && "$GITHUB_REF" == refs/heads/release/1.5-beta ]]; then
    [[ "$HEAD_COMMIT_MESSAGE" == 'Publish verified macOS 1.5 beta' ]]
fi
tag=v1.5-beta
sha=$(git rev-parse HEAD)
marker="<!-- eyeotcco-macos-tested: $sha -->"
assets=(packages/Eyeotcco-1.5-beta-macOS-{arm64,x86_64}.zip)
for asset in "${assets[@]}"; do test -s "$asset"; done

# A rerun may finish a draft made by this job. Never reuse another release
# or redirect an existing tag to a different commit.
if gh release view "$tag" --json body,isDraft,isPrerelease,assets > "$RUNNER_TEMP/previous.json"; then
    jq -e --arg marker "$marker" '.isPrerelease and (.body | contains($marker))' "$RUNNER_TEMP/previous.json" >/dev/null
    jq -e 'all(.assets[].name; . == "Eyeotcco-1.5-beta-macOS-arm64.zip" or . == "Eyeotcco-1.5-beta-macOS-x86_64.zip")' "$RUNNER_TEMP/previous.json" >/dev/null
    exists=true
else
    exists=false
fi
if git show-ref --quiet --verify "refs/tags/$tag"; then
    test "$(git rev-parse "refs/tags/$tag^{commit}")" = "$sha"
else
    git push origin "$sha:refs/tags/$tag"
fi
if [[ "$exists" == false ]]; then
    cat > "$RUNNER_TEMP/notes.md" <<'EOF'
macOS용 이엇꼬 **1.5 베타**입니다.

- Apple Silicon(M 시리즈)용은 `arm64.zip`을 받으세요.
- Intel Mac용은 `x86_64.zip`을 받으세요.

두 패키지에 Java 17 런타임과 15종 악기를 지원하는 없는별 사운드팩 0.3.0이 포함되어 있습니다.
일반 음색은 원본 음원 파일의 재생 출력을 녹음해 만들었습니다. 플루트 반음 슬러 190방향과 피아노 반음 슬러 2방향에는 게임 안에서 녹음한 연주를 사용합니다.

Apple Silicon과 Intel Mac에서 앱을 열어 베타 버전 표기와 기본 사운드팩 로딩을 확인하고, 15종 악기를 각각 재생해 출력 신호를 검사했습니다.
EOF
    printf '\n%s\n' "$marker" >> "$RUNNER_TEMP/notes.md"
    gh release create "$tag" --verify-tag --draft --prerelease --latest=false \
        --title '이엇꼬 1.5 베타 (macOS)' --notes-file "$RUNNER_TEMP/notes.md"
fi
mkdir -p "$RUNNER_TEMP/uploaded"
for asset in "${assets[@]}"; do
    name=${asset##*/}
    if gh release view "$tag" --json assets --jq '.assets[].name' | grep -Fxq "$name"; then
        gh release download "$tag" --pattern "$name" --dir "$RUNNER_TEMP/uploaded"
        cmp "$asset" "$RUNNER_TEMP/uploaded/$name"
    else
        if [[ "$exists" == true ]]; then jq -e '.isDraft' "$RUNNER_TEMP/previous.json" >/dev/null; fi
        gh release upload "$tag" "$asset"
    fi
done
if [[ "$exists" == false ]] || jq -e '.isDraft' "$RUNNER_TEMP/previous.json" >/dev/null; then
    gh release edit "$tag" --draft=false --prerelease --latest=false
fi
