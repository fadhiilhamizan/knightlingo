# Builds every file of a GitHub release into artifacts/release-<version>/:
#   Knightlingo-<version>-arm64-v8a.apk      signed Android app
#   Knightlingo-Extension-<version>.zip      Chrome / Chromium extension (load unpacked)
#   Knightlingo-Firefox-<version>.zip        Firefox add-on, unsigned: the file to upload to AMO
#   knightlingo-source-<version>.zip         source code AMO asks for (not for the GitHub release)
#   SHA256SUMS.txt                           checksums of the release files
# The keystore and its password file are yours: keep them outside the repository (or as the
# git-ignored *.jks / *.password files) and back them up, since every later update must be signed
# with the same key.
param(
    [Parameter(Mandatory = $true)]
    [string]$KeyStore,
    [Parameter(Mandatory = $true)]
    [string]$PasswordFile,
    [string]$KeyAlias = 'knightlingo'
)

$ErrorActionPreference = 'Stop'
$projectDir = Split-Path -Parent $PSScriptRoot
$keyStorePath = (Resolve-Path -LiteralPath $KeyStore).ProviderPath
$passwordPath = (Resolve-Path -LiteralPath $PasswordFile).ProviderPath
$sdkDir = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$buildTools = Join-Path $sdkDir 'build-tools\36.0.0'
$zipalign = Join-Path $buildTools 'zipalign.exe'
$apksigner = Join-Path $buildTools 'apksigner.bat'
$studioJava = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
if (Test-Path -LiteralPath (Join-Path $studioJava 'bin\java.exe')) {
    $env:JAVA_HOME = $studioJava
}
foreach ($tool in @($zipalign, $apksigner)) {
    if (-not (Test-Path -LiteralPath $tool)) { throw "Android Build Tools 36.0.0 not found: $tool" }
}

Push-Location -LiteralPath $projectDir
try {
    if (-not (Test-Path -LiteralPath 'local.properties')) {
        # No byte-order mark: Gradle would read the key as "\uFEFFsdk.dir" and miss it.
        [System.IO.File]::WriteAllText((Join-Path $projectDir 'local.properties'), ('sdk.dir=' + $sdkDir.Replace('\', '/').Replace(':', '\:') + "`n"), [System.Text.UTF8Encoding]::new($false))
    }
    & '.\gradlew.bat' :app:assembleRelease :app:lintRelease :app:testDebugUnitTest --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Release build failed with exit code $LASTEXITCODE" }

    $releaseDir = Join-Path $projectDir 'app\build\outputs\apk\release'
    $metadata = Get-Content -LiteralPath (Join-Path $releaseDir 'output-metadata.json') -Raw | ConvertFrom-Json
    if ($metadata.elements.Count -ne 1) { throw 'Expected one ARM64 release APK.' }
    $version = $metadata.elements[0].versionName
    $unsignedApk = Join-Path $releaseDir $metadata.elements[0].outputFile
    $outputDir = Join-Path $projectDir "artifacts\release-$version"
    New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
    $apkName = "Knightlingo-$version-arm64-v8a.apk"
    $signedApk = Join-Path $outputDir $apkName
    $alignedApk = Join-Path $releaseDir 'knightlingo-aligned-unsigned.apk'

    & $zipalign -f -P 16 4 $unsignedApk $alignedApk
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment failed.' }
    & $apksigner sign --ks $keyStorePath --ks-key-alias $KeyAlias --ks-pass "file:$passwordPath" --v4-signing-enabled false --out $signedApk $alignedApk
    if ($LASTEXITCODE -ne 0) { throw 'APK signing failed.' }
    & $zipalign -c -P 16 4 $signedApk
    if ($LASTEXITCODE -ne 0) { throw 'Signed APK alignment verification failed.' }
    & $apksigner verify --verbose --print-certs $signedApk
    if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }

    # Browser extension, same version as the app.
    $extensionDir = Join-Path $projectDir 'extension'
    $extensionVersion = (Get-Content -LiteralPath (Join-Path $extensionDir 'static\manifest.json') -Raw | ConvertFrom-Json).version
    if ($extensionVersion -ne $version) { throw "Version mismatch: app $version, extension $extensionVersion. Set both to the same version." }
    Push-Location -LiteralPath $extensionDir
    try {
        & npm ci --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw 'npm ci failed.' }
        & npm test
        if ($LASTEXITCODE -ne 0) { throw 'Extension tests failed.' }
        & npm run build
        if ($LASTEXITCODE -ne 0) { throw 'Extension build failed.' }
        $chromeZip = "Knightlingo-Extension-$version.zip"
        $firefoxZip = "Knightlingo-Firefox-$version.zip"
        # web-ext lowercases --filename, so build under a plain name and rename.
        & npx --yes web-ext@10 build -s dist -a $outputDir --filename 'chrome.zip' --overwrite-dest
        if ($LASTEXITCODE -ne 0) { throw 'Chrome package failed.' }
        Move-Item -LiteralPath (Join-Path $outputDir 'chrome.zip') -Destination (Join-Path $outputDir $chromeZip) -Force
        & npx --yes web-ext@10 lint -s dist-firefox
        if ($LASTEXITCODE -ne 0) { throw 'Firefox lint found errors.' }
        & npx --yes web-ext@10 build -s dist-firefox -a $outputDir --filename 'firefox.zip' --overwrite-dest
        if ($LASTEXITCODE -ne 0) { throw 'Firefox package failed.' }
        Move-Item -LiteralPath (Join-Path $outputDir 'firefox.zip') -Destination (Join-Path $outputDir $firefoxZip) -Force
        & python scripts/package_source.py
        if ($LASTEXITCODE -ne 0) { throw 'Source package failed.' }
        Copy-Item -LiteralPath (Join-Path $extensionDir "web-ext-artifacts\knightlingo-source-$version.zip") -Destination $outputDir -Force
    }
    finally { Pop-Location }

    $lines = foreach ($name in @($apkName, $chromeZip, $firefoxZip)) {
        $hash = (Get-FileHash -LiteralPath (Join-Path $outputDir $name) -Algorithm SHA256).Hash.ToLowerInvariant()
        "$hash  $name"
    }
    $checksumPath = Join-Path $outputDir 'SHA256SUMS.txt'
    [System.IO.File]::WriteAllText($checksumPath, (($lines -join "`n") + "`n"), [System.Text.UTF8Encoding]::new($false))
    Write-Output ''
    Write-Output "Release files in $outputDir"
    Get-ChildItem -LiteralPath $outputDir | ForEach-Object { Write-Output ('  {0,-45} {1,10:N0} bytes' -f $_.Name, $_.Length) }
}
finally { Pop-Location }
