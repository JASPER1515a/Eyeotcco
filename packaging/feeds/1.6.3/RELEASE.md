## 다운로드 · Downloads · ダウンロード

- Windows x64　[기본 설치 · Standard](https://github.com/JASPER1515a/Eyeotcco/releases/download/v1.6.3/Eyeotcco-1.6.3-x64.msi) / [오프라인 설치 · Offline](https://github.com/JASPER1515a/Eyeotcco/releases/download/v1.6.3/Eyeotcco-1.6.3-Offline-x64.msi)
- macOS　[Apple Silicon](https://github.com/JASPER1515a/Eyeotcco/releases/download/v1.6.3/Eyeotcco-1.6.3-macOS-arm64.zip) / [Intel](https://github.com/JASPER1515a/Eyeotcco/releases/download/v1.6.3/Eyeotcco-1.6.3-macOS-x86_64.zip) / [공용 ZIP · Java 17 필요](https://github.com/JASPER1515a/Eyeotcco/releases/download/v1.6.3/Eyeotcco-1.6.3-macOS.zip)

## 한국어

**편집 → 노트 스윙 전환**에서 8분음표 스윙을 적용할 때 16분음표까지 움직이던 문제를 고쳤습니다.

- **8분음표 스윙**을 선택하면 16분음표가 섞인 박은 해당 파트에서 그대로 둡니다. 같은 박에 다른 파트가 8분음표 두 개를 연주하면 그 두 음에는 스윙이 적용됩니다.
- **3연음에도 스윙 적용**을 켜면 기준 음표 두 개 길이를 채우는 연속된 3연음도 바뀝니다. 기본값은 꺼짐이며, 이때는 원래 악보의 3연음이 유지됩니다.

예를 들어 8분음표에 2:1 스윙을 적용하면 두 음은 64 + 32틱이 됩니다. 3연음도 선택하면 43 + 32 + 21틱이 됩니다. 두 경우 모두 한 박은 96틱이며, 모바일 MML에도 변환한 리듬이 반영됩니다.

Windows 1.6.1~1.6.2 설치판은 실행할 때 업데이트 창에서 **확인**을 눌러 주세요. 기본 설치 파일은 필요한 CAB 파일을 자동으로 받습니다. Mac 1.5.5~1.6.2에서는 다운로드가 끝나면 악보를 저장하고 **⌘Q**로 완전히 종료해 주세요. Mac에 새로 설치할 때는 칩에 맞는 ZIP을 풀고 `Eyeotcco.app`을 응용 프로그램 폴더로 옮기세요.

## 日本語

「音符のスウィング変換」で8分音符を選んでも16分音符のタイミングまで変わる問題を修正しました。

- **8分音符**を選ぶと、16分音符が混在する拍はそのパートだけ元のタイミングを維持します。同じ拍でも、別のパートの8分音符にはスウィングがかかります。
- **「既存の3連符にもスウィングを適用」** をオンにすると、基準音符2つ分の長さを埋める連続した3連符も変換できます。初期設定ではオフで、元の3連符を維持します。

8分音符に2:1のスウィングをかけると、2音は64 + 32ティック、対象に含めた3連符は43 + 32 + 21ティックになります。どちらも1拍は96ティックのままです。モバイル MML の書き出しにも変換後のリズムが反映されます。

Windows 1.6.1〜1.6.2 では起動時に更新を承認してください。通常のインストーラーは必要な CAB を自動で取得します。Mac 1.5.5〜1.6.2 ではダウンロード後に楽譜を保存し、**⌘Q** でアプリを終了してください。Mac に新しくインストールする場合は、お使いのチップに対応する ZIP を展開し、`Eyeotcco.app` を「アプリケーション」に移動してください。

## English

Fixed an issue in **Convert note swing** that shifted sixteenth notes when you selected eighth-note swing.

- **Eighth-note swing** now leaves a beat containing sixteenth notes unchanged in that part. Pairs of eighth notes in other parts can still swing on the same beat.
- **Apply swing to existing triplets** is off by default. Turn it on to include three consecutive triplet notes spanning two notes of the selected value.

With 2:1 eighth-note swing, a pair becomes 64 + 32 ticks. With triplets enabled, a triplet becomes 43 + 32 + 21 ticks. Both fill a 96-tick beat. Mobile MML exports preserve the adjusted rhythm.

On Windows 1.6.1–1.6.2, confirm the update at startup. The standard installer downloads the required CAB automatically. On Mac 1.5.5–1.6.2, save your work and quit with **⌘Q** once the download finishes. For a new Mac installation, unzip the package for your chip and move `Eyeotcco.app` to Applications. Both the Apple Silicon and Intel packages include Java 17.
