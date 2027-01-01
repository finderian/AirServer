#requires -Version 7.2
<#
  Сборка AirServer TV на Windows x64, JDK 17+.
  Первый запуск: ./build-local.ps1 -PrepareTools
  Следующие сборки: ./build-local.ps1
  Отдельный ключ демоверсии находится в LocalAppData вне проекта.
#>
[CmdletBinding()]
param(
    [string] $JavaHome = $env:JAVA_HOME,
    [string] $ToolsDirectory = (Join-Path ([IO.Path]::GetTempPath()) 'AirServerTV-Tools-v1'),
    [string] $OutputPath = (Join-Path $PSScriptRoot '../release/AirServer-TV-Demo.apk'),
    [switch] $PrepareTools
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath "$PSScriptRoot/app/src/main/assets/ui.json" -PathType Leaf)) {
    throw 'В app/src/main/assets нет ui.json. Подготовьте экраны перед сборкой приложения.'
}
if (-not $JavaHome) {
    $runtime = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($runtime) {
        $JavaHome = Split-Path -Parent (Split-Path -Parent $runtime.Source)
    } else {
        $JavaHome = Get-ChildItem "$env:ProgramFiles/JetBrains/*/jbr" -Directory -ErrorAction SilentlyContinue |
            Where-Object { Test-Path -LiteralPath "$($_.FullName)/bin/javac.exe" } |
            Select-Object -First 1 -ExpandProperty FullName
    }
}
foreach ($binary in 'java', 'keytool', 'javac') {
    if (-not (Test-Path -LiteralPath "$JavaHome/bin/$binary.exe")) {
        throw "Укажите расположение JDK через -JavaHome. Отсутствует $binary.exe"
    }
}
$tools = [IO.Path]::GetFullPath($ToolsDirectory)
$out = [IO.Path]::GetFullPath($OutputPath)
$java = "$JavaHome/bin/java.exe"
$work = Join-Path ([IO.Path]::GetTempPath()) ('airtv-build-' + [guid]::NewGuid().ToString('N'))
[void][IO.Directory]::CreateDirectory($work)

function Invoke-AirBuildTool([string] $File, [string[]] $Arguments) {
    & $File @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Ошибка сборки. $File вернул код $LASTEXITCODE" }
}

# Загружаем только при -PrepareTools. Даже уже имеющиеся файлы сверяем до запуска.
function Get-AirTool([string] $File, [string] $Url, [string] $Hash) {
    $dest = Join-Path $tools $File
    if (-not (Test-Path -LiteralPath $dest)) {
        if (-not $PrepareTools) { throw "Нет $dest. Для получения инструментов добавьте -PrepareTools." }
        Write-Host "Получение $File"
        $temp = Join-Path $work ([IO.Path]::GetFileName($File))
        Invoke-AirBuildTool 'curl.exe' @('--fail','--silent','--show-error','--location','--proto','=https','--retry','2','--max-time','180','-o',$temp,$Url)
        if ($Url.EndsWith('?format=TEXT')) {
            [IO.File]::WriteAllBytes($temp,[Convert]::FromBase64String([IO.File]::ReadAllText($temp)))
        }
        if ((Get-FileHash -LiteralPath $temp).Hash -ne $Hash) { throw "Не совпала контрольная сумма $File" }
        [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($dest))
        [IO.File]::Copy($temp, $dest)
    }
    if ((Get-FileHash -LiteralPath $dest).Hash -ne $Hash) { throw "Изменился инструмент $File" }
}

