#requires -Version 5.1
# Local 1.6.5 launcher. The browser signs locally. Only verified public signatures go to GitHub.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$signer = Join-Path $PSScriptRoot 'Eyeotcco-1.6.5-Authorize.html'
$signerHash = '83842ea43ea7b1c51980e05f4efea6d94f538e39885d94c1a23602ea4b8b82bc'
$publicXml = '<RSAKeyValue><Modulus>vnedSX9RDzGGBKIaeDQ0UisIZ6zseTcX8OWPrW/bq/7X1CECunYk3HIlD7YKtwRulMKu2eLCS+UCOSFM51Qw5B8K9bOIzjGUDsvxRCQoWL6cx5L9wGVKn+1hRSUYRDR7R8IBrErB8lz0ndWNlEAjMea8tYLA9b0oteugiHook3zgJJTxcTIC86HyQUlxTe2k4HlcCXmRR7XRk6xLrN1Lv/U9bW6EXCBzRl8vHrWv4yRnakUwtiZvT7AljOK2s4PT22FzhrCewMGksYqYe/z+uBy8aSzqRM29PA3aPH6lHD5tVKGxW8lWVvUQ+RKluIbSOS3wLSwqJZmw8H7R+tYXZDedZsXtl/+LvDuHp3qaWIJTZNRtZhsWUaczNVlOwrdph6J1rvJcfdpdihXmM3wKcCGmDkOrmvYDUwioNzXCg/LCv094WWAP1tluoQSOMCHRg+IMaXqV0P1FLikaaeVqCUL9DQjtGvnPxnzadBiyuR3oyw8zm+mL6WAb+oRwDEOx</Modulus><Exponent>AQAB</Exponent></RSAKeyValue>'
$targets = @(
    @{ Field = 'win'; Name = 'latest.txt'; Channel = 'x64'; Size = '2433024'; Hash = '08c3b3d2edec30ff57fb3bb513b49b87e3302e5228ef85ecef0593e0172c4158' }
    @{ Field = 'arm'; Name = 'latest-macos-arm64.txt'; Channel = 'macos/arm64'; Size = '336641730'; Hash = '206f3b8402fa71668c86582596e25780e45ab83f6e132076098739a03e295486' }
    @{ Field = 'intel'; Name = 'latest-macos-x86_64.txt'; Channel = 'macos/x86_64'; Size = '341144697'; Hash = '0e193d3a7b510a9cdb09b189375be49919e67975ce908421fc678fadf2f5cce0' }
)

function Get-SignedPayload([string] $Path, [System.Security.Cryptography.RSA] $Verifier) {
    # This signer generates exactly three uncompressed ASCII entries with no other data.
    $item = [IO.FileInfo]::new($Path)
    if (($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -or $item.Length -ne 2223) { return }
    $stream = [IO.File]::Open($Path, 'Open', 'Read', 'Read')
    try {
        if ($stream.Length -ne 2223) { return }
        $archive = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Read, $true)
        try {
            if ($archive.Entries.Count -ne $targets.Count) { return }
            $result = [ordered]@{}
            for ($i = 0; $i -lt $targets.Count; $i++) {
                $t = $targets[$i]
                $entry = $archive.Entries[$i]
                $body = "Eyeotcco/$($t.Channel)/stable/1`n1.6.5`n$($t.Size)`n$($t.Hash)`n"
                $size = $body.Length + 513
                if (!$entry.FullName.Equals($t.Name, [StringComparison]::Ordinal) -or
                    $entry.Length -ne $size -or $entry.CompressedLength -ne $size) { return }
                $reader = [IO.BinaryReader]::new($entry.Open())
                try { $raw = $reader.ReadBytes($size + 1) } finally { $reader.Dispose() }
                if ($raw.Length -ne $size) { return }
                $text = [Text.Encoding]::ASCII.GetString($raw)
                if (!$text.StartsWith($body, [StringComparison]::Ordinal) -or $raw[-1] -ne 10) { return }
                $sig = $text.Substring($body.Length, 512)
                if ($sig -cnotmatch '\A[A-Za-z0-9+/]{512}\z') { return }
                $valid = $Verifier.VerifyData([Text.Encoding]::ASCII.GetBytes($body),
                    [Convert]::FromBase64String($sig), [Security.Cryptography.HashAlgorithmName]::SHA256,
                    [Security.Cryptography.RSASignaturePadding]::Pkcs1)
                if (!$valid) { return }
                $result[$t.Field] = $sig
            }
            return $result
        } finally { $archive.Dispose() }
    } finally { $stream.Dispose() }
}

function Get-DownloadsFolder {
    $folder = [Microsoft.Win32.Registry]::GetValue(
        'HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Explorer\User Shell Folders',
        '{374DE290-123F-4565-9164-39C4925E467B}', $null)
    if (!$folder) { $folder = Join-Path ([Environment]::GetFolderPath('UserProfile')) 'Downloads' }
    $folder = [Environment]::ExpandEnvironmentVariables($folder)
    if ($folder -notmatch '^[A-Za-z]:\\' -or [IO.DriveInfo]::new($folder.Substring(0,3)).DriveType -ne 'Fixed') { return }
    if ([IO.Directory]::Exists($folder) -and !([IO.File]::GetAttributes($folder) -band [IO.FileAttributes]::ReparsePoint)) {
        return $folder
    }
}

