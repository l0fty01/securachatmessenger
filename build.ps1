#Requires -Version 7.4
param(
    [ValidateSet('arm64', 'x64')]
    [string[]]$Architecture = @('arm64'),
    [string]$JavaHome = (Join-Path $PSScriptRoot '..\tools\jdk-21.0.12.1+1'),
    [string]$Maven = (Join-Path $PSScriptRoot '..\tools\apache-maven-3.9.9\bin\mvn.cmd'),
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Invoke-Tool($Path, [string[]]$Arguments) {
    & $Path @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Path завершился с кодом $LASTEXITCODE" }
}

function Get-BundleSigner($Build, [bool]$UseCacheOnly) {
    $root = Join-Path $Build 'signing'
    $distribution = 'apple-codesign-0.29.0-x86_64-pc-windows-msvc'
    $zip = Join-Path $root "$distribution.zip"
    $sha256 = '54bb500e2da7a8de02fcae0f331d1cac6e6d7173b4281042ff9c528ba3159aaa'
    if (!(Test-Path -LiteralPath $zip)) {
        if ($UseCacheOnly) { throw 'В кэше отсутствует архив rcodesign.' }
        $null = New-Item -ItemType Directory -Force -Path $root
        $url = "https://github.com/indygreg/apple-platform-rs/releases/download/apple-codesign/0.29.0/$distribution.zip"
        Invoke-Tool curl.exe @('-fsSL', '--retry', '2', '--output', "$zip.part", $url)
        Move-Item -LiteralPath "$zip.part" -Destination $zip
    }
    if ((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash -ne $sha256) {
        throw 'Не совпала контрольная сумма архива rcodesign.'
    }
    Expand-Archive -LiteralPath $zip -DestinationPath $root -Force
    return Join-Path $root "$distribution/rcodesign.exe"
}

function Get-BigEndianBytes([int]$Number) {
    $bytes = [BitConverter]::GetBytes($Number)
    if ([BitConverter]::IsLittleEndian) { [Array]::Reverse($bytes) }
    return ,$bytes
}

function Write-AppIcon($Source, $Destination) {
    Add-Type -AssemblyName System.Drawing.Common
    $image = [Drawing.Image]::FromFile($Source)
    $chunks = [IO.MemoryStream]::new()
    try {
        foreach ($size in @(16, 32, 64, 128, 256, 512, 1024)) {
            $bitmap = [Drawing.Bitmap]::new($size, $size)
            $graphics = [Drawing.Graphics]::FromImage($bitmap)
            $png = [IO.MemoryStream]::new()
            try {
                $graphics.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
                $graphics.DrawImage($image, 0, 0, $size, $size)
                $bitmap.Save($png, [Drawing.Imaging.ImageFormat]::Png)
                $type = @{16='icp4'; 32='icp5'; 64='icp6'; 128='ic07'; 256='ic08'; 512='ic09'; 1024='ic10'}[$size]
                $chunks.Write([Text.Encoding]::ASCII.GetBytes($type), 0, 4)
                $chunks.Write((Get-BigEndianBytes (8 + $png.Length)), 0, 4)
                $png.Position = 0
                $png.CopyTo($chunks)
            } finally {
                $png.Dispose()
                $graphics.Dispose()
                $bitmap.Dispose()
            }
        }
        $icon = [IO.File]::Create($Destination)
        try {
            $icon.Write([Text.Encoding]::ASCII.GetBytes('icns'), 0, 4)
            $icon.Write((Get-BigEndianBytes (8 + $chunks.Length)), 0, 4)
            $chunks.Position = 0
            $chunks.CopyTo($icon)
        } finally { $icon.Dispose() }
    } finally {
        $chunks.Dispose()
        $image.Dispose()
    }
}

function Write-AppZip($App, $Zip, $Tar) {
    # Windows does not store POSIX executable bits. Set them in tar before writing the ZIP.
    $writer = [System.Formats.Tar.TarWriter]::new(
        [IO.File]::Create($Tar), [System.Formats.Tar.TarEntryFormat]::Ustar, $false)
    try {
        foreach ($file in Get-ChildItem -LiteralPath $App -Recurse -File) {
            $relative = [IO.Path]::GetRelativePath($App, $file.FullName).Replace('\', '/')
            $entry = [System.Formats.Tar.UstarTarEntry]::new(
                [System.Formats.Tar.TarEntryType]::RegularFile, "SecuraChat.app/$relative")
            $executable = $relative -eq 'Contents/MacOS/SecuraChat' -or
                $relative.StartsWith('Contents/runtime/Contents/Home/bin/') -or
                $relative -eq 'Contents/runtime/Contents/Home/lib/jspawnhelper' -or $relative.EndsWith('.dylib')
            $entry.Mode = if ($executable) { [IO.UnixFileMode]0x1ed } else { [IO.UnixFileMode]0x1a4 }
            $stream = [IO.File]::OpenRead($file.FullName)
            try {
                $entry.DataStream = $stream
                $writer.WriteEntry($entry)
            } finally { $stream.Dispose() }
        }
    } finally { $writer.Dispose() }
    Invoke-Tool tar.exe @('-a', '-cf', $Zip, "@$Tar")
}

$build = Join-Path $PSScriptRoot 'build'
$dist = Join-Path $PSScriptRoot 'dist'
$null = New-Item -ItemType Directory -Force -Path $build, $dist
$version = [regex]::Match((Get-Content -Raw -LiteralPath "$PSScriptRoot/src/main/java/com/securachat/App.java"),
    'VERSION = "([0-9.]+)"').Groups[1].Value
if (!$version) { throw 'Не удалось прочитать версию SecuraChat.' }

$jdk = 'jdk-21.0.12.1+1'
$jdkBase = 'https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.12.1%2B1'
$targets = @{
    arm64 = @{javafx='mac-aarch64'; jdk='aarch64'; sha256='3623232f33a9c3baadf304480b2535f9a3cba8a58d42ecbb438ba267315d9998'}
    x64 = @{javafx='mac'; jdk='x64'; sha256='44db0f08196daf19a47f90d13388b0c943b67663cb537f998fe29e836fa842ce'}
}
$modules = @('java.desktop', 'java.naming', 'java.net.http', 'java.logging', 'java.management',
    'java.security.sasl', 'java.sql', 'jdk.jfr', 'jdk.unsupported', 'jdk.crypto.ec',
    'jdk.crypto.cryptoki', 'jdk.charsets') -join ','
$savedJavaHome = $env:JAVA_HOME
$savedMavenHome = $env:MAVEN_USER_HOME
$savedMavenBase = $env:MAVEN_BASEDIR
$savedSkipRc = $env:MAVEN_SKIP_RC
$env:JAVA_HOME = (Resolve-Path -LiteralPath $JavaHome).Path
$env:MAVEN_USER_HOME = $build
$env:MAVEN_BASEDIR = $PSScriptRoot
$env:MAVEN_SKIP_RC = 'true'

try {
    foreach ($arch in $Architecture) {
        $target = $targets[$arch]
        $archive = "OpenJDK21U-jdk_$($target.jdk)_mac_hotspot_21.0.12.1_1.tar.gz"
        $archivePath = Join-Path $build $archive
        if (!(Test-Path -LiteralPath $archivePath)) {
            if ($Offline) { throw "В кэше отсутствует $archive" }
            Invoke-Tool curl.exe @('-fsSL', '--retry', '2', '--output', "$archivePath.part", "$jdkBase/$archive")
            Move-Item -LiteralPath "$archivePath.part" -Destination $archivePath
        }
        if ((Get-FileHash -LiteralPath $archivePath -Algorithm SHA256).Hash -ne $target.sha256) {
            throw "Не совпала контрольная сумма $archive"
        }

        $mavenArgs = @('-B', '-ntp', '-f', "$PSScriptRoot/pom.xml", "-Dmaven.repo.local=$build/maven",
            "-Djavafx.platform=$($target.javafx)", 'clean', 'package')
        if ($Offline) { $mavenArgs = @('-o') + $mavenArgs }
        Invoke-Tool $Maven $mavenArgs

        $stage = Join-Path $build "$arch-$([Guid]::NewGuid().ToString('N'))"
        $app = Join-Path $stage 'SecuraChat.app'
        $contents = Join-Path $app 'Contents'
        $runtime = Join-Path $contents 'runtime/Contents'
        $null = New-Item -ItemType Directory -Force -Path "$contents/MacOS", "$contents/Resources", "$contents/app", "$runtime/MacOS"

        Invoke-Tool tar.exe @('-xf', $archivePath, '-C', $stage, "$jdk/Contents/Home/jmods/", "$jdk/Contents/Info.plist")
        $jmods = Join-Path $stage "$jdk/Contents/Home/jmods"
        Invoke-Tool "$env:JAVA_HOME/bin/jmod.exe" @('extract', '--dir', "$stage/jpackage", "$jmods/jdk.jpackage.jmod")
        $launcher = "$stage/jpackage/classes/jdk/jpackage/internal/resources/jpackageapplauncher"
        Copy-Item -LiteralPath $launcher -Destination "$contents/MacOS/SecuraChat"
        Copy-Item -LiteralPath "$stage/jpackage/legal" -Destination "$contents/Resources/launcher-legal" -Recurse

        Invoke-Tool "$env:JAVA_HOME/bin/jlink.exe" @('--module-path', $jmods, '--add-modules', $modules,
            '--strip-java-debug-attributes', '--no-header-files', '--no-man-pages', '--output', "$runtime/Home")
        Copy-Item -LiteralPath "$stage/$jdk/Contents/Info.plist" -Destination "$runtime/Info.plist"
        Copy-Item -LiteralPath "$runtime/Home/lib/libjli.dylib" -Destination "$runtime/MacOS/libjli.dylib"
        Copy-Item -LiteralPath "$PSScriptRoot/target/securachat.jar" -Destination "$contents/app/SecuraChat.jar"
        Write-AppIcon "$PSScriptRoot/src/main/resources/logo.png" "$contents/Resources/SecuraChat.icns"

        @"
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleExecutable</key><string>SecuraChat</string>
    <key>CFBundleIdentifier</key><string>com.securachat.desktop</string>
    <key>CFBundleName</key><string>SecuraChat</string>
    <key>CFBundlePackageType</key><string>APPL</string>
    <key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
    <key>CFBundleIconFile</key><string>SecuraChat.icns</string>
    <key>CFBundleShortVersionString</key><string>$version</string>
    <key>CFBundleVersion</key><string>$version</string>
    <key>LSMinimumSystemVersion</key><string>11.0</string>
    <key>NSHighResolutionCapable</key><true/>
</dict>
</plist>
"@ | Set-Content -LiteralPath "$contents/Info.plist" -Encoding utf8 -NoNewline
        'APPL????' | Set-Content -LiteralPath "$contents/PkgInfo" -Encoding ascii -NoNewline
        @'
[Application]
app.classpath=$APPDIR/SecuraChat.jar
app.mainclass=com.securachat.Launcher

[JavaOptions]
'@ | Set-Content -LiteralPath "$contents/app/SecuraChat.cfg" -Encoding utf8

        $filename = "SecuraChat-$version-macos-$arch.zip"
        if ($arch -eq 'arm64') {
            $signer = Get-BundleSigner $build $Offline.IsPresent
            Invoke-Tool $signer @('sign', '--config-file', '/dev/null', $app)
            if (!(Test-Path -LiteralPath "$contents/_CodeSignature/CodeResources" -PathType Leaf)) {
                throw 'Подпись пакета SecuraChat не создана.'
            }
            $filename = "SecuraChat-$version-macos-arm64-fixed.zip"
        }
        $zip = Join-Path $stage $filename
        Write-AppZip $app $zip "$stage/SecuraChat.tar"
        Move-Item -LiteralPath $zip -Destination "$dist/$filename" -Force
        Write-Host "Готово: $dist/$filename"

        $resolvedStage = (Resolve-Path -LiteralPath $stage).Path
        $resolvedBuild = (Resolve-Path -LiteralPath $build).Path.TrimEnd('\') + '\'
        if (!$resolvedStage.StartsWith($resolvedBuild, [StringComparison]::OrdinalIgnoreCase)) {
            throw "Каталог сборки вне macport/build: $resolvedStage"
        }
        Remove-Item -LiteralPath $resolvedStage -Recurse -Force
    }
} finally {
    $env:JAVA_HOME = $savedJavaHome
    $env:MAVEN_USER_HOME = $savedMavenHome
    $env:MAVEN_BASEDIR = $savedMavenBase
    $env:MAVEN_SKIP_RC = $savedSkipRc
}