$jb = 'https://repo.maven.apache.org/maven2/org/jetbrains'
$google = 'https://dl.google.com/dl/android/maven2/com/android/tools'
$aosp = 'https://android.googlesource.com/platform/prebuilts/sdk/+/3af7c93524be6f51e092b87b17f009f13ee98b43'
$k = '2.1.21'
$a = '8.11.2-12782657'
Get-AirTool kotlin/compiler.jar "$jb/kotlin/kotlin-compiler/$k/kotlin-compiler-$k.jar" B32DC66A870BBB682C712B062B7020C22CB8ED6C17412051602C114D5615A529
Get-AirTool kotlin/stdlib.jar "$jb/kotlin/kotlin-stdlib/$k/kotlin-stdlib-$k.jar" 263BDC679E1F62012DB7B091796279B6D71CF36F4797A98FF1ACE05835F201C8
Get-AirTool kotlin/script.jar "$jb/kotlin/kotlin-script-runtime/$k/kotlin-script-runtime-$k.jar" D8221F445854F30AC92C248D543609E0ECB5D85BB5BA34C043684B013CB5B897
Get-AirTool kotlin/reflect.jar "$jb/kotlin/kotlin-reflect/1.6.10/kotlin-reflect-1.6.10.jar" 3277AC102AE17AAD10A55ABEC75FF5696C8D109790396434B496E75087854203
Get-AirTool kotlin/trove.jar "$jb/intellij/deps/trove4j/1.0.20200330/trove4j-1.0.20200330.jar" C5FD725BFFAB51846BF3C77DB1383C60AAAEBFE1B7FE2F00D23FE1B7DF0A439D
Get-AirTool kotlin/annotations.jar "$jb/annotations/13.0/annotations-13.0.jar" ACE2A10DC8E2D5FD34925ECAC03E4988B2C0F851650C94B8CEF49BA1BD111478
Get-AirTool kotlin/coroutines.jar "$jb/kotlinx/kotlinx-coroutines-core-jvm/1.8.0/kotlinx-coroutines-core-jvm-1.8.0.jar" 9860906A1937490BF5F3B06D2F0E10EF451E65B95B269F22DAF68A3D1F5065C5
Get-AirTool d8.jar "$google/r8/8.9.27/r8-8.9.27.jar" F28500D32186CEBD72FF3C085AB52902EBC2F96C84532E3A586058A6EEAAC2FF
Get-AirTool aapt2.jar "$google/build/aapt2/$a/aapt2-$a-windows.jar" F1B5EB4AB4422BC126E60C6D7472EC8FEE98038D40271A72B249CB966FC1E957
Get-AirTool android.jar "$aosp/35/public/android.jar?format=TEXT" EE568219AA3754977207A8FD849FDBF3A299658DD26DD0907D39CA830587F8AA
Get-AirTool zipalign.exe "$aosp/tools/windows/bin/zipalign.exe?format=TEXT" EDF462667E406A3AF8E1482666C98264798E869ACA30E37A09D50D8E8065AE5B
Get-AirTool libwinpthread-1.dll "$aosp/tools/windows/bin/libwinpthread-1.dll?format=TEXT" D9F83E56EF6DBCE16DC6554347810A8CC7ED34D77D6AF29731C9BDCABF5632DB
Get-AirTool apksigner.jar "$aosp/tools/windows/lib/apksigner.jar?format=TEXT" 9469C60E5E40FC5C44A2F2338509CB6600CDF065E9B50F9FA3CA6C5BE5BAE6A9

$archive = [IO.Compression.ZipFile]::OpenRead("$tools/aapt2.jar")
try {
    [IO.Compression.ZipFileExtensions]::ExtractToFile($archive.GetEntry('aapt2.exe'), "$work/aapt2.exe")
} finally { $archive.Dispose() }
$android = "$tools/android.jar"
$stdlib = "$tools/kotlin/stdlib.jar"
$compiler = ('compiler','stdlib','script','reflect','trove','annotations','coroutines' | ForEach-Object { "$tools/kotlin/$_.jar" }) -join ';'

