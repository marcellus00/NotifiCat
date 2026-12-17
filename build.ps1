param(
    [string]$AndroidJar = '.toolchain/platform/android-11/android.jar',
    [string]$BuildTools = '.toolchain/build-tools/android-14'
)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$AndroidJar = (Resolve-Path $AndroidJar).Path
$BuildTools = (Resolve-Path $BuildTools).Path

function Invoke-Checked([string]$Program, [string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program exited with code $LASTEXITCODE" }
}

New-Item -ItemType Directory -Force build, .toolchain | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem
$jars = foreach ($module in 'api', 'provider', 'aidl', 'shared') {
    $archive = Join-Path $PSScriptRoot ".toolchain/$module.aar"
    if (!(Test-Path $archive)) {
        Invoke-Checked curl.exe @('-fLsS', '--retry', '2',
            "https://repo.maven.apache.org/maven2/dev/rikka/shizuku/$module/13.1.5/$module-13.1.5.aar",
            '-o', $archive)
    }
    $destination = Join-Path $PSScriptRoot "build/$module.jar"
    $zip = [IO.Compression.ZipFile]::OpenRead($archive)
    try { [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry('classes.jar'), $destination, $true) }
    finally { $zip.Dispose() }
    $destination
}

New-Item -ItemType Directory -Force build/classes, build/generated | Out-Null
Get-ChildItem build/classes, build/generated -Recurse -File -Include '*.class', 'R.java' |
    ForEach-Object { Remove-Item -LiteralPath $_.FullName }
Invoke-Checked "$BuildTools/aapt2.exe" @('compile', '--dir', 'res', '-o', 'build/resources.zip')
Invoke-Checked "$BuildTools/aapt2.exe" @('link', '-I', $AndroidJar, '--manifest',
    'AndroidManifest.xml', '--java', 'build/generated', '-o', 'build/unsigned.apk', 'build/resources.zip')
$sources = @(Get-ChildItem src, build/generated -Recurse -File -Filter '*.java' | ForEach-Object FullName)
Invoke-Checked javac (@('--release', '8', '-encoding', 'UTF-8', '-cp',
    ((@($AndroidJar) + $jars) -join ';'), '-d', 'build/classes') + $sources)
Invoke-Checked jar @('cf', 'build/app.jar', '-C', 'build/classes', '.')
Invoke-Checked "$BuildTools/d8.bat" (@('--min-api', '30', '--lib', $AndroidJar,
    '--output', 'build/dex.zip', 'build/app.jar') + $jars)
$zip = [IO.Compression.ZipFile]::OpenRead((Join-Path $PSScriptRoot 'build/dex.zip'))
try {
    [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry('classes.dex'),
        (Join-Path $PSScriptRoot 'build/classes.dex'), $true)
} finally { $zip.Dispose() }

Push-Location build
try { Invoke-Checked jar @('uf', 'unsigned.apk', 'classes.dex') }
finally { Pop-Location }
Invoke-Checked "$BuildTools/zipalign.exe" @('-f', '4', 'build/unsigned.apk', 'build/aligned.apk')
if (!(Test-Path .toolchain/local-signing.jks)) {
    Invoke-Checked keytool @('-genkeypair', '-keystore', '.toolchain/local-signing.jks',
        '-alias', 'local', '-storepass', 'android', '-keypass', 'android',
        '-dname', 'CN=NotificationManager Local', '-keyalg', 'RSA', '-validity', '10000')
}
Invoke-Checked "$BuildTools/apksigner.bat" @('sign', '--ks', '.toolchain/local-signing.jks',
    '--ks-pass', 'pass:android', '--out', 'build/NotificationManager.apk', 'build/aligned.apk')
Invoke-Checked "$BuildTools/apksigner.bat" @('verify', 'build/NotificationManager.apk')
