# Windows x64 빌드

Python 3.12 x64, Java 17, ECJ 3.42.0과 설치된 이엇꼬의 기본 실행 파일이 필요합니다. 동일한 Java 실행 환경·런처·MabiIcco 기반 JAR를 쓰기 위해 기존 MSI의 설치 폴더를 지정합니다. 빌드 스크립트는 packaging/base-files.json에 적힌 파일의 SHA-256을 대조합니다. 이전 편집기 JAR, 개인 설정, 악보, 음원, 이전 소스 묶음은 빌드 입력에 포함되지 않습니다.

기본 출력은 자동 업데이트를 제외한 Windows 시험 ZIP입니다. 시험 ZIP을 전달하고 사용자가 승인한 뒤에만 `--msi`를 지정해 설치판을 만드세요. 공개 릴리스와 업데이트 채널은 승인 전에 변경하지 않습니다.

1. 새로 구성할 때는 PowerShell에서 py -3.12 packaging/prepare_reader.py --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --output C:/tools/omr 를 실행합니다. 해시를 확인한 파일로 빈 경로에 구성합니다. 이미 준비했다면 시험판에서 검증한 인식 엔진의 `omr` 폴더를 지정합니다. 프로젝트 루트에 두면 `--reader`를 생략할 수 있습니다. Windows Python 3.12.10 x64, CPU PyTorch 2.8.0, torchvision 0.23.0, Copisteria 1.3.4와 Copista 2M·28M, PDFium과 기존 Verovio 구성품을 포함합니다. 편집기에서는 MusicXML을 직접 사용합니다. NumPy 2.2.6의 `numpy/_core/tests/_natype.py`를 유지해야 합니다. 배포본 안의 모델 파일 해시는 인식 시 확인합니다.
2. [ECJ 3.42.0](https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.42.0/ecj-3.42.0.jar)을 내려받습니다.
3. PowerShell에서 아래 명령을 실행합니다. java.exe가 PATH에 없으면 --java에 Java 17 실행 파일의 전체 경로를 지정하세요.

```powershell
py -3.12 packaging/build.py --reader C:/tools/omr --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar
```

dist 폴더에 시험 ZIP이 생성됩니다. source 폴더는 수정된 전체 Java 소스입니다. original-source.zip은 코드 차이를 비교할 때 쓰는 MabiIcco 1.5.12 기반 소스입니다. 빌드는 원본과 달라진 Java 파일을 모두 새로 컴파일하며, 편집기 리소스와 함께 Eyeotcco.jar로 묶습니다.

### 악보 인식 회귀 테스트

- Windows 시험 ZIP의 `omr` 폴더에서 `python.exe -B -m unittest discover -s C:/src/Eyeotcco/tests -p "test_*.py"`를 실행하세요. 저장소 위치에 맞게 경로를 조정하세요. 합성 PDF와 MusicXML 예제만 사용합니다.
- 빌드 중 Java 17에서 겹친 같은 음, 화음 펼치기, 박자·템포, 붙임줄, MMI 재열기 및 트랙 선택 창의 안내를 검사합니다.
- 명령줄로 읽을 때는 `python.exe -B -X utf8 recognize.py ../Samples/Piano-24.pdf result.musicxml 28m`을 실행하세요. 결과에는 4마디, 24음이 있습니다. 출력은 압축하지 않은 partwise MusicXML입니다.

- 연주 지시의 인식 결과는 표준 출력에 `MARK 140 8` 형식으로 전달됩니다. `MARK_ONLY`는 악보 본문 없이 지시만 읽은 상태이며 MusicXML을 만들지 않습니다. 시험용 `Samples/Swing-Score.png`는 4/4 두 마디, 8분음표 16개, 140 BPM, 스윙 2:1입니다.
- 스윙, 악보 재열기, 최대 여덟 마디의 코드 진행, 구간 반복과 음색 경계 안내 설정은 Java 회귀 테스트에 포함됩니다.

### 미리듣기 음원

1.5.3부터 편집기 빌드에는 없는별 사운드팩이 필요하지 않습니다. 음원 파일, 녹음 출처, 음원 검증과 배포는 독립 프로젝트 `Eyeotcco-SoundPack`에서 관리합니다. 음원 변경은 팩 버전으로, 악보나 재생 로직 변경은 편집기 버전으로 배포하세요.

## macOS 빌드

macOS 공용 ZIP은 Intel과 Apple Silicon에서 해당 Mac에 설치된 Java 17을 사용합니다. 다음 명령은 Windows 또는 macOS에서 실행할 수 있습니다. 기본 배포 파일의 app 폴더에 있는 원본 JAR와 라이선스는 빌드 중 SHA-256으로 검증합니다.

```sh
python3 packaging/build_macos.py --base /path/to/extracted/Eyeotcco --compiler /path/to/ecj-3.42.0.jar
```

Windows 설치본과 같은 편집기를 묶으려면 `--compiler` 대신 `--editor-jar /path/to/app/Eyeotcco.jar`를 지정하세요. Intel 또는 Apple Silicon Mac에서 Java 17 JDK 경로를 `--bundle-jdk`에 주면 해당 CPU용 런타임을 포함합니다. GitHub Actions의 **Verify macOS beta**를 수동 실행하면 두 CPU에서 각각 빌드하고 기본 음원 출력을 검사합니다.

## GitHub Releases 배포

VERSION을 높이고 RELEASE.md에 변경 사항과 원작자·문의처 고지를 적은 뒤 소스 변경을 커밋합니다. 배포자는 cryptography 패키지와 이 프로젝트의 기존 서명 개인키가 필요합니다. 다음 명령은 소스 태그와 동일한 버전의 MSI와 서명된 latest.txt를 만듭니다.

```powershell
py -3.12 -m pip install cryptography
py -3.12 packaging/build.py --reader C:/tools/omr --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar --msi --signing-key C:/private/eyeotcco-release.pem
$version = (Get-Content VERSION).Trim()
# 두 Mac에서 같은 소스로 만든 아키텍처별 ZIP을 dist에 모은 뒤 실행합니다.
foreach ($arch in 'arm64','x86_64') {
    py -3.12 packaging/sign_macos_update.py "dist/Eyeotcco-$version-macOS-$arch.zip" $arch --signing-key C:/private/eyeotcco-release.pem
    if ($LASTEXITCODE -ne 0) { throw "macOS 업데이트 서명 실패 ($arch)" }
}
git push origin HEAD:main
git tag "v$version"
git push origin "v$version"
gh release create "v$version" "dist/Eyeotcco-$version-x64.msi" "dist/latest.txt" "dist/Eyeotcco-$version-macOS-arm64.zip" "dist/latest-macos-arm64.txt" "dist/Eyeotcco-$version-macOS-x86_64.zip" "dist/latest-macos-x86_64.txt" --repo JASPER1515a/Eyeotcco --verify-tag --latest --title "이엇꼬 Beta $version" --notes-file RELEASE.md
```

공개키는 packaging/Channel.cs에 있습니다. 서명 키는 배포자 PC에서만 사용합니다. MSI와 latest.txt가 같은 릴리스에 올라가야 클라이언트가 업데이트를 확인할 수 있습니다.
