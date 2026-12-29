# Сборка нативных библиотек BypassKit под Android (Windows, PowerShell).
# Требуется Android NDK r28c (или новее) и исходники ByeDPI в work\byedpi_src\byedpi-main.
#
#   libbkprotect.so — JNI-сервер protect.sock (native\bkprotect.c)
#   libciadpi.so    — ByeDPI 0.17.3 (hufrea/byedpi, MIT) как исполняемый файл для Android
#
# Запуск:  powershell -ExecutionPolicy Bypass -File native\build.ps1 [-Ndk <путь к android-ndk-r28c>]

param(
    [string]$Ndk = 'C:\Users\ASUS\AppData\Local\Temp\opencode\ndk\android-ndk-r28c',
    [string]$ByeDpiSrc = (Join-Path $PSScriptRoot '..\work\byedpi_src\byedpi-main')
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$bin = Join-Path $Ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin'
$libs = Join-Path $root 'app\src\main\jniLibs'

$targets = @(
    @{ abi = 'x86_64';      cc = 'x86_64-linux-android26-clang.cmd' },
    @{ abi = 'arm64-v8a';   cc = 'aarch64-linux-android26-clang.cmd' },
    @{ abi = 'armeabi-v7a'; cc = 'armv7a-linux-androideabi26-clang.cmd' }
)

foreach ($t in $targets) {
    $dir = Join-Path $libs $t.abi
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $cc = Join-Path $bin $t.cc

    & $cc -shared -fPIC -O2 -Wall -llog -o (Join-Path $dir 'libbkprotect.so') (Join-Path $PSScriptRoot 'bkprotect.c')
    if ($LASTEXITCODE -ne 0) { throw "libbkprotect.so ($($t.abi)) failed" }

    Push-Location $ByeDpiSrc
    try {
        $sources = 'packets.c', 'main.c', 'conev.c', 'proxy.c', 'desync.c', 'mpool.c', 'extend.c'
        & $cc -D_DEFAULT_SOURCE -I. -std=c99 -O2 -pie -o (Join-Path $dir 'libciadpi.so') @sources
        if ($LASTEXITCODE -ne 0) { throw "libciadpi.so ($($t.abi)) failed" }
    } finally {
        Pop-Location
    }
    Write-Host ("{0}: libbkprotect.so {1} bytes, libciadpi.so {2} bytes" -f $t.abi,
        (Get-Item (Join-Path $dir 'libbkprotect.so')).Length, (Get-Item (Join-Path $dir 'libciadpi.so')).Length)
}
