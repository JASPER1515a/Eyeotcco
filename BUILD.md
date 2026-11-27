# Windows x64 빌드

Python 3.12 x64, Java 17, ECJ 3.42.0과 설치된 이엇꼬의 기본 실행 파일이 필요합니다. 동일한 Java 실행 환경·런처·MabiIcco 기반 JAR를 쓰기 위해 기존 MSI의 설치 폴더를 지정합니다. 빌드 스크립트는 packaging/base-files.json에 적힌 파일의 SHA-256을 대조합니다. 이전 편집기 JAR, 개인 설정, 악보, 음원, 이전 소스 묶음은 빌드 입력에 포함되지 않습니다.

1. [ECJ 3.42.0](https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.42.0/ecj-3.42.0.jar)을 내려받습니다.
2. PowerShell에서 아래 명령을 실행합니다. java.exe가 PATH에 없으면 --java에 Java 17 실행 파일의 전체 경로를 지정하세요.

```powershell
py -3.12 packaging/build.py --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar
```

dist 폴더에 MSI가 생성됩니다. source 폴더는 수정된 전체 Java 소스입니다. original-source.zip은 코드 차이를 비교할 때 쓰는 MabiIcco 1.5.12 기반 소스입니다. 빌드는 원본과 달라진 Java 파일을 모두 새로 컴파일하며, 편집기 리소스와 함께 Eyeotcco.jar로 묶습니다.

## GitHub Releases 배포

VERSION을 높이고 RELEASE.md에 변경 사항과 원작자·문의처 고지를 적은 뒤 소스 변경을 커밋합니다. 배포자는 cryptography 패키지와 이 프로젝트의 기존 서명 개인키가 필요합니다. 다음 명령은 소스 태그와 동일한 버전의 MSI와 서명된 latest.txt를 만듭니다.

```powershell
py -3.12 -m pip install cryptography
py -3.12 packaging/build.py --base "$env:LOCALAPPDATA/Programs/Eyeotcco" --compiler C:/tools/ecj-3.42.0.jar --signing-key C:/private/eyeotcco-release.pem
$version = (Get-Content VERSION).Trim()
git push origin HEAD:main
git tag "v$version"
git push origin "v$version"
gh release create "v$version" "dist/Eyeotcco-$version-x64.msi" "dist/latest.txt" --repo JASPER1515a/Eyeotcco --verify-tag --latest --title "이엇꼬 Beta $version" --notes-file RELEASE.md
```

공개키는 packaging/Channel.cs에 있습니다. 서명 키는 배포자 PC에서만 사용합니다. MSI와 latest.txt가 같은 릴리스에 올라가야 클라이언트가 업데이트를 확인할 수 있습니다.
