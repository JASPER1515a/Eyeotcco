# 이엇꼬 1.6.2 베타 2

## 한국어

이엇꼬 1.6.2 베타 2

피아노롤

- 다크 모드에서 마디선을 박자선보다 밝게 표시합니다. 건반 옆에 옥타브 번호를 항상 표시합니다.
- 하단 오른쪽 ‘노트 높이’에서 −와 + 버튼을 누르거나 원하는 높이를 고르세요. 6~24px 사이에서 2px씩 조절할 수 있습니다. 처음 사용할 때는 12px로 시작하며, 이전에 저장한 높이가 있으면 그대로 사용합니다.

모바일 MML 내보내기

- ‘복사 글자 수’에는 선택한 파트가 클립보드에 들어갈 때의 길이가 표시됩니다. 파트 선택이나 N 명령 허용 설정을 바꾸면 다시 계산합니다.
- 64분음표, 이음줄, 짧은 쉼표가 많은 구간에서 기본 음길이와 표기 방법을 함께 비교합니다. 음높이, 시작 위치, 길이, 볼륨, 이음줄, 튜닝, 템포를 확인한 뒤 더 짧은 표기를 적용합니다. 원본 악보는 그대로 유지됩니다.
- 64분음표가 기본일 때는 ‘R32R.’를, 32분음표가 기본일 때는 ‘R16R.’를 ‘RRR.’로 줄일 수 있습니다. 박자와 템포가 그대로이고 최종 복사 글자 수가 줄어들 때만 적용합니다.
- 한 탭이라도 2,400자를 넘으면 복사할 수 없습니다. 악보집에서 해당 파트를 분할해 주세요.

## 日本語

Eyeotcco 1.6.2 ベータ 2

ピアノロール

- ダークモードで小節線を拍の線より明るくしました。鍵盤の横にオクターブ番号を表示します。
- 画面右下の「ノートの高さ」で、− と ＋ のボタンまたは一覧から 6〜24px の範囲で 2px ずつ調整できます。初期値は 12px です。保存済みの設定は引き継がれます。

モバイル用 MML の書き出し

- 「コピー文字数」に、選択した各パートのクリップボード出力の長さを表示します。パートの選択や N コマンドの設定を変更すると再計算します。
- 64分音符やタイ、短い休符が多い箇所で、既定の音長と分割方法をまとめて比較します。音高、開始位置、長さ、音量、音のつながり、調律、テンポが変わらず、文字数が減る場合にのみ適用します。元の楽譜は変更しません。
- 既定の音長が64分音符なら R32R. を、32分音符なら R16R. を RRR. に短縮できます。テンポと発音のタイミングが変わらず、コピーする文字数が減る場合にだけ適用します。
- 1つでも 2,400 文字を超えるパートがあるとコピーできません。楽譜集で分割してください。

## English

Eyeotcco 1.6.2 Beta 2

Piano roll

- In dark mode, bar lines are brighter than beat lines. Octave numbers stay visible beside the keyboard.
- Use the buttons or the Note height list at the bottom right to choose 6–24 px in 2 px steps. The default is 12 px. Saved heights are preserved.

Mobile MML export

- Copy length shows the clipboard character count for each selected part. Changing the selection or the N command option updates the counts.
- For passages with 64th notes, ties or short rests, the exporter considers the default note length and alternative spellings together. It accepts a shorter result only after checking pitch, onset, duration, volume, articulation, tuning and tempo. Your original score stays intact.
- The exporter can use “RRR.” for “R32R.” under L64 or “R16R.” under L32. It only applies the change when it saves space and preserves note timing and tempo changes.
- If any tab exceeds 2,400 characters, split the part into scorebook pages before copying.
