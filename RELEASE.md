# 이엇꼬 1.5.5

## 한국어

- macOS 자동 업데이트가 새 앱의 Java 런타임을 검사할 때 발생하던 `lipo failed` 오류를 수정했습니다. 1.5.3·1.5.4 Mac 사용자는 이번 한 번 이엇꼬를 완전히 종료하고, 사용 중인 Mac에 맞는 ZIP(Apple Silicon은 arm64, Intel은 x86_64)을 내려받아 기존 앱을 교체해 주세요. 이후 업데이트부터 수정된 업데이터가 동작합니다. Windows에서는 기존 자동 업데이트 방식을 그대로 사용합니다.
- **설정 → 상단 UI 크기**에서 75%, 100%, 125%, 150% 중 하나를 선택하세요. 기본값은 100%입니다. 상단 메뉴와 도구 모음에 즉시 적용되며, 다음 실행에도 유지됩니다. 피아노롤의 확대 비율과 음표 두께는 그대로입니다.
- 선택 도구로 피아노롤의 노트를 우클릭하고 **같은 볼륨의 노트 전체 선택**을 누르세요. 현재 편집 중인 파트 전체에서 클릭한 노트와 V값이 같은 노트를 선택합니다. 예를 들어 멜로디의 V8 노트를 클릭하면 화면 밖에 있는 멜로디의 V8 노트까지 선택되며, 화음 파트의 V8 노트는 선택되지 않습니다.

## English

- Fixed the `lipo failed` error when the macOS updater checks the new Java runtime. If you use 1.5.3 or 1.5.4 on Mac, quit Eyeotcco and replace the app once using the ZIP for your Mac (arm64 for Apple Silicon, x86_64 for Intel). Future updates use the corrected updater. Windows updates work as before.
- In **Settings → Top UI size**, choose 75%, 100% (default), 125% or 150%. The top menus and toolbars resize immediately. The setting is saved, and the piano roll keeps its zoom level and note height.
- With the selection tool, right-click a note and choose **Select all notes with the same volume**. This selects every note with the same stored V value in the active part, including notes outside the viewport.

## 日本語

- macOS のアップデーターが新しい Java ランタイムを検証するときの `lipo failed` エラーを修正しました。Mac 版 1.5.3・1.5.4 をお使いの方は、今回に限り、イオッコを終了してからお使いの Mac に合う ZIP（Apple Silicon は arm64、Intel は x86_64）でアプリを置き換えてください。次回以降は修正済みのアップデーターが動作します。Windows の更新方法は従来どおりです。
- **設定 → 上部 UI のサイズ** で 75%、100%（初期値）、125%、150% から選べます。上部のメニューとツールバーにすぐに反映され、次回の起動時にも設定が保持されます。ピアノロールの表示倍率と音符の高さは変わりません。
- 選択ツールで音符を右クリックし、**同じ音量の音符をすべて選択** を選ぶと、編集中のパートにある同じ V 値の音符を画面外も含めて選択できます。

이엇꼬는 fourthline이 제작한 MabiIcco를 기반으로 한 비공식 파생 버전입니다. [없는별 GitHub Issues](https://github.com/JASPER1515a/Eyeotcco/issues)
