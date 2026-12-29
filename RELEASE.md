# 이엇꼬 1.6.3 베타

## 한국어

이엇꼬 1.6.3 베타

편집 → 노트 스윙 전환

- 8분음표 스윙을 선택하면 같은 파트에서 16분음표가 섞인 박은 그대로 둡니다. 다른 파트의 8분음표에는 스윙이 적용됩니다.
- 원래 악보에 있는 3연음은 기본적으로 유지됩니다. 함께 바꾸려면 ‘3연음에도 스윙 적용’을 켜세요. 기준 음표 두 개 길이를 채우는 연속된 세 음에 적용됩니다.
- 예를 들어 8분음표에 2:1 스윙을 적용하면 두 음은 64 + 32틱이 됩니다. 3연음도 선택하면 43 + 32 + 21틱이 됩니다. 두 경우 모두 한 박의 길이는 96틱으로 유지됩니다.

모바일 MML 내보내기에서는 변환한 리듬을 그대로 사용합니다.

## 日本語

Eyeotcco 1.6.3 ベータ

- 8分音符のスウィングを選んだとき、16分音符が混在する拍のタイミングを維持します。他のパートの8分音符にはスウィングがかかります。
- 既存の3連符は初期設定では変更しません。「既存の3連符にもスウィングを適用」をオンにすると、基準音符2つ分の長さを埋める連続した3音も変換できます。
- 8分音符に2:1のスウィングをかけると、2音は64 + 32ティック、対象に含めた3連符は43 + 32 + 21ティックになります。どちらも1拍の長さは96ティックのままです。

モバイル MML の書き出しにも変換後のリズムが反映されます。

## English

Eyeotcco 1.6.3 Beta

- Eighth-note swing now leaves beats containing sixteenth notes unchanged in that part. Eighth notes in other parts can still swing.
- Existing triplets keep their original timing by default. Enable “Apply swing to existing triplets” to include three consecutive triplet notes that fill the duration of two notes of the selected value.
- With 2:1 eighth-note swing, a pair becomes 64 + 32 ticks. With triplets enabled, a triplet becomes 43 + 32 + 21 ticks. Both still fill a 96-tick beat.

Mobile MML exports preserve the adjusted rhythm.
