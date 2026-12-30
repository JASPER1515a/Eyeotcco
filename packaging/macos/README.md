# Eyeotcco for macOS

## 한국어

1.6.4에서 음원팩을 바꾸려면 **설정 → 음원 파일(DLS) 변경 → 전체 교체…**를 선택하세요. ‘추가’를 사용하면 같은 악기는 새 파일의 음색으로 연주됩니다. ‘확인’을 누르면 재시작 없이 바로 적용되며, 파일을 불러올 수 없으면 기존 음원이 유지됩니다. 도구 모음에서 편집 도구를 선택한 뒤에도 스페이스바로 재생할 수 있습니다.

소리소문 스튜디오와 스피릿 음원팩 6개 파일이 포함됩니다. 처음 실행할 때 ‘소리소문 + 스피릿 음원팩’ 또는 ‘기존 음원팩’을 선택하세요. 하단의 ‘PC판 마비노기 악보 편집’을 켜면 스피릿 음원으로 미리 들을 수 있습니다. 악보 이미지 가져오기는 Windows 전용입니다.

1. 공용 ZIP은 Java 17을 사용합니다. Java가 없다면 이 Mac에 맞는 Eclipse Temurin JDK 17의 macOS용 PKG를 먼저 설치하세요. Apple Silicon은 **aarch64**, Intel은 **x64**입니다. 파일명 끝이 `-arm64.zip` 또는 `-x86_64.zip`인 빌드에는 Java가 포함되어 있습니다. [Temurin 17 다운로드](https://adoptium.net/temurin/releases/?version=17&os=mac)
2. Finder에서 ZIP을 풀고 **Eyeotcco.app**을 응용 프로그램 폴더로 옮겨 여세요. 공증되지 않은 빌드를 열 때 macOS가 확인을 요청할 수 있습니다. [Apple의 앱 열기 안내](https://support.apple.com/ko-kr/102445)
3. **파일 → 열기**에서 악보를 선택하세요. 없는별 음색을 사용하려면 독립 사운드팩을 설치하고 이엇꼬를 다시 여세요. 1.5.2에서 사용하던 내장 음색도 이 방법으로 계속 사용할 수 있습니다. 독립 음원은 `~/Library/Application Support/Eyeotcco/SoundPacks/Eopneunbyeol/Eopneunbyeol.dls`에 보관되어 앱을 교체해도 유지됩니다. 다른 DLS 음원은 앱의 DLS 설정에서 선택하세요.

열 때마다 이 Mac에 맞는 새 버전을 확인합니다. 서명과 파일 검증을 거쳐 다운로드가 끝나면 악보를 저장하고 **⌘Q**로 모든 편집기를 종료하세요. 다음 실행부터 새 버전을 사용합니다. 설치 위치에 쓰기 권한이 없으면 Finder에 표시된 ZIP을 풀어 앱을 교체하세요. 언어 설정과 사용자 데이터는 `~/Library/Application Support/Eyeotcco/user-data`에 보관됩니다.

## English

In 1.6.4, choose **Setup → Change the sound source file (DLS) → Replace all…** to switch soundpacks. With “Add”, new files take priority for matching instruments. Click “OK” to apply the changes without restarting. If a file fails to load, the current soundpack stays active. You can also press Space to play after selecting an editing tool on the toolbar.

The app includes Sorisomun Studio and Spirit. At first launch, choose “Sorisomun + Spirit soundpacks” or “Existing soundpack”. Turn on “Edit PC Mabinogi scores” in the bottom panel to use Spirit. Sheet music image import is available only on Windows.

The portable ZIP uses Java 17. Install Eclipse Temurin JDK 17 for macOS if needed, choosing **aarch64** for Apple Silicon or **x64** for Intel. Builds ending in `-arm64.zip` or `-x86_64.zip` include Java. [Download Temurin 17](https://adoptium.net/temurin/releases/?version=17&os=mac)

Extract the ZIP in Finder, move **Eyeotcco.app** to Applications, and open it. Choose **File → Open** to load a score. Install the standalone Eopneunbyeol Sound Pack and restart the editor to use its instruments, including those previously bundled in 1.5.2. Its DLS stays in `~/Library/Application Support/Eyeotcco/SoundPacks/Eopneunbyeol/Eopneunbyeol.dls` across editor upgrades. You can select other soundbanks in DLS settings. macOS may prompt you when opening an unnotarized build. [Apple’s guide](https://support.apple.com/en-us/102445)

The editor checks for updates for your Mac at launch. After the signed download is verified, save your scores and quit all editors with **⌘Q**. The new version is ready on your next launch. If the installation is read-only, Finder shows the downloaded ZIP for manual replacement. Preferences stay in `~/Library/Application Support/Eyeotcco/user-data`.

## 日本語

1.6.4 では、**設定 → 音源ファイル(DLS)を変更する → すべて置換…** で音源パックを切り替えられます。同じ楽器がある場合は「追加」したファイルが優先されます。「OK」を押すと再起動せずに反映され、読み込みに失敗した場合は元の音源が維持されます。ツールバーで編集ツールを選んだ後も、スペースキーで再生できます。

Sorisomun Studio と Spirit の音源が含まれています。初回起動時に「ソリソムン + Spirit 音源パック」または「これまでの音源パック」を選びます。下部の「PC版マビノギの楽譜を編集」をオンにすると、Spirit で試聴できます。楽譜画像の取り込みは Windows 版のみ対応しています。

共通版 ZIP は Java 17 を使用します。必要に応じて macOS 用の Eclipse Temurin JDK 17 をインストールしてください。Apple Silicon は **aarch64**、Intel は **x64** を選択します。ファイル名が `-arm64.zip` または `-x86_64.zip` で終わるビルドには Java が同梱されています。[Temurin 17 ダウンロード](https://adoptium.net/temurin/releases/?version=17&os=mac)

Finder で ZIP を展開し、**Eyeotcco.app** を「アプリケーション」に移動して開きます。「ファイル」メニューから楽譜を開けます。1.5.2 に同梱されていた音色を使うには、独立版の Eopneunbyeol Sound Pack をインストールしてエディターを再起動してください。音源は `~/Library/Application Support/Eyeotcco/SoundPacks/Eopneunbyeol/Eopneunbyeol.dls` に保存され、アプリを更新しても維持されます。他の音源は DLS 設定で選択できます。未公証のビルドを開くと、macOS が確認を求める場合があります。[Apple の案内](https://support.apple.com/ja-jp/102445)

起動時にこの Mac に対応する更新を確認します。ダウンロードと署名の検証が済んだら楽譜を保存し、**⌘Q** ですべてのエディターを終了してください。次回から新版が起動します。インストール先に書き込めない場合は、Finder に表示された ZIP を展開してアプリを入れ替えてください。設定は `~/Library/Application Support/Eyeotcco/user-data` に保存されます。
