<#
.SYNOPSIS
  Corre las pruebas automáticas en la computadora, sin TV ni descargas.
.DESCRIPTION
  - App: prueba las clases compiladas con imitaciones mínimas de Android (launcher/test/fakes).
  - Scripts: los corre en una copia temporal con un adb simulado; no toca state/ ni ninguna TV.
.EXAMPLE
  pwsh scripts/test.ps1
#>
. "$PSScriptRoot/common.ps1"

$app = Join-Path $Root "launcher"
$classes = Join-Path $app "build/classes"
$newest = Get-ChildItem -Recurse -File "$app/src", "$app/res", "$app/AndroidManifest.xml" | Sort-Object LastWriteTime | Select-Object -Last 1
$built = Get-Item (Join-Path $Root "dist/slimtv.apk") -ErrorAction SilentlyContinue
if (-not $built -or -not (Test-Path $classes) -or $built.LastWriteTime -lt $newest.LastWriteTime) { & "$PSScriptRoot/build.ps1" }

$platform = Get-ChildItem (Join-Path (Find-Sdk) "platforms") -Directory |
    Sort-Object { [int]($_.Name -replace "\D", "") } | Select-Object -Last 1
$jar = Join-Path $platform.FullName "android.jar"
$out = Join-Path $app "build/test"
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $out | Out-Null
$sep = [IO.Path]::PathSeparator
$sources = Get-ChildItem -Recurse "$app/test" -Filter *.java | ForEach-Object FullName
& javac -nowarn -encoding UTF-8 -classpath "$classes$sep$jar" -d $out @sources 2>&1 |
    Where-Object { $_ -notmatch "^Note:|^Picked up" } | Out-Host
if ($LASTEXITCODE) { throw "Las pruebas no compilan" }
& java "-Dstdout.encoding=UTF-8" -classpath "$out$sep$classes$sep$jar" io.github.mlinescode.slimtv.Tests 2>&1 |
    Where-Object { $_ -notmatch "^Picked up" } | Out-Host
$failed = [int]($LASTEXITCODE -ne 0)

# ---------- Scripts ----------
Write-Host "Scripts de la PC"
$tmp = Join-Path ([IO.Path]::GetTempPath()) "slimtv-test-$PID"
$realPath = $env:PATH

