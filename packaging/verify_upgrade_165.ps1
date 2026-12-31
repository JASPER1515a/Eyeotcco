# Exercise the original registered Windows updater on a disposable, GitHub-hosted runner.
# Public GitHub URLs only. No credentials, local descriptors, feed overrides, GUI automation
# or simulated confirmations. The original helper authenticates the public offer and MSI.
# Based on .github/workflows/upgrade-164.yml.
#requires -Version 7.2
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Set-StrictMode -Version Latest

if ($env:GITHUB_ACTIONS -cne 'true' -or $env:EYEOTCCO_RUNNER_KIND -cne 'github-hosted' -or
    $env:GITHUB_REPOSITORY -cne 'JASPER1515a/Eyeotcco' -or $env:GITHUB_REF -cne 'refs/heads/main' -or
    $env:RUNNER_OS -cne 'Windows' -or $env:RUNNER_ARCH -cne 'X64' -or !$env:RUNNER_TEMP) {
    throw 'This test only supports disposable GitHub-hosted Windows x64 runners on the official main branch.'
}

# The previous channel is an independent preflight, never a fallback if 1.6.5 is unavailable.
$target = $env:TARGET_VERSION
switch -Exact ($target) {
    '1.6.4' { $source = '1.6.3' }
    '1.6.5' { $source = '1.6.4' }
    default { throw 'Set TARGET_VERSION to 1.6.4 or 1.6.5.' }
}
$releases = @{
    '1.6.3' = @{
        Product = '{B4AEA54E-B1D7-5D1C-8C57-3542A499F897}'
        Feed = '9373ade1755b05ae48952cc0ce324eeefece65bae4084ddbc0ff6217c108bafc'
        Msi = '963729b8c10b2278655b11427605cffe6017f86281ded64cf1bf4f78b2486dc0'
        Cab = 'b46e67cd44518b77202538189058596be2752d5c8b9058b16389fae2501973d3'
        Jar = 'ed4fa8f731b8e84ab5bc6cf21805278b49a23481303073f34f1a92a01e65ee7d'
    }
    '1.6.4' = @{
        Product = '{556BB628-CD24-5193-A610-FFB535C716D6}'
        Feed = '31935d2df3d6d96802542d00ce872d5da28e3342e213d4431fb9f64d2cc91226'
        Msi = '13f1ffc71e198f1c82c24527937cdb453ec1782abeda5e8a16035b962cd492bb'
        Cab = 'e212014d763369942aaf73432dcaf8b7ca2f975f44c38e0e62b4228f41935ed9'
        Jar = 'ecb22fd497fba137c9470f82e3fb22462c0617636448a59a02b8fc967dd35107'
    }
    '1.6.5' = @{
        Product = '{433FF340-6250-58EB-8701-0345A2804065}'
        Feed = $null  # Authenticate signatures with the unmodified installed updater.
        Msi = '08c3b3d2edec30ff57fb3bb513b49b87e3302e5228ef85ecef0593e0172c4158'
        Cab = 'a37c09a25495b22f538814a002ab7a485348a6cf1b951e94c7ed893706da905a'
        Jar = '47fd8ababc62bdd3b83bb615c0d8d7b3f6f37d378872f29331ddbae65b7bf72b'
    }
}
$base = 'https://github.com/JASPER1515a/Eyeotcco/releases'
$work = Join-Path $env:RUNNER_TEMP "upgrade-$target"
$app = Join-Path $env:LOCALAPPDATA 'Programs/Eyeotcco'
$updater = Join-Path $app 'Eyeotcco.Update.exe'
$state = Join-Path $env:LOCALAPPDATA 'Eyeotcco'
$old = $releases[$source]
$new = $releases[$target]
$msiBytes = 2433024  # All three pinned public, small Windows installers.

