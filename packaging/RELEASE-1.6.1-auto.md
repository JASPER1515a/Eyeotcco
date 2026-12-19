# 이엇꼬 1.6.1 Windows 베타

## 한국어

이엇꼬 1.6.1 · 시작 시 업데이트 확인과 편집 화면 개선

- Windows 설치형 앱은 시작할 때 빈 악보에서 업데이트를 먼저 확인합니다. 새 버전이 있으면 ‘업데이트가 있습니다! 업데이트를 진행할까요?’ 창에서 ‘확인’을 눌렀을 때만 다운로드와 설치를 진행합니다.
- ‘취소’하거나 창을 닫으면 현재 버전을 계속 사용합니다. 이후 악보 작업을 마치고 일반 종료해도 업데이트가 예약 실행되지 않습니다. 계속 사용할 때는 복구할 악보와 실행할 때 지정한 악보를 기존 순서대로 엽니다.
- 모바일 내보내기에서 같은 음의 타이 표기를 재조합해 더 짧은 후보를 비교합니다. 원본 편집 정보를 유지하고, 연주 결과 검증을 통과한 더 짧은 출력만 사용합니다. 각 탭의 실제 출력은 2,400자 한도를 확인합니다.
- 하단을 간결한 카드로 줄여 피아노롤 공간을 넓혔습니다. 멜로디·화음1·화음2의 모바일 출력 글자 수를 표시하며, 오른쪽에서 ‘기존 구성으로 전환’과 표시 설정을 사용할 수 있습니다. 폭·높이·글자 및 컨트롤 크기를 조절하고, 카드를 두 번 클릭해 MML을 편집할 수 있습니다. 최종 내보내기의 선택 범위와 템포 배치에 따라 글자 수는 달라질 수 있습니다.
- 버튼이나 도구 창을 사용한 뒤 스페이스바를 누르면 버튼이 다시 눌리던 포커스 문제를 수정했습니다.
- 다크 모드의 글자·입력란·테두리·선택·비활성 표시와 피아노롤 색상을 함께 조정했습니다. 그레이 모드에서는 노트를 그레이톤 또는 선명한 기본색으로 선택할 수 있습니다.
- 소리소문 스튜디오의 음원팩과 PC판 마비노기의 스피릿 음원팩을 함께 설치합니다. 1.6.1 최초 실행 때 ‘소리소문 + 스피릿 음원팩’ 또는 ‘기존 음원팩’을 한 번 선택하면 다음 실행에도 유지됩니다. 현재 설정에 Test5·Test6·Test7의 선택 완료 기록이 있으면 다시 묻지 않습니다. 새 설치에서 ‘기존 음원팩’을 고르면 이전 시험판의 음원 설정을 찾아 이어받습니다.
- 하단의 ‘PC판 마비노기 악보 편집’을 켜면 스피릿 악기를 사용하고, 해제하면 선택한 모바일 음원팩으로 돌아갑니다. 작성한 악보의 악기 번호와 노트는 유지합니다.
- 새 시작 메뉴 바로가기는 설치된 실행 파일의 아이콘을 사용해 업데이트 후 아이콘이 비어 보이는 원인을 줄였습니다. 이미 고정된 오래된 바로가기의 캐시는 Windows에 남을 수 있습니다.
- 기존 코드 반주·베이스·스윙·악보 이미지 가져오기와 V0 무음 구간 재생 기능을 유지합니다.

설치 안내

1.6.1 설치 파일의 압축 방식을 개선해 기존 설치판에서도 자동업데이트로 받을 수 있게 했습니다. 프로그램과 음원팩 내용은 최초 1.6.1과 동일하며, 이미 1.6.1을 설치했다면 다시 설치할 필요가 없습니다. 1.6.0까지의 설치판은 이번 업데이트를 기존의 종료 후 설치 방식으로 받고, 적용 후부터는 빈 악보에서 확인을 받는 새 방식으로 동작합니다. Mac 자동업데이트는 기존 1.6.0을 계속 제공합니다. 기본 MSI는 설치 중 프로그램·음원 데이터를 자동으로 내려받아 검증합니다. 인터넷 없이 설치하려면 같은 릴리스의 Eyeotcco-1.6.1-Offline-x64.msi를 사용하세요. 사용자 악보와 개인 설정은 설치 파일에 포함하지 않습니다.

이엇꼬는 fourthline이 제작한 MabiIcco 기반 비공식 파생 버전입니다. 문의·버그 신고는 없는별에게 보내 주세요. https://github.com/JASPER1515a/Eyeotcco/issues

## English

Eyeotcco 1.6.1 · Startup update confirmation and editor improvements