function Wait-SignedPayload([string] $Folder, [System.Security.Cryptography.RSA] $Verifier) {
    $seen = @{}
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $opened = $false
    while ($clock.Elapsed.TotalMinutes -lt 15) {
        foreach ($path in [IO.Directory]::EnumerateFiles($Folder, 'Signed-1.6.5*.zip', 'TopDirectoryOnly')) {
            $name = [IO.Path]::GetFileName($path)
            if ($name -cnotmatch '\ASigned-1\.6\.5(?: ?\([0-9]+\)|-[0-9]+)?\.zip\z') { continue }
            try {
                $meta = [IO.FileInfo]::new($path)
                if ($meta.Length -ne 2223 -or ($meta.Attributes -band [IO.FileAttributes]::ReparsePoint)) { continue }
                $stamp = $meta.LastWriteTimeUtc.Ticks
                if ($seen[$name] -eq $stamp) { continue }
                $verified = Get-SignedPayload $path $Verifier
                if ($verified) { return @{ File = $name; Signatures = $verified } }
                $seen[$name] = $stamp
            } catch [IO.IOException] {
                # An incomplete or locked download can be retried on the next poll.
                continue
            } catch {
                # Ignore unreadable and malformed files without displaying their contents.
                continue
            }
        }
        if (!$opened) {
            Write-Host '브라우저에서 서명해 주세요. 다운로드 폴더에 ZIP이 저장되면 자동으로 검증합니다.'
            Write-Host '이 창을 열어 두세요. 최대 15분 동안 기다립니다.'
            Start-Process -FilePath $signer
            $opened = $true
        }
        Start-Sleep -Seconds 2
    }
}

function Send-VerifiedSignatures($Signatures) {
    # Trust only the system-wide install path. No PATH lookup, login flow or credential query.
    $bin = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'GitHub CLI'
    $gh = Join-Path $bin 'gh.exe'
    if (![IO.File]::Exists($gh) -or ([IO.File]::GetAttributes($gh) -band [IO.FileAttributes]::ReparsePoint) -or
        ([IO.File]::GetAttributes($bin) -band [IO.FileAttributes]::ReparsePoint)) { return $false }
    $json = [ordered]@{ win = $Signatures.win; arm = $Signatures.arm; intel = $Signatures.intel } | ConvertTo-Json -Compress
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = $gh
    $info.WorkingDirectory = $bin
    $info.Arguments = 'workflow run promote-165.yml --ref main --repo github.com/JASPER1515a/Eyeotcco --json'
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.EnvironmentVariables['GH_PROMPT_DISABLED'] = '1'
    $info.EnvironmentVariables['GH_NO_UPDATE_NOTIFIER'] = '1'
    $info.EnvironmentVariables['GH_NO_EXTENSION_UPDATE_NOTIFIER'] = '1'
    $child = [Diagnostics.Process]::Start($info)
    try {
        $stdout = $child.StandardOutput.ReadToEndAsync()
        $stderr = $child.StandardError.ReadToEndAsync()
        $bytes = [Text.Encoding]::ASCII.GetBytes($json)
        $inputStream = $child.StandardInput.BaseStream
        $inputStream.Write($bytes, 0, $bytes.Length)
        $inputStream.Close()
        $child.WaitForExit()
        return ($child.ExitCode -eq 0)
    } finally { $child.Dispose() }
}

if ($MyInvocation.InvocationName -eq '.') { return }
if ((Get-FileHash -LiteralPath $signer -Algorithm SHA256).Hash -ne $signerHash) {
    Write-Host '서명 도구의 원본 확인에 실패해 중단했습니다.'
    exit 0
}
Write-Host '이엇꼬 1.6.5 자동 업데이트 배포 요청'
Write-Host '서명 3개가 확인되면 로그인된 GitHub CLI를 통해 공식 저장소에 배포를 요청합니다.'
Add-Type -AssemblyName System.IO.Compression
$downloads = Get-DownloadsFolder
if (!$downloads) {
    Start-Process -FilePath $signer
    Write-Host '로컬 다운로드 폴더를 확인할 수 없습니다. 서명 후 Signed-1.6.5.zip만 대화에 첨부해 주세요.'
    exit 0
}
$rsa = [Security.Cryptography.RSA]::Create()
try {
    $rsa.FromXmlString($publicXml)
    $approved = Wait-SignedPayload $downloads $rsa
} finally { $rsa.Dispose() }
if (!$approved) {
    Write-Host '유효한 서명 ZIP을 찾지 못했습니다. 다운로드한 Signed-1.6.5.zip만 대화에 첨부해 주세요.'
    exit 0
}
Write-Host "Windows와 Mac 서명 3개를 검증했습니다. $($approved.File)"
try { $sent = Send-VerifiedSignatures $approved.Signatures } catch { $sent = $false }
if ($sent) {
    Write-Host 'GitHub에서 배포 요청을 접수했습니다. ZIP을 따로 첨부할 필요가 없습니다.'
    Write-Host '진행 상황은 아래 주소에서 확인할 수 있습니다.'
    Write-Host 'https://github.com/JASPER1515a/Eyeotcco/actions/workflows/promote-165.yml'
} else {
    Write-Host 'GitHub CLI로 배포 요청을 확인하지 못했습니다. 다운로드 폴더의 아래 ZIP만 대화에 첨부해 주세요.'
    Write-Host $approved.File
}
exit 0