function Get-Digest([string]$Path) {
    (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}
function Get-PublicFile([string]$Relative, [string]$Path, [long]$Limit) {
    curl.exe -q --proto '=https' --proto-redir '=https' -fsSL --retry 3 --max-time 90 --max-filesize $Limit -o $Path "$base/$Relative"
    if ($LASTEXITCODE -ne 0) { throw "Download failed for $Relative" }
}
function Get-TaggedFeed([string]$Version) {
    $path = Join-Path $work "$Version.txt"
    Get-PublicFile "download/v$Version/latest.txt" $path 4096
    $pin = $releases[$Version]
    $hash = Get-Digest $path
    if ($pin.Feed -and $hash -cne $pin.Feed) { throw "Tagged descriptor changed for $Version" }
    $body = "Eyeotcco/x64/stable/1`n$Version`n$msiBytes`n$($pin.Msi)`n"
    $raw = [Text.Encoding]::ASCII.GetString([IO.File]::ReadAllBytes($path))
    if (!$raw.StartsWith($body, [StringComparison]::Ordinal) -or
        $raw.Substring($body.Length) -cnotmatch '\A[A-Za-z0-9+/]{512}\n\z') {
        throw "Descriptor format, size or digest does not match $Version"
    }
    return $path
}
function Assert-Msi([string]$Path, [string]$Version) {
    $pin = $releases[$Version]
    if ((Get-Item -LiteralPath $Path).Length -ne $msiBytes -or (Get-Digest $Path) -cne $pin.Msi) {
        throw "Unexpected MSI size or SHA-256 for $Version"
    }
    $installer = New-Object -ComObject WindowsInstaller.Installer
    $db = $installer.OpenDatabase($Path, 0)
    $view = $db.OpenView('SELECT `Property`, `Value` FROM `Property`')
    $view.Execute()
    $rows = @{}
    while ($record = $view.Fetch()) {
        $rows[$record.StringData(1)] = $record.StringData(2)
        [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($record)
    }
    $view.Close()
    foreach ($item in $view, $db, $installer) { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($item) }
    if ($rows.UpgradeCode -ne '{38CF098F-1B91-48FD-B01D-3CD7303DF87F}' -or $rows.ProductVersion -cne $Version -or
        $rows.Manufacturer -cne 'Eyeotcco' -or $rows.ProductCode -ne $pin.Product) { throw "Unexpected MSI identity for $Version" }
}
Add-Type @'
using System.Runtime.InteropServices;
public static class EyeotccoProductState {
    [DllImport("msi.dll", CharSet=CharSet.Unicode)] public static extern int MsiQueryProductState(string product);
}
'@
function Install-VerifiedMsi([string]$Path, [string]$Version) {
    $pin = $releases[$Version]
    $cab = Join-Path (Split-Path -Parent $Path) ('eyeot' + $Version.Replace('.', '') + '.cab')
    if (Test-Path -LiteralPath $cab) { throw 'Expected a clean installer source without cached media' }
    $log = Join-Path $work "$Version-install.log"
    $arguments = '/i "' + $Path + '" /qn /norestart /L*v "' + $log + '" MSIRESTARTMANAGERCONTROL=DisableShutdown MSIDISABLERMRESTART=1'
    $setup = Start-Process -FilePath (Join-Path $env:SystemRoot 'System32/msiexec.exe') -ArgumentList $arguments -WindowStyle Hidden -Wait -PassThru
    if ($setup.ExitCode -notin 0, 3010) { throw "MSI $Version failed with code $($setup.ExitCode)" }
    if ((Get-Digest $cab) -cne $pin.Cab) { throw "The installer downloaded unexpected media for $Version" }
    $ver = (Get-Item -LiteralPath $updater).VersionInfo
    if ([EyeotccoProductState]::MsiQueryProductState($pin.Product) -ne 5 -or
        "$($ver.FileMajorPart).$($ver.FileMinorPart).$($ver.FileBuildPart)" -cne $Version -or
        (Get-Digest (Join-Path $app 'app/Eyeotcco.jar')) -cne $pin.Jar) {
        throw "Installed product, helper or editor mismatch for $Version"
    }
}
function Invoke-InstalledHelper([string]$Arguments) {
    $reply = Join-Path $work 'reply.txt'
    $err = Join-Path $work 'error.txt'
    $proc = Start-Process -FilePath $updater -ArgumentList $Arguments -WindowStyle Hidden -PassThru -Wait -RedirectStandardOutput $reply -RedirectStandardError $err
    if ($proc.ExitCode -ne 0) { throw "Installed helper failed with code $($proc.ExitCode) for $($Arguments.Split(' ')[0])" }
    return [IO.File]::ReadAllText($reply).TrimEnd([char[]]"`r`n")
}
function Assert-SignedMsi([string]$Descriptor, [string]$Path) {
    $null = Invoke-InstalledHelper ('--verify "' + $Descriptor + '" "' + $Path + '"')
}

# Refuse to touch any existing installation, preferences, work directory or update cache.
foreach ($path in $work, $app, $state) {
    if (Test-Path -LiteralPath $path) { throw 'Expected a clean ephemeral runner' }
}
foreach ($pin in $releases.Values) {
    if ([EyeotccoProductState]::MsiQueryProductState($pin.Product) -eq 5) { throw 'An Eyeotcco product is already installed' }
}
New-Item -ItemType Directory -Path $work | Out-Null
Write-Host "Verifying public Windows x64 update $source -> $target"
$oldFeed = Get-TaggedFeed $source
$newFeed = Get-TaggedFeed $target
$expected = Get-Digest $newFeed
$latest = Join-Path $work 'public-latest.txt'
$due = [DateTime]::UtcNow.AddMinutes(4)
do {
    Get-PublicFile 'latest/download/latest.txt' $latest 4096
    if ((Get-Digest $latest) -ceq $expected) { break }
    if ([DateTime]::UtcNow -ge $due) { throw "The public latest feed does not offer $target" }
    Start-Sleep -Seconds 5
} while ($true)

$sourceMsi = Join-Path $work 'source.msi'
Get-PublicFile "download/v$source/Eyeotcco-$source-x64.msi" $sourceMsi $msiBytes
Assert-Msi $sourceMsi $source
Install-VerifiedMsi $sourceMsi $source
$helperHash = Get-Digest $updater
Assert-SignedMsi $oldFeed $sourceMsi

# Disposable sentinel files only. The GUI and independent soundpack are not launched.
$data = Join-Path $app 'user-data'
$config = Join-Path $data '.mabiicco.config'
$score = Join-Path $data 'upgrade-sentinel.mmi'
$shared = Join-Path $state 'SoundPacks/Eopneunbyeol/Eopneunbyeol.dls'
foreach ($path in $config, $score, $shared) {
    if (Test-Path -LiteralPath $path) { throw 'Fixture destination already exists' }
    New-Item -Path (Split-Path -Parent $path) -ItemType Directory -Force | Out-Null
}
[IO.File]::WriteAllText($config, "ui.language=ko`napp.dls_file=@sorisomun-soundbank`nui.compact_track_panel=false`neyeotcco.soundbank.firstRunChoice.$source=true`nqa.upgrade.sentinel=$env:GITHUB_RUN_ID`n")
[IO.File]::WriteAllText($score, "[mml-score]`nversion=1`ntitle=Upgrade preservation fixture`n")
[IO.File]::WriteAllText($shared, "Independent soundpack fixture $env:GITHUB_RUN_ID")
$before = @{}
foreach ($path in $config, $score, $shared) { $before[$path] = Get-Digest $path }

# Both shipping helpers require a live editor and explicit consent for --apply.
# Exercise their exact public check/prepare/verify path and install the resulting MSI in CI.
$reply = Invoke-InstalledHelper '--check'
if ($reply -cne "EYEOTCCO_UPDATE_V1`tAVAILABLE`t$target") { throw "The installed $source helper did not offer $target" }
$reply = Invoke-InstalledHelper "--prepare $target"
$pattern = '\AEYEOTCCO_UPDATE_V1\tPREPARED\t' + [regex]::Escape($target) + '\t([a-f0-9]{32})\z'
if ($reply -cnotmatch $pattern) { throw 'Unexpected preparation response' }
$job = Join-Path $state "Updates/confirmed-$target-$($Matches[1])"
$prepared = Join-Path $job 'package.msi'
$manifest = Join-Path $job 'manifest.txt'
if ((Get-Digest $manifest) -cne $expected) { throw 'Prepared feed differs from both public URLs' }
Assert-Msi $prepared $target
Assert-SignedMsi $manifest $prepared
if ((Get-Digest $updater) -cne $helperHash) { throw 'Source helper changed before installation' }
Install-VerifiedMsi $prepared $target
if ([EyeotccoProductState]::MsiQueryProductState($old.Product) -eq 5) { throw 'Old product still installed' }
foreach ($path in $before.Keys) {
    if ((Get-Digest $path) -cne $before[$path]) { throw 'A user-data fixture changed' }
}

$index = @(Get-ChildItem -LiteralPath $app -File -Filter '*.json')
if ($index.Count -ne 1) { throw 'Missing or ambiguous installed payload manifest' }
$payload = Get-Content -LiteralPath $index[0].FullName -Encoding utf8 -Raw | ConvertFrom-Json
if ($payload.product -cne 'Eyeotcco' -or $payload.version -cne "Beta-$target" -or
    $payload.overlaySHA256 -cne $new.Jar -or $payload.files.Count -lt 9000) { throw 'Incorrect installed payload manifest' }
$rootPrefix = [IO.Path]::GetFullPath($app).TrimEnd('\') + '\'
$paths = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
foreach ($entry in $payload.files) {
    if ([IO.Path]::IsPathRooted($entry.path)) { throw 'Absolute path in payload' }
    $file = [IO.Path]::GetFullPath((Join-Path $app $entry.path))
    if (!$file.StartsWith($rootPrefix, [StringComparison]::OrdinalIgnoreCase) -or !$paths.Add($file) -or
        !(Test-Path -LiteralPath $file -PathType Leaf) -or (Get-Item -LiteralPath $file).Length -ne $entry.bytes -or
        (Get-Digest $file) -cne $entry.sha256) { throw "Installed payload mismatch for $($entry.path)" }
}
$banks = @(Get-Content -LiteralPath (Join-Path $env:GITHUB_WORKSPACE 'packaging/soundbanks.json') -Encoding utf8 -Raw | ConvertFrom-Json)
$installedBanks = @(Get-ChildItem -LiteralPath (Join-Path $app 'soundpack') -Filter '*.dls' -Recurse -File)
if ($banks.Count -ne 6 -or $installedBanks.Count -ne 6) { throw 'Incorrect installed soundbank set' }
foreach ($bank in $banks) {
    $file = Join-Path $app "soundpack/$($bank.path)"
    if (!$paths.Contains([IO.Path]::GetFullPath($file)) -or (Get-Item -LiteralPath $file).Length -ne $bank.bytes -or
        (Get-Digest $file) -cne $bank.sha256) { throw "Installed soundbank mismatch for $($bank.path)" }
}
# Verify the upgraded helper can authenticate the same public release and sees no further update.
Assert-SignedMsi $manifest $prepared
if ((Invoke-InstalledHelper '--check') -cne "EYEOTCCO_UPDATE_V1`tCURRENT") { throw 'Upgraded helper did not report CURRENT' }
Get-PublicFile 'latest/download/latest.txt' $latest 4096
if ((Get-Digest $latest) -cne $expected) { throw 'The public channel moved during verification' }
$summary = "Windows x64 $source -> $target passed. Original helper reported AVAILABLE, prepared and authenticated the public MSI. CI installed it with its downloaded CAB. Checked $($paths.Count) files, 6 soundbanks, preserved settings, score and standalone soundpack, and confirmed CURRENT."
Write-Host $summary
Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY -Value $summary -Encoding utf8
