# Windows x64 빌드

Python 3.12 x64, Java 17, ECJ 3.42.0과 설치된 이엇꼬의 기본 실행 파일이 필요합니다. 동일한 Java 실행 환경·런처·MabiIcco 기반 JAR를 쓰기 위해 기존 MSI의 설치 폴더를 지정합니다. 빌드 스크립트는 packaging/base-files.json에 적힌 파일의 SHA-256을 대조합니다. 이전 편집기 JAR, 개인 설정, 악보와 이전 소스 묶음은 빌드 입력에 포함되지 않습니다. 음원은 --soundpacks로 지정한 폴더에서 packaging/soundbanks.json의 고정 크기·SHA-256과 일치하는 6개 파일만 복사합니다.

기본 출력은 자동 업데이트를 제외한 Windows 시험 ZIP입니다. `--msi`를 지정하면 정식 설치 경로와 업그레이드 코드를 사용하는 MSI를 생성합니다. 빌드는 설치 파일을 만들기만 하며 개발 PC에 설치하지 않습니다. 자동 업데이트 배포용 MSI는 기존 도우미와 호환되도록 512 MiB 이하로 제한합니다. 기본 압축은 Windows 네이티브 LZX21이며, 제한을 넘으면 릴리스 파일 복사를 중단합니다.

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
python3 packaging/build_macos.py --base /path/to/extracted/Eyeotcco --compiler /path/to/ecj-3.42.0.jar --soundpacks /path/to/soundpack
```

1.6.1의 `--soundpacks`에는 `Sorisomun_Complete.dls`와 `Spirit/` 폴더를 담은 디렉터리를 지정하세요. `packaging/soundbanks.json`에 기록된 여섯 파일을 검증한 후 앱 내부의 `Contents/Resources/soundpack`에 복사합니다. 사용자 설정과 별도로 설치한 음원은 앱 바깥의 기존 위치에 유지됩니다. `--editor-jar`는 해당 버전의 변경 안내까지 포함한 검증된 JAR가 있을 때 사용하세요. Mac에서 직접 빌드할 때는 Java 17 JDK 경로를 `--bundle-jdk`로 지정하면 해당 CPU용 런타임을 포함합니다.

### macOS 1.6.1 검증과 추가 배포

1. GitHub Actions의 `package-macos-161.yml`은 고정된 공개 배포 파일을 검증한 뒤 공용 ZIP을 만듭니다. Apple Silicon과 Intel 환경에서 각각 1.6.0의 실행 파일과 런타임을 재사용합니다. 앱 서명, 이전 업데이터의 ZIP 검사, 음원 6개와 실제 재생을 확인합니다.
2. 성공한 작업의 번호, 커밋과 ZIP 3개의 SHA-256을 `packaging/feeds/1.6.1/mac-build.json`에 기록합니다. `publish-macos-161.yml`은 해당 작업의 산출물을 다시 검증해 기존 v1.6.1 릴리스에 추가합니다. 이 단계에서는 자동 업데이트 대상을 바꾸지 않습니다.
3. 검증한 Apple Silicon용과 Intel용 ZIP에 대해 기존 배포 키로 로컬에서만 서명합니다. 서명된 `latest-macos-arm64.txt`와 `latest-macos-x86_64.txt`를 같은 폴더에 LF 형식으로 함께 반영합니다. 게시 작업은 두 서명과 배포 파일의 일치 여부, 기존 Windows 파일의 무결성을 확인한 뒤 Mac 자동 업데이트를 활성화하고 안내문과 해시 목록을 갱신합니다.
4. `upgrade-macos-161.yml`은 두 기종에서 1.6.0의 업데이터로 실제 공개 파일을 설치해 편집기 종료 대기, 앱 교체, 설정과 악보 보존을 확인합니다.

## Windows 1.6.1 공개 배포

VERSION과 RELEASE.md를 확정하고 소스 입력을 고정한 다음 MSI를 만듭니다. Windows Python 3.12의 msilib, cryptography와 기존 배포 서명 키가 필요합니다. 키 파일은 로컬 빌드 입력으로만 사용하고 저장소·아티팩트에 넣지 않습니다.

```powershell
py -3.12 packaging/build.py --reader C:/tools/omr --soundpacks C:/assets/soundpack --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar --work-dir C:/builds/Eyeotcco-1.6.1 --msi
```

MSI에는 현재 버전의 시작 시 확인 프로토콜을 지원하는 `Eyeotcco.Update.exe`가 들어갑니다. `py -3.12 packaging/verify_installer.py C:/builds/Eyeotcco-1.6.1`을 실행하여 `파일검증.json`과 MSI의 모든 파일을 대조하고 CAB를 별도 임시 폴더에 추출하여 확인합니다. 사용자 설정을 담지 않으며, 검증 과정에서 msiexec를 실행하거나 설치를 등록하지 않습니다. 시작 메뉴의 일반 바로가기는 MSI 버전별 아이콘 캐시 대신 설치된 실행 파일의 내장 아이콘을 사용합니다. 기존 작업 표시줄 고정 항목은 이 빌드 작업이 수정하지 않습니다.

전체 음원과 악보 인식 엔진은 그대로 유지합니다. 일반 빌드는 전체 오프라인 MSI를 만들고, 512 MiB를 넘으면 `automaticUpdateEligible=false`를 기록하며 자동 업데이트 descriptor를 만들지 않습니다. 1.6.1의 전체 LZX21 CAB는 584,648,416바이트로 구형 도우미의 512 MiB 한도를 넘으므로, 자동 업데이트 배포에는 아래의 외부 CAB 재구성 경로를 사용합니다. 작은 MSI는 설치 전에 같은 릴리스의 전체 CAB를 내려받아 고정된 크기와 SHA-256을 검사합니다. 다운로드·검증 실패 시 기존 버전을 제거하지 않고 설치를 중단합니다. 새 도우미의 허용 한도는 1 GiB이지만, 자동 업데이트용 최종 MSI에는 구형 도우미의 512 MiB 한도를 별도로 강제합니다. 기존 서명·해시·MSI 식별 검증은 바꾸지 않습니다.

```powershell
$version = (Get-Content VERSION).Trim()
git push origin HEAD:main
git tag "v$version"
git push origin "v$version"
gh release create "v$version" "dist/Eyeotcco-$version-x64.msi" "dist/Eyeotcco-$version-payload.cab" "dist/latest.txt" --repo JASPER1515a/Eyeotcco --verify-tag --latest --title "이엇꼬 Beta $version" --notes-file RELEASE.md
```

공개키는 packaging/Channel.cs에 있습니다. MSI와 latest.txt의 버전·크기·해시·서명을 새 도우미의 `--verify` 경로로 확인한 뒤 게시합니다. Windows 릴리스를 latest로 지정할 때 macOS용 최신 바이너리를 만들지 않았다면, 이전 macOS 릴리스의 서명된 피드 두 개를 바이트 그대로 함께 첨부합니다. 각 피드의 기존 버전·파일 경로·서명은 바꾸지 않습니다. 개인 시험판의 사용자 경로가 담긴 검증 묶음이나 바로가기 백업은 공개 릴리스 자산에 포함하지 않습니다.

### 기존 1.6.1 설치 파일을 외부 CAB 방식으로 재구성하기

이미 검증한 앱과 음원 파일은 다시 빌드하지 않습니다. 원본 MSI와 stage를 보존하고, 동일한 MSI File 순서와 파일 키로 생성한 LZX21 CAB를 별도의 공개 자산으로 둡니다. `packaging/cabinet.py`는 기본 빌드의 숫자 파일 별칭을 사용하여 DDF 경로 인코딩 문제를 피합니다. 원본 전체 MSI는 `Eyeotcco-1.6.1-Offline-x64.msi`라는 별도 이름으로 보존할 수 있습니다.

```powershell
py -3.12 packaging/cabinet.py --stage C:/builds/Eyeotcco-1.6.1/stage --output C:/builds/lzx/payload-lzx.cab --work-dir C:/builds/lzx-work
py -3.12 packaging/repack_installer.py --source C:/backup/Eyeotcco-1.6.1-x64.msi --source-sha256 ORIGINAL_SHA256 --stage C:/builds/Eyeotcco-1.6.1/stage --cab C:/builds/lzx/payload-lzx.cab --output C:/builds/repacked/Eyeotcco-1.6.1-x64.msi --work-dir C:/builds/repack-verification --external-media
py -3.12 packaging/publish.py C:/builds/repacked/Eyeotcco-1.6.1-x64.msi C:/private/eyeotcco-release.pem C:/builds/repacked/latest.txt
```

출력과 검증 폴더는 새 경로여야 합니다. 도구는 먼저 CAB의 순서·파일 크기·LZX21 형식을 검사하고 Windows `expand.exe`로 9,117개 파일을 추출하여 stage의 해시와 대조합니다. 고정된 CAB 파일명·GitHub 릴리스 URL·크기·해시를 생성된 `InstallMediaConfiguration.cs`에 넣어 설치 미디어 도우미를 컴파일합니다. 원본을 바꾸지 않는 Windows Installer 출력 데이터베이스 모드로 내장 CAB를 제거하고 Media 테이블을 외부 CAB로 바꿉니다. `ResolveSource` 다음에 동기식 `DownloadMedia`를 실행하며, 기존 버전 보존·제거 동작보다 앞에서 성공 여부를 확인합니다. 제거 작업에서는 두 동작을 건너뜁니다.

PackageCode는 새 GUID를 사용합니다. ProductCode·UpgradeCode·버전·기존 File/Component/Feature 테이블·9,117개 파일·설정 보존 동작은 유지합니다. 기존 테이블은 Media/Binary/CustomAction/InstallExecuteSequence의 정해진 행 추가·변경만 허용하며 모든 다른 테이블과 기존 바이너리 객체가 동일한지 대조합니다. 최종 MSI가 512 MiB 이하인지 확인하고 검증 JSON을 남깁니다. `external-media.json`의 `remoteAssetName`으로 원본 CAB 바이트를 함께 배포합니다. 도우미는 MSI의 8.3 이름 규칙에 맞춰 `fileName`의 로컬 이름(`eyeot161.cab`)으로 저장합니다. 두 이름을 바꾸어 사용하지 마세요. 설치판 복구 시에도 원본 설치 미디어 경로를 사용하므로, 해당 경로가 사라졌거나 쓰기 불가능하면 Windows Installer의 원본 경로 선택이 필요할 수 있습니다.

기존 공개 파일은 원본 백업과 새 후보 검증이 끝난 후에만 교체하고, 새 MSI 해시에 대해 기존 배포 키로 descriptor를 다시 서명합니다. 공개 전에는 작은 MSI와 CAB가 모두 접근 가능한지 확인하고, 구형 도우미의 `--verify` 검사를 실행합니다. `--external-media`를 생략하면 내장 CAB의 압축만 바꾸는 모드를 사용할 수 있으나, 현재 1.6.1 전체 CAB는 크기 제한 때문에 이 모드에서 거부됩니다.

## 1.6.7 Windows x64

Blood 0.0.30, LLVM Clang 16 이상, lld-link, MSVC 및 Windows SDK가 필요합니다.

```powershell
$env:BLOOD_CPU = "x86-64"
Push-Location native/eyeperf
blood test --engine vm
blood lint
blood build eyeperf --emit cdylib -o eyeperf.dll
Pop-Location
```

Windows 빌드 명령에 `--eyeperf native/eyeperf/eyeperf.dll`을 추가합니다.
검증된 stage의 DLL이 외부 MSI에 포함될 로컬 CAB 헤더를 계산하므로 신뢰할 수 있는 빌드 출력만 사용합니다.
외부 MSI는 3 GiB 이상 여유 공간이 있는 기존 설치에서 런타임, 인식 엔진과 음원을 읽어 별도 파일로 재구성합니다.
전체 SHA-256이 일치할 때만 사용하며 파일이 없거나 손상되면 LZX21 전체 CAB를 내려받습니다.
릴리스 작업은 1.6.6 오프라인 설치에서 시작해 캐시 없이 1.6.7로 업그레이드하고 설치 파일 및 사용자 데이터와 일치 여부를 검사합니다.