# У ряда версий Android Build Tools проблемы с кириллицей в путях на Windows.
Copy-Item -LiteralPath "$PSScriptRoot/app/src/main" -Destination "$work/main" -Recurse
Push-Location -LiteralPath $work
try {
    $manifest = [xml](Get-Content 'main/AndroidManifest.xml' -Raw -Encoding utf8)
    if ($manifest.manifest.package -ne 'ru.airserver.tv.demo') { throw 'Неверный пакет' }
    $ui = Get-Content -LiteralPath 'main/assets/ui.json' -Raw -Encoding UTF8 | ConvertFrom-Json -AsHashtable
    if (-not $ui.start -or -not $ui.screens[$ui.start]) { throw 'В ui.json отсутствует стартовый экран.' }
    $files = foreach ($screen in $ui.screens.Values) {
        foreach ($command in $screen.draw) {
            if ($command[0] -eq 'image') { $command[1] }
            if ($command[0] -eq 'text') { "$($command[6]).ttf" }
        }
    }
    foreach ($asset in ($files | Sort-Object -Unique)) {
        if (-not (Test-Path -LiteralPath "main/assets/$asset" -PathType Leaf)) { throw "Для экранов нужен файл $asset" }
    }
    $link = @('link','-I',$android,'--manifest','main/AndroidManifest.xml','--java','generated','-o','base.apk')
    if (Test-Path -LiteralPath 'main/res') {
        Invoke-AirBuildTool './aapt2.exe' @('compile','--dir','main/res','-o','resources.zip')
        $link += 'resources.zip'
    }
    if (Test-Path -LiteralPath 'main/assets') { $link += @('-A','main/assets') }
    Invoke-AirBuildTool './aapt2.exe' $link
    [void][IO.Directory]::CreateDirectory("$work/classes")
    $resJava = @(Get-ChildItem 'generated' -Recurse -Filter 'R.java' -File | ForEach-Object FullName)
    if ($resJava) {
        Invoke-AirBuildTool "$JavaHome/bin/javac.exe" (@('-encoding','UTF-8','-source','8','-target','8','-Xlint:-options','-d','classes') + $resJava)
    }
    Invoke-AirBuildTool $java @('-cp',$compiler,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-jvm-target','1.8','-cp',"$android;$stdlib;classes",'-d','classes','main/java')
    [IO.Compression.ZipFile]::CreateFromDirectory("$work/classes", "$work/classes.jar")
    Invoke-AirBuildTool $java @('-cp',"$tools/d8.jar",'com.android.tools.r8.D8','--release','--min-api','28','--lib',$android,'--output','.', 'classes.jar',$stdlib)
    $apk = [IO.Compression.ZipFile]::Open("$work/base.apk", 'Update')
    try {
        foreach ($dex in Get-ChildItem 'classes*.dex' -File) {
            [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($apk,$dex.FullName,$dex.Name)
        }
    } finally { $apk.Dispose() }
    Invoke-AirBuildTool "$tools/zipalign.exe" @('4','base.apk','aligned.apk')
    $signHome = Join-Path $env:LOCALAPPDATA 'AirServer/Signing-TV-Demo'
    [void][IO.Directory]::CreateDirectory($signHome)
    $key = Join-Path $signHome 'airserver-tv.p12'
    $secret = Join-Path $signHome 'key.dpapi'
    if (-not (Test-Path -LiteralPath $key)) {
        if(Test-Path -LiteralPath $secret){throw 'Restore original signing key first'}
        $pwdBytes = [Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
        [IO.File]::WriteAllBytes($secret,[Security.Cryptography.ProtectedData]::Protect($pwdBytes,$null,'CurrentUser'))
    }
    try {
        $env:AIRTV_SIGN=[Convert]::ToBase64String([Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($secret),$null,'CurrentUser'))
        if (-not (Test-Path -LiteralPath $key)) {
            Invoke-AirBuildTool "$JavaHome/bin/keytool.exe" @('-genkeypair','-keystore',$key,'-storetype','PKCS12','-storepass:env','AIRTV_SIGN','-alias','airtv','-dname','CN=AirServer TV','-keyalg','RSA','-keysize','3072','-validity','10000')
        }
        Invoke-AirBuildTool $java @('-jar',"$tools/apksigner.jar",'sign','--ks',$key,'--ks-key-alias','airtv','--ks-pass','env:AIRTV_SIGN','--v4-signing-enabled','false','--out','signed.apk','aligned.apk')
    } finally { Remove-Item Env:AIRTV_SIGN -ErrorAction SilentlyContinue }
    Invoke-AirBuildTool $java @('-jar',"$tools/apksigner.jar",'verify','--verbose','signed.apk')
    Invoke-AirBuildTool "$tools/zipalign.exe" @('-c','4','signed.apk')
    Invoke-AirBuildTool './aapt2.exe' @('dump','badging','signed.apk')
    [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($out))
    [IO.File]::Copy("$work/signed.apk", $out, $true)
    Get-FileHash -LiteralPath $out
} finally {
    Pop-Location
    $root = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
    if ((Split-Path -Parent $work) -eq $root.TrimEnd('\','/') -and (Split-Path -Leaf $work) -match '^airtv-build-[0-9a-f]{32}$') {
        Remove-Item -LiteralPath $work -Recurse -Force
    }
}
