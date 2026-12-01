# Windows x64 빌드

Python 3.12 x64, Java 17, ECJ 3.42.0과 설치된 이엇꼬의 기본 실행 파일이 필요합니다. 동일한 Java 실행 환경·런처·MabiIcco 기반 JAR를 쓰기 위해 기존 MSI의 설치 폴더를 지정합니다. 빌드 스크립트는 packaging/base-files.json에 적힌 파일의 SHA-256을 대조합니다. 이전 편집기 JAR, 개인 설정, 악보, 음원, 이전 소스 묶음은 빌드 입력에 포함되지 않습니다.

1. [ECJ 3.42.0](https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.42.0/ecj-3.42.0.jar)을 내려받습니다.
2. PowerShell에서 아래 명령을 실행합니다. java.exe가 PATH에 없으면 --java에 Java 17 실행 파일의 전체 경로를 지정하세요.

```powershell
py -3.12 packaging/build.py --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar
```

dist 폴더에 MSI가 생성됩니다. source 폴더는 수정된 전체 Java 소스입니다. original-source.zip은 코드 차이를 비교할 때 쓰는 MabiIcco 1.5.12 기반 소스입니다. 빌드는 원본과 달라진 Java 파일을 모두 새로 컴파일하며, 편집기 리소스와 함께 Eyeotcco.jar로 묶습니다.

### Windows 1.5.2 배포 파일 구성 재현

1.5.2 배포 MSI에는 macOS판과 동일한 편집기 JAR, Windows용 업데이트 프로그램, `soundpack/Eopneunbyeol.dls`와 예제 악보가 들어 있습니다. Windows 런처의 `eyeotcco.bundledSoundbank` 속성이 설치 폴더의 음원을 가리킵니다. 빌드 과정에서 악기 15종과 슬러 녹음 192방향을 확인합니다.

배포 때는 Windows 1.5.2 런타임과 업데이트 프로그램에 최종 macOS 패키지의 편집기 JAR를 조합했습니다. 위 명령은 Java와 C# 소스부터 빌드합니다. 배포 파일의 내용과 바이트 단위로 비교하려면 검증된 1.5.2 MSI 전체를 추출한 설치 폴더를 아래처럼 지정합니다.

```powershell
py -3.12 packaging/build.py --base C:/build/Eyeotcco-base --release-components C:/build/Eyeotcco-1.5.2-extracted --output C:/build/reassembled
```

빌드는 `app/Eyeotcco.jar`와 `Eyeotcco.Update.exe`의 공개판 SHA-256을 확인한 뒤 기본 런타임·음원·문서·설정을 더합니다. 텍스트는 원본 내용과 대조해 공개판의 줄바꿈을 재현합니다. 새 MSI에는 빌드 시각과 패키지 식별자가 들어가므로 배포할 때 그 MSI로 `latest.txt`를 새로 서명해야 합니다.

## macOS 빌드

macOS 공용 ZIP은 Intel과 Apple Silicon에서 해당 Mac에 설치된 Java 17을 사용합니다. 다음 명령은 Windows 또는 macOS에서 실행할 수 있습니다. 기본 배포 파일의 app 폴더에 있는 원본 JAR와 라이선스는 빌드 중 SHA-256으로 검증합니다.

```sh
python3 packaging/build_macos.py --base /path/to/extracted/Eyeotcco --compiler /path/to/ecj-3.42.0.jar
```

Windows 설치본과 같은 편집기를 묶으려면 `--compiler` 대신 `--editor-jar /path/to/app/Eyeotcco.jar`를 지정하세요. Intel 또는 Apple Silicon Mac에서 Java 17 JDK 경로를 `--bundle-jdk`에 주면 해당 CPU용 런타임을 포함합니다. GitHub Actions의 **Build macOS apps**를 수동 실행하면 두 CPU에서 각각 빌드하고 합성 음원 출력을 검사합니다.

## GitHub Releases 배포

VERSION을 높이고 RELEASE.md에 변경 사항과 원작자·문의처 고지를 적은 뒤 소스 변경을 커밋합니다. 배포자는 cryptography 패키지와 이 프로젝트의 기존 서명 개인키가 필요합니다. 다음 명령은 소스 태그와 동일한 버전의 MSI와 서명된 latest.txt를 만듭니다.

```powershell
py -3.12 -m pip install cryptography
py -3.12 packaging/build.py --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar --signing-key C:/private/eyeotcco-release.pem
py -3.12 packaging/build_macos.py --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar
$version = (Get-Content VERSION).Trim()
git push origin HEAD:main
git tag "v$version"
git push origin "v$version"
gh release create "v$version" "dist/Eyeotcco-$version-x64.msi" "dist/Eyeotcco-$version-macOS.zip" "dist/latest.txt" --repo JASPER1515a/Eyeotcco --verify-tag --latest --title "이엇꼬 Beta $version" --notes-file RELEASE.md
```

공개키는 packaging/Channel.cs에 있습니다. 서명 키는 배포자 PC에서만 사용합니다. MSI와 latest.txt가 같은 릴리스에 올라가야 클라이언트가 업데이트를 확인할 수 있습니다.
