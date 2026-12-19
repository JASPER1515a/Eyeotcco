# Windows x64 빌드

Python 3.12 x64, Java 17, ECJ 3.42.0과 설치된 이엇꼬의 기본 실행 파일이 필요합니다. 동일한 Java 실행 환경·런처·MabiIcco 기반 JAR를 쓰기 위해 기존 MSI의 설치 폴더를 지정합니다. 빌드 스크립트는 packaging/base-files.json에 적힌 파일의 SHA-256을 대조합니다. 이전 편집기 JAR, 개인 설정, 악보와 이전 소스 묶음은 빌드 입력에 포함되지 않습니다. 음원은 --soundpacks로 지정한 폴더에서 packaging/soundbanks.json의 고정 크기·SHA-256과 일치하는 6개 파일만 복사합니다.

기본 출력은 자동 업데이트를 제외한 Windows 시험 ZIP입니다. `--msi`를 지정하면 정식 설치 경로와 업그레이드 코드를 사용하는 MSI를 생성합니다. 빌드는 설치 파일을 만들기만 하며 개발 PC에 설치하지 않습니다. 현재 1.6.1 공개 배포는 수동 설치용 사전 릴리스이며 latest 채널은 변경하지 않습니다.

1. 새로 구성할 때는 PowerShell에서 py -3.12 packaging/prepare_reader.py --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --output C:/tools/omr 를 실행합니다. 해시를 확인한 파일로 빈 경로에 구성합니다. 이미 준비했다면 시험판에서 검증한 인식 엔진의 `omr` 폴더를 지정합니다. 프로젝트 루트에 두면 `--reader`를 생략할 수 있습니다. Windows Python 3.12.10 x64, CPU PyTorch 2.8.0, torchvision 0.23.0, Copisteria 1.3.4와 Copista 2M·28M, PDFium과 기존 Verovio 구성품을 포함합니다. 편집기에서는 MusicXML을 직접 사용합니다. NumPy 2.2.6의 `numpy/_core/tests/_natype.py`를 유지해야 합니다. 배포본 안의 모델 파일 해시는 인식 시 확인합니다.
2. [ECJ 3.42.0](https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.42.0/ecj-3.42.0.jar)을 내려받습니다.
3. PowerShell에서 아래 명령을 실행합니다. java.exe가 PATH에 없으면 --java에 Java 17 실행 파일의 전체 경로를 지정하세요.

```powershell
py -3.12 packaging/build.py --reader C:/tools/omr --soundpacks C:/assets/soundpack --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar
```

dist 폴더에 시험 ZIP이 생성됩니다. `--work-dir C:/builds/Eyeotcco-1.6.1`을 추가하면 새 빈 폴더에 stage, 컴파일 입력 해시, 35개 Java 검사 결과와 로그를 남깁니다. 기존 앱 또는 사용 중인 시험판 폴더를 빌드 경로로 지정하지 마세요. source 폴더는 수정된 전체 Java 소스입니다. original-source.zip은 코드 차이를 비교할 때 쓰는 MabiIcco 1.5.12 기반 소스입니다. 빌드는 원본과 달라진 Java 파일을 모두 새로 컴파일하며, 편집기 리소스와 함께 Eyeotcco.jar로 묶습니다.

### 악보 인식 회귀 테스트

- Windows 시험 ZIP의 `omr` 폴더에서 `python.exe -B -m unittest discover -s C:/src/Eyeotcco/tests -p "test_*.py"`를 실행하세요. 저장소 위치에 맞게 경로를 조정하세요. 합성 PDF와 MusicXML 예제만 사용합니다.
- 빌드 중 Java 17의 35개 회귀 검사로 편집·압축·2400자 제한·작은 패널·테마·음원 선택·시작 시 업데이트 확인을 검사합니다. MSI 빌드는 실제 서명된 기존 피드와 오프라인 모의 작업을 사용하는 Windows 업데이트 프로토콜 검사도 실행합니다. 테스트는 네트워크 다운로드나 MSI 설치를 실행하지 않습니다.
- 명령줄로 읽을 때는 `python.exe -B -X utf8 recognize.py ../Samples/Piano-24.pdf result.musicxml 28m`을 실행하세요. 결과에는 4마디, 24음이 있습니다. 출력은 압축하지 않은 partwise MusicXML입니다.

- 연주 지시의 인식 결과는 표준 출력에 `MARK 140 8` 형식으로 전달됩니다. `MARK_ONLY`는 악보 본문 없이 지시만 읽은 상태이며 MusicXML을 만들지 않습니다. 시험용 `Samples/Swing-Score.png`는 4/4 두 마디, 8분음표 16개, 140 BPM, 스윙 2:1입니다.
- 스윙, 악보 재열기, 최대 여덟 마디의 코드 진행, 구간 반복과 음색 경계 안내 설정은 Java 회귀 테스트에 포함됩니다.