function Test-Case([string]$Name, [scriptblock]$Body) {
    $dir = Join-Path $tmp ([guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Force "$dir/fake", "$dir/state" | Out-Null
    Copy-Item $PSScriptRoot "$dir/scripts" -Recurse
    # adb simulado: anota cada orden y contesta el android_id de FAKE_ID.
    Set-Content "$dir/fake/adb.ps1" @'
$a = "$args"
Add-Content "$PSScriptRoot/log.txt" $a
if ($a -match "get-state") { "device" } elseif ($a -match "android_id") { $env:FAKE_ID }
'@
    $env:PATH = "$dir/fake$sep$realPath"
    $env:FAKE_ID = "aaaaaaaaaaaaaaaa"
    try { & $Body $dir; Microsoft.PowerShell.Utility\Write-Host "  ok     $Name" }
    catch { Microsoft.PowerShell.Utility\Write-Host "  FALLA  $Name`n         $_" -ForegroundColor Red; $script:failed++ }
}

function Assert-Equal($Expected, $Actual) {
    if ("$Expected" -ne "$Actual") { throw "esperaba <$Expected> y salió <$Actual>" }
}

# Carga las funciones de esa copia y cambia la red por una lista de TVs (IP → nombre).
function Use-Network([string]$Dir, [hashtable]$Tvs) {
    . "$Dir/scripts/common.ps1"
    Set-Variable Tvs $Tvs -Scope Script
    function script:Get-SlimTv([string]$Ip) { if ($Tvs.ContainsKey($Ip)) { [pscustomobject]@{ Ip = $Ip; Name = $Tvs[$Ip]; Label = "TV" } } }
    function script:Find-SlimTvs { $Tvs.Keys | Sort-Object | ForEach-Object { Get-SlimTv $_ } }
    function script:Write-Host { }
}

function Get-Failure([scriptblock]$Body) { try { & $Body | Out-Null } catch { return "$_" }; return "" }

$mine = "slimtv-aaaa.local"; $other = "slimtv-bbbb.local"; $id = "aaaaaaaaaaaaaaaa"

try {
    Test-Case "usa la IP guardada si la TV sigue ahí" { param($d)
        Use-Network $d @{ "10.0.0.5" = $mine; "10.0.0.6" = $other }
        Set-Content "$d/.tv-ip" "10.0.0.5", $id, $mine
        Assert-Equal "10.0.0.5:5555" (Get-Device "")
    }
    Test-Case "si cambió la IP, encuentra a la misma TV entre varias" { param($d)
        Use-Network $d @{ "10.0.0.5" = $other; "10.0.0.9" = $mine }
        Set-Content "$d/.tv-ip" "10.0.0.5", $id, $mine
        $dev = Get-Device ""
        Assert-Equal "10.0.0.9:5555" $dev
        Assert-Connected $dev
        Assert-Equal "10.0.0.9 $id $mine" ((Get-Content "$d/.tv-ip") -join " ")
    }
    Test-Case "con una sola línea guardada (versiones viejas) también la encuentra" { param($d)
        Use-Network $d @{ "10.0.0.9" = "" }
        Set-Content "$d/.tv-ip" "10.0.0.5"
        Assert-Equal "10.0.0.9:5555" (Get-Device "")
    }
    Test-Case "con varias TVs desconocidas pide elegir" { param($d)
        Use-Network $d @{ "10.0.0.5" = $mine; "10.0.0.6" = $other }
        Assert-Equal $true ((Get-Failure { Get-Device "" }) -match "varias TVs")
    }
    Test-Case "sin TV ni nada guardado lo dice" { param($d)
        Use-Network $d @{}
        Assert-Equal $true ((Get-Failure { Get-Device "" }) -match "No encontré la TV")
    }
    Test-Case "si en esa IP hay otra TV, se detiene sin cambiar nada" { param($d)
        Use-Network $d @{}
        Set-Content "$d/.tv-ip" "10.0.0.5", $id, $mine
        $env:FAKE_ID = "bbbbbbbbbbbbbbbb"
        $dev = Get-Device ""
        Assert-Equal $true ((Get-Failure { Assert-Connected $dev }) -match "hay otra TV")
        Assert-Equal "10.0.0.5 $id $mine" ((Get-Content "$d/.tv-ip") -join " ")
        Assert-Equal 0 @(Get-Content "$d/fake/log.txt" | Where-Object { $_ -match "pm |settings put|install" }).Count
    }
    Test-Case "el registro por IP pasa a ser por TV, sin borrar el viejo" { param($d)
        Use-Network $d @{}
        New-Item -ItemType Directory "$d/state/10_0_0_5_5555/original" | Out-Null
        Set-Content "$d/state/10_0_0_5_5555/disabled.txt" "com.x"
        Assert-Equal "tv-$id" (Split-Path (Get-DeviceStateDir "10.0.0.5:5555") -Leaf)
        Assert-Equal "tv-$id" (Split-Path (Get-DeviceStateDir "10.0.0.77:5555") -Leaf)
        Assert-Equal "com.x" (Get-Content "$d/state/tv-$id/disabled.txt")
        Assert-Equal $true (Test-Path "$d/state/tv-$id/original")
        Assert-Equal "com.x" (Get-Content "$d/state/10_0_0_5_5555/disabled.txt")
    }
    Test-Case "restore reactiva todo lo anotado aunque la IP sea otra" { param($d)
        $s = New-Item -ItemType Directory "$d/state/tv-$id"
        Set-Content "$s/disabled.txt" "com.x", "com.y"
        Set-Content "$s/background.txt" "com.z"
        Set-Content "$s/screensaver.txt" "com.fabrica/.Saver"
        & "$d/scripts/restore.ps1" -Ip 10.0.0.77 6>$null | Out-Null
        $log = (Get-Content "$d/fake/log.txt") -join "`n"
        foreach ($o in "pm enable --user 0 com.x", "pm enable --user 0 com.y", "appops set com.z RUN_ANY_IN_BACKGROUND allow",
            "screensaver_components com.fabrica/.Saver", "pm uninstall io.github.mlinescode.slimtv") {
            if (-not $log.Contains($o)) { throw "falta la orden: $o" }
        }
        Assert-Equal 0 @(Get-ChildItem $s -Filter *.txt).Count
    }
    Test-Case "debloat nunca desactiva lo protegido" { param($d)
        New-Item -ItemType Directory "$d/state/tv-$id/original" | Out-Null
        Add-Content "$d/fake/adb.ps1" 'if ($a -match "pm list packages$") { "package:com.android.settings"; "package:com.basura" }'
        Set-Content "$d/lista.txt" "com.android.settings", "com.basura  # comentario"
        & "$d/scripts/debloat.ps1" -List "$d/lista.txt" -Ip 10.0.0.77 6>$null 3>$null | Out-Null
        $off = @(Get-Content "$d/fake/log.txt" | Where-Object { $_ -match "pm disable-user" })
        Assert-Equal 1 $off.Count
        Assert-Equal $true ($off[0] -match "com\.basura$")
    }
} finally {
    $env:PATH = $realPath
    Remove-Item Env:FAKE_ID -ErrorAction SilentlyContinue
    Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
}

if ($failed) { Microsoft.PowerShell.Utility\Write-Host "Hay pruebas que fallan." -ForegroundColor Red; exit 1 }
Microsoft.PowerShell.Utility\Write-Host "Todas las pruebas pasaron." -ForegroundColor Green
exit 0
