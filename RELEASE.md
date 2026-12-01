# 이엇꼬 1.5 베타 · macOS

이 프로그램은 fourthline이 제작한 MabiIcco를 기반으로 한 비공식 파생 버전입니다.  
파생 버전에 관한 문의 및 버그 신고는 없는별(깃허브 홈페이지)로 보내 주세요. [없는별 GitHub Issues](https://github.com/JASPER1515a/Eyeotcco/issues)

## 한국어

- **없는별 사운드팩 0.3.0**은 각 악기의 원음 파일을 재생하고 그 출력을 녹음해 만들었습니다. 새로 설치하면 류트·만돌린·플루트·샬루모·피아노·바이올린·하프·오르골·포크 기타·하모니카·고양이 하모니카·축음기·실로폰과 큰북·심벌즈를 미리 들을 수 있습니다. 플루트와 피아노에는 게임에서 연주해 별도로 녹음한 비교 음원도 사용합니다.
- `T120 L8`에서 첫 음을 V10으로 시작하고 인접 반음 두 개만 슬러로 이으면, 플루트의 상·하행 190개 연결과 피아노의 `o4d+ ↔ o4e` 두 방향을 게임 녹음으로 재생합니다. 다른 조건의 슬러는 첫 음의 녹음으로 합성합니다.
- 기존 악보에서 녹음이 없는 악기는 **미리듣기 녹음 없음**으로 표시되며 악보의 음표와 악기 번호는 그대로 유지됩니다. 그 악기의 음원이 있다면 DLS 설정에 추가해 재생할 수 있습니다.
- 모바일 선율 악기의 슬러는 첫 음의 볼륨을 유지합니다. `v15c&v1de`에서는 이은 `d`까지 V15이고, 따로 치는 `e`부터 V1입니다. 길게 이었을 때 소리가 사라지는 시점은 첫 음의 샘플과 음역에 따라 달라집니다. 게임 녹음으로 확인한 볼륨 변화는 플루트의 양수 볼륨 사이입니다. 다른 악기와 V0은 같은 규칙으로 재현합니다.
- 플루트의 **o3b ↔ o4c** 구간을 게임에서 확인된 음색 한계로 추가했습니다. 양방향 모두 피아노롤에 같은 경계가 표시되며, 이 구간을 넘는 슬러에는 기존 음색 한계 규칙이 적용됩니다.
- 편집기가 시스템 표시 언어에 맞춰 한국어·영어·일본어로 열립니다. **설정 → 언어**에서 직접 선택하고 편집기를 다시 열면 반영됩니다. 한글·일본어 표시용 대체 글꼴을 포함했습니다.
- 피아노롤을 좌우로 끌 때 음색 경계 라벨이 줄처럼 남던 문제를 수정했습니다.
- Apple Silicon용은 `arm64`, Intel용은 `x86_64` ZIP을 선택하세요. 두 패키지에는 Java가 포함되어 있습니다. 공용 ZIP을 사용할 경우 Mac에 맞는 Java 17을 설치하세요. Finder에서 ZIP을 풀고 **Eyeotcco.app**을 응용 프로그램 폴더로 옮겨 여세요.

## English

- A fresh installation uses **Eopneunbyeol Sound Pack 0.3.0**, made by playing the original instrument audio files and recording their output. It covers 13 pitched instruments plus bass drum and cymbals. Flute and piano also use reference performances recorded in the game.
- At `T120 L8` with an initial V10, an isolated two-note semitone slur uses in-game recordings for 190 directional flute transitions and both directions of `o4d+ ↔ o4e` on piano. Other slurs use the opening note's recording.
- An instrument missing from the selected banks displays **no preview recording**. Its notes and instrument number stay in the score. Add a DLS with that instrument to the DLS settings to hear it.
- Mobile pitched instruments keep the first note's volume through a slur. In `v15c&v1de`, the connected `d` uses V15 and the separate `e` uses V1. The starting sample and register affect how long a sound lasts. The in-game volume comparisons cover changes between positive flute volumes. The preview also applies the rule to other instruments and V0.
- The flute now has a confirmed timbre boundary between **o3b and o4c**. The piano roll shows it at o4c, and slur editing checks crossings in both directions.
- Eyeotcco follows your system display language and supports English, Korean and Japanese. Choose **Setup → Language** to override it. Reopen the editor to apply your choice.
- Timbre boundary labels now redraw correctly when you drag or scroll the piano roll.
- Choose the `arm64` ZIP for Apple Silicon or `x86_64` for Intel. Both include Java. For the portable ZIP, install Java 17 for your Mac. Extract the ZIP in Finder, move **Eyeotcco.app** to Applications, and open it.

## 日本語

- **Eopneunbyeol Sound Pack 0.3.0** を同梱しました。各楽器の元の音声ファイルを再生し、その出力を録音して作った音源です。旋律楽器13種と大太鼓・シンバルを試聴できます。フルートとピアノには、ゲーム内で実際に演奏して録音した比較用の音源も使っています。
- `T120 L8` で最初の音を V10 にして半音差の2音だけをつないだとき、フルートの上行・下行計190通りとピアノの `o4d+ ↔ o4e` の両方向にはゲーム内録音を使います。それ以外のスラーは先頭音の録音で合成します。
- 選択中の音源にない楽器は **試聴用録音なし** と表示されます。楽譜の音符と楽器番号は保持されます。その楽器を収録した DLS を音源設定に追加すると試聴できます。
- モバイル版の旋律楽器では、スラーの先頭の音量を保持します。`v15c&v1de` では、つながった `d` まで V15 で鳴り、独立した `e` から V1 になります。音の持続時間は先頭のサンプルと音域に左右されます。ゲーム内録音で音量を比較したのはフルートで正の値の間を変更した場合です。他の楽器と V0 にも同じ規則を適用します。
- フルートの **o3b ↔ o4c** をゲーム内で確認された音色境界として追加しました。ピアノロールでは o4c に境界が表示され、上行・下行のどちらでも境界をまたぐスラーを判定します。
- システムの表示言語に合わせて、日本語・韓国語・英語で起動します。「設定 → 言語」から変更し、エディターを開き直すと反映されます。
- ピアノロールを左右にドラッグした際に音色境界のラベルが帯状に残る問題を修正しました。
- Apple Silicon は `arm64`、Intel Mac は `x86_64` の ZIP を選んでください。どちらも Java を同梱しています。共通版 ZIP を使う場合は Mac に合った Java 17 をインストールしてください。Finder で ZIP を展開し、**Eyeotcco.app** を「アプリケーション」に移して開きます。