### 미리듣기 음원

1.6.1 Windows 설치판에는 `Sorisomun_Complete.dls`와 `Spirit/MSXspirit01.dls`부터 `MSXspirit05.dls`까지 총 6개를 함께 넣습니다. 파일 경로·크기·해시는 `packaging/soundbanks.json`에 고정되어 있으며 다른 음원이나 사용자 설정은 포함하지 않습니다. `--soundpacks`는 이 구조의 입력 폴더를 지정합니다. 첫 실행에서 소리소문+스피릿 또는 기존 음원을 선택합니다. 완료된 시험판의 음원 선택은 유지합니다. 설치형 앱의 `user-data`는 MSI 파일 목록에 넣지 않아 업그레이드 시 보존합니다.

## macOS 빌드

macOS 공용 ZIP은 Intel과 Apple Silicon에서 해당 Mac에 설치된 Java 17을 사용합니다. 다음 명령은 Windows 또는 macOS에서 실행할 수 있습니다. 기본 배포 파일의 app 폴더에 있는 원본 JAR와 라이선스는 빌드 중 SHA-256으로 검증합니다.

```sh
python3 packaging/build_macos.py --base /path/to/extracted/Eyeotcco --compiler /path/to/ecj-3.42.0.jar
```

Windows 설치본과 같은 편집기를 묶으려면 `--compiler` 대신 `--editor-jar /path/to/app/Eyeotcco.jar`를 지정하세요. Intel 또는 Apple Silicon Mac에서 Java 17 JDK 경로를 `--bundle-jdk`에 주면 해당 CPU용 런타임을 포함합니다. GitHub Actions의 **Verify macOS beta**를 수동 실행하면 두 CPU에서 각각 빌드하고 기본 음원 출력을 검사합니다.

## Windows 1.6.1 공개 배포

VERSION과 RELEASE.md를 확정하고 소스 입력을 고정한 다음 MSI를 만듭니다. Windows Python 3.12의 msilib, cryptography와 기존 배포 서명 키가 필요합니다. 키 파일은 로컬 빌드 입력으로만 사용하고 저장소·아티팩트에 넣지 않습니다.

```powershell
py -3.12 packaging/build.py --reader C:/tools/omr --soundpacks C:/assets/soundpack --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar --work-dir C:/builds/Eyeotcco-1.6.1 --msi --signing-key C:/private/eyeotcco-release.pem
```

MSI에는 현재 버전의 시작 시 확인 프로토콜을 지원하는 `Eyeotcco.Update.exe`가 들어갑니다. `py -3.12 packaging/verify_installer.py C:/builds/Eyeotcco-1.6.1`을 실행하여 `파일검증.json`과 MSI의 모든 파일을 대조하고 CAB를 별도 임시 폴더에 추출하여 확인합니다. 사용자 설정을 담지 않으며, 검증 과정에서 msiexec를 실행하거나 설치를 등록하지 않습니다. 시작 메뉴의 일반 바로가기는 MSI 버전별 아이콘 캐시 대신 설치된 실행 파일의 내장 아이콘을 사용합니다. 기존 작업 표시줄 고정 항목은 이 빌드 작업이 수정하지 않습니다.

전체 음원과 악보 인식 엔진을 포함한 1.6.1 설치 파일은 이전 도우미의 512 MiB 한도를 넘습니다. 이 버전은 **수동 설치용 사전 릴리스**로 배포하고 기존 Windows/macOS latest 피드를 유지합니다. 새 도우미의 용량 한도는 1 GiB이며 기존 서명·해시·MSI 식별 검증은 그대로 적용합니다. 이후 자동 업데이트 호환성은 새 도우미가 설치된 버전을 기준으로 확인해야 합니다.

```powershell
$version = (Get-Content VERSION).Trim()
git push origin HEAD:main
git tag "v$version"
git push origin "v$version"
gh release create "v$version" "dist/Eyeotcco-$version-x64.msi" "dist/latest.txt" --repo JASPER1515a/Eyeotcco --verify-tag --prerelease --latest=false --title "이엇꼬 Beta $version" --notes-file RELEASE.md
```

공개키는 packaging/Channel.cs에 있습니다. MSI와 latest.txt의 버전·크기·해시·서명을 새 도우미의 `--verify` 경로로 확인한 뒤 게시합니다. 이 Windows 사전 릴리스에 새 macOS 피드를 만들거나 기존 latest 릴리스를 교체하지 않습니다. 개인 시험판의 사용자 경로가 담긴 검증 묶음이나 바로가기 백업은 공개 릴리스 자산에 포함하지 않습니다.