- Installed Windows editions check for updates before opening scores. An available update is downloaded and installed only after you confirm the prompt. Cancel or close it to keep using the current version; ordinary exit never activates a queued installation. Score recovery and startup files open afterward when continuing.
- Mobile export compares equivalent tie representations and uses only shorter candidates that pass playback validation. Each output tab checks the 2,400-character limit.
- A shorter bottom panel leaves more room for the piano roll. Compact cards show mobile output lengths; the right-hand controls restore the original layout and adjust width, height and scale. Double-click a card to edit MML. Final export selections and tempo placement may change the counts.
- Fixed button focus capturing Space after using a tool. Dark mode now coordinates text, fields, borders, selections and piano-roll colors. Gray mode offers grayscale or vivid note colors.
- Includes Sorisomun Studio and PC Mabinogi Spirit soundpacks. On the first launch of 1.6.1, choose Sorisomun + Spirit or the existing soundpack once. A completed Test5, Test6 or Test7 choice in the current settings is retained. In a fresh installation, the existing-soundpack option can import sound settings from a previous test folder. The bottom-panel PC score option switches to Spirit without changing score notes or program numbers.
- New Start-menu shortcuts use the installed launcher's icon. Windows may retain cached icons for older pinned shortcuts.
- Existing accompaniment, bass, swing, sheet-image import and V0 silent-tail playback remain available.

Installation

The 1.6.1 installer now uses stronger compression and fits the existing updater limit, so installed Windows editions can update automatically. The application and soundpack payload is unchanged from the original 1.6.1; existing 1.6.1 installations need no reinstall. Versions through 1.6.0 receive this update using their existing after-exit installation flow. Afterward, updates use the new confirmation prompt on the initial empty score. macOS updates continue to offer the existing 1.6.0. The default MSI automatically downloads and verifies its program and soundpack data during setup. For an offline installation, use Eyeotcco-1.6.1-Offline-x64.msi from this release. No personal scores or settings are packaged.

Eyeotcco is an unofficial derivative of MabiIcco by fourthline. Support and bug reports: 없는별 — https://github.com/JASPER1515a/Eyeotcco/issues

## 日本語

Eyeotcco 1.6.1 · 起動時の更新確認と編集画面の改善

- Windowsインストール版は、楽譜を開く前の空の画面で更新を確認します。確認ボタンを押した場合のみダウンロードとインストールを開始します。キャンセルまたは確認画面を閉じた場合は現在の版を使い続け、通常終了時に更新を実行しません。その後、復元対象と起動時に指定した楽譜を開きます。
- モバイル出力では同じ音のタイ表記を比較し、演奏結果の検証に合格した短い候補だけを使います。各出力タブの2,400文字制限を確認します。
- 下部パネルを小さくしてピアノロールの表示領域を広げました。カードに出力文字数を表示し、右側から従来の構成に戻したり、幅・高さ・表示倍率を設定できます。カードのダブルクリックでMMLを編集できます。最終出力の選択範囲やテンポ配置によって文字数は変わる場合があります。
- ツール使用後にスペースキーでボタンが再実行されるフォーカスの問題を修正しました。ダークモードの文字・入力欄・境界線・選択色・ピアノロールを調整し、グレーモードではノートのグレー表示と鮮明な通常色を選べます。
- Sorisomun StudioとPC版マビノギのSpirit音源を同梱します。1.6.1初回起動時にSorisomun + Spiritまたは従来の音源を一度選択します。現在の設定にTest5・Test6・Test7の選択完了記録があれば再確認しません。新規インストールで従来の音源を選ぶと、以前の試験版フォルダーから音源設定を引き継げます。下部のPC楽譜編集設定でSpiritに切り替え、既存のノートと楽器番号は維持します。
- 新しいスタートメニューのショートカットはインストール先の実行ファイルのアイコンを使います。以前に固定したショートカットのキャッシュはWindowsに残る場合があります。
- コード伴奏・ベース・スウィング・楽譜画像取り込み・V0無音区間の再生機能を維持します。

インストール

1.6.1インストーラーの圧縮方式を改善し、従来の更新機能の容量制限内に収めました。Windowsのインストール版から自動更新できます。アプリと音源の内容は最初の1.6.1と同じため、すでに1.6.1をインストールした場合は再インストール不要です。1.6.0以前では今回のみ従来の終了後インストール方式で更新し、その後は空の楽譜画面で確認する新しい方式に切り替わります。macOSの自動更新は従来の1.6.0を提供します。通常のMSIはインストール中にプログラムと音源データを自動でダウンロードして検証します。オフラインでは同じリリースのEyeotcco-1.6.1-Offline-x64.msiを使用してください。個人の楽譜や設定は配布物に含みません。

本プログラムはfourthline氏が制作したMabiIccoをもとにした非公式の派生版です。お問い合わせ・不具合報告は配布元の없는별までお寄せください。https://github.com/JASPER1515a/Eyeotcco/issues
