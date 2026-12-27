# Funciones compartidas por todos los scripts de SlimTV. No se ejecuta directo.
$ErrorActionPreference = "Stop"

$script:Root     = Split-Path $PSScriptRoot -Parent
$script:IsWin    = $env:OS -eq "Windows_NT"
$script:IpFile   = Join-Path $Root ".tv-ip"
$script:StateDir = Join-Path $Root "state"

# Paquetes que SlimTV nunca desactiva aunque aparezcan en una lista: sin ellos la TV
# puede quedar sin control remoto, sin imagen, sin Play Store o sin poder arrancar.
$script:Protected = @(
    "android", "com.android.systemui", "com.android.settings", "com.android.tv.settings",
    "com.android.providers.settings", "com.android.providers.tv", "com.android.shell",
    "com.android.bluetooth", "com.android.inputdevices", "com.android.packageinstaller",
    "com.google.android.packageinstaller", "com.google.android.permissioncontroller",
    "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
    "com.google.android.webview", "com.google.android.inputmethod.latin",
    "com.google.android.tv.remote.service", "com.google.android.ext.services",
    "com.mediatek.tv.service", "com.mediatek.tvinput", "com.mediatek.wwtv.tvcenter",
    "com.airoha.android.btd"
)

function Find-Sdk {
    $candidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)
    if ($IsWin) { $candidates += "$env:LOCALAPPDATA\Android\Sdk" }
    else { $candidates += "$HOME/Library/Android/sdk", "$HOME/Android/Sdk" }
    foreach ($c in $candidates) { if ($c -and (Test-Path $c)) { return $c } }
    return $null
}

function Find-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $sdk = Find-Sdk
    if ($sdk) {
        $exe = if ($IsWin) { "adb.exe" } else { "adb" }
        $p = Join-Path (Join-Path $sdk "platform-tools") $exe
        if (Test-Path $p) { return $p }
    }
    throw "No encontré adb. Instala 'Android SDK Platform-Tools': https://developer.android.com/tools/releases/platform-tools"
}

$script:Adb = Find-Adb

# ---------- Qué TV es ----------
# .tv-ip guarda la última TV conectada: su IP, su android_id y su nombre fijo (slimtv-xxxx.local).
# La IP la reparte el router y cambia; con lo demás se la vuelve a encontrar y se comprueba que es ella.

function Read-SavedTv {
    if (-not (Test-Path $IpFile)) { return $null }
    $l = @(Get-Content $IpFile | ForEach-Object { $_.Trim() })
    if (-not $l -or -not $l[0]) { return $null }
    return [pscustomobject]@{ Ip = $l[0]; Id = "$($l[1])"; Name = "$($l[2])" }
}

function Save-Tv([string]$Device) {
    $ip = $Device -replace ":5555$", ""
    $saved = Read-SavedTv
    $id = Get-TvId $Device
    $tv = Get-SlimTv ($ip -replace ":\d+$", "")
    # Si SlimTV no contesta ahora, se conserva el nombre que ya se conocía de esta misma TV.
    $name = if ($tv -and $tv.Name) { $tv.Name } elseif ($saved -and $id -and $saved.Id -eq $id) { $saved.Name } else { "" }
    Set-Content -Path $IpFile -Value @($ip, $id, $name)
}

# Identificador que Android conserva hasta el restablecimiento de fábrica.
function Get-TvId([string]$Device) {
    $id = "$(Invoke-Tv $Device shell settings get secure android_id | Select-Object -Last 1)".Trim()
    if ($id -match "^[0-9a-f]{8,16}$") { return $id }
    return ""
}

# Pregunta a una IP si es una TV con SlimTV. No usa adb: así no le sale ningún aviso a otro equipo.
function Get-SlimTv([string]$Ip) {
    $direct = if ($PSVersionTable.PSVersion.Major -ge 6) { @{ NoProxy = $true } } else { @{ UseBasicParsing = $true } }
    try {
        $h = Invoke-RestMethod "http://${Ip}:8765/api/hello" -TimeoutSec 3 -MaximumRedirection 0 @direct
    } catch { return $null }
    if ($h.name -ne "SlimTV") { return $null }
    $name = if ("$($h.host)" -match "^(slimtv-[0-9a-f]{4}\.local)(:\d+)?$") { $Matches[1] } else { "" }
    return [pscustomobject]@{ Ip = $Ip; Name = $name; Label = ("$($h.tv)" -replace "[\p{C}]", "") }
}

# Todas las IP de las redes locales de esta computadora (solo rangos privados y hasta /22).
function Get-LanAddresses {
    foreach ($nic in [Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces()) {
        if ("$($nic.OperationalStatus)" -ne "Up") { continue }
        $p = $nic.GetIPProperties()
        if (-not @($p.GatewayAddresses | Where-Object { "$($_.Address)" -match "^\d+\.\d+\.\d+\.\d+$" -and "$($_.Address)" -ne "0.0.0.0" })) { continue }
        foreach ($u in $p.UnicastAddresses) {
            $me = "$($u.Address)"
            if ($me -notmatch "^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)\d") { continue }
            $size = [int64][math]::Pow(2, 32 - [math]::Max(22, $u.PrefixLength))
            $b = $u.Address.GetAddressBytes(); [array]::Reverse($b)
            $n = [int64][BitConverter]::ToUInt32($b, 0)
            $first = $n - ($n % $size)
            for ($i = $first + 1; $i -lt $first + $size - 1; $i++) {
                if ($i -ne $n) { "{0}.{1}.{2}.{3}" -f ($i -shr 24), (($i -shr 16) -band 255), (($i -shr 8) -band 255), ($i -band 255) }
            }
        }
    }
}

function Find-SlimTvs {
    $all = @(Get-LanAddresses | Select-Object -Unique)
    $open = [Collections.Generic.HashSet[string]]::new()
    # Dos vueltas: con ahorro de energía, el Wi-Fi de la TV puede tardar en contestar la primera vez.
    foreach ($round in 1, 2) {
        for ($i = 0; $i -lt $all.Count; $i += 256) {
            $batch = foreach ($ip in $all[$i..([math]::Min($i + 255, $all.Count - 1))]) {
                if ($open.Contains($ip)) { continue }
                $c = [Net.Sockets.TcpClient]::new()
                [pscustomobject]@{ Ip = $ip; Client = $c; Task = $c.ConnectAsync($ip, 8765) }
            }
            Start-Sleep -Milliseconds 900
            foreach ($t in $batch) {
                if ($t.Task.Status -eq "RanToCompletion") { [void]$open.Add($t.Ip) }
                $t.Client.Dispose()
            }
        }
        $found = @($open | ForEach-Object { Get-SlimTv $_ } | Where-Object { $_ })
        if ($found) { return $found }
    }
}

function Resolve-TvIp([string]$Ip) {
    $script:ExpectedId = $null
    if ($Ip) { return $Ip }
    $saved = Read-SavedTv
    $script:ExpectedId = if ($saved) { $saved.Id }
    if ($saved) {
        $tv = Get-SlimTv ($saved.Ip -replace ":\d+$", "")
        if ($tv -and (-not $saved.Name -or -not $tv.Name -or $tv.Name -eq $saved.Name)) { return $saved.Ip }
        Write-Host "La TV no contesta en $($saved.Ip). La busco en tu red..." -ForegroundColor Yellow
    } else {
        Write-Host "Busco una TV con SlimTV en tu red..."
    }
    $found = @(Find-SlimTvs)
    # Con nombre conocido solo vale esa TV; las versiones que aún no lo dicen se comprueban después por android_id.
    $match = @($found | Where-Object { $saved -and $saved.Name -and $_.Name -eq $saved.Name })
    if (-not $match) { $match = @($found | Where-Object { -not ($saved -and $saved.Name -and $_.Name) }) }
    if ($match.Count -eq 1) {
        Write-Host "Encontrada: $($match[0].Label) en $($match[0].Ip)" -ForegroundColor Green
        return $match[0].Ip
    }
    foreach ($t in $found) { Write-Host "  $($t.Ip)  $($t.Label)  $($t.Name)" }
    if ($match.Count -gt 1) { throw "Hay varias TVs con SlimTV. Elige una:  scripts/connect.ps1 -Ip <IP>" }
    # SlimTV puede no estar instalado o abierto: queda la última IP, si se puede comprobar que es la misma TV.
    if ($saved -and $saved.Id) { return $saved.Ip }
    throw "No encontré la TV. Enciéndela y revisa que esté en el mismo Wi-Fi, o dime su IP:  scripts/connect.ps1 -Ip 192.168.x.x"
}

function Get-Device([string]$Ip) {
    $ip = Resolve-TvIp $Ip
    if ($ip -notmatch ":") { $ip = "${ip}:5555" }
    return $ip
}

# Uso: Invoke-Tv <dispositivo> <argumentos de adb...>
# Sin bloque param a propósito: así "-r", "-n", "-f"... llegan tal cual a adb.
function Invoke-Tv {
    $device = $args[0]
    $rest = @($args | Select-Object -Skip 1)
    $out = & $Adb -s $device @rest 2>&1
    return ($out | Where-Object { $_ -notmatch "Init wrapper|open mma dev" })
}

function Assert-Connected([string]$Device) {
    $null = & $Adb connect $Device 2>&1
    $state = (& $Adb -s $Device get-state 2>&1) -join " "
    if ($state -notmatch "^device") {
        throw "La TV $Device no está lista ($state). Corre scripts/connect.ps1 y acepta el aviso en la TV."
    }
    Assert-SameTv $Device
}

# Sin -Ip se trabaja con "la TV de siempre": si en esa dirección ahora hay otra, no se toca nada.
function Assert-SameTv([string]$Device) {
    if ($null -eq $ExpectedId) { return }
    if ($ExpectedId -and (Get-TvId $Device) -ne $ExpectedId) {
        throw "En $Device hay otra TV, no la que usaste la última vez. No hice cambios. Si es la que quieres:  scripts/connect.ps1 -Ip $($Device -replace ':5555$', '')"
    }
    Save-Tv $Device
}

# El registro va por TV y no por IP: si el router cambia la IP, restore.ps1 sigue viendo todo lo que se hizo.
function Get-DeviceStateDir([string]$Device) {
    $old = Join-Path $StateDir ($Device -replace "[:.]", "_")   # como se guardaba hasta la 1.2.1
    $id = Get-TvId $Device
    $dir = if ($id) { Join-Path $StateDir "tv-$id" } else { $old }
    if (-not (Test-Path $dir)) {
        New-Item -ItemType Directory -Force $dir | Out-Null
        if ($id -and (Test-Path $old) -and -not (Test-Path (Join-Path $old "migrado.txt"))) {
            Copy-Item (Join-Path $old "*") $dir -Recurse
            Set-Content (Join-Path $old "migrado.txt") "Copiado a tv-$id"
        }
    }
    return $dir
}

# Carpetas por IP que nadie ha reclamado: pueden ser de esta misma TV cuando tenía otra dirección.
function Show-OrphanState {
    $orphans = @(Get-ChildItem $StateDir -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match "^\d+_\d+_\d+_\d+_\d+$" -and -not (Test-Path (Join-Path $_.FullName "migrado.txt")) })
    if ($orphans) {
        Write-Host "Aviso: hay registros de otras IP que no se usaron: $($orphans.Name -join ', ')" -ForegroundColor Yellow
        Write-Host "       Si son de esta TV (antes tenía otra IP), copia sus líneas a la carpeta tv-... y repite."
    }
}

function Read-PackageList([string]$Path) {
    Get-Content $Path | ForEach-Object { ($_ -split "#")[0].Trim() } | Where-Object { $_ }
}

function Add-Unique([string]$File, [string[]]$Items) {
    $existing = @()
    if (Test-Path $File) { $existing = Get-Content $File }
    $new = $Items | Where-Object { $_ -and ($existing -notcontains $_) }
    if ($new) { Add-Content -Path $File -Value $new }
}

# Apps de música del mini reproductor (launcher/res/values/config.xml). Deben poder sonar en
# segundo plano: con RUN_ANY_IN_BACKGROUND restringido, Spotify se corta al salir de la app.
function Get-MusicApps {
    $config = Join-Path $Root "launcher/res/values/config.xml"
    if (-not (Test-Path $config)) { return @() }
    $xml = [xml](Get-Content $config -Raw)
    return @($xml.resources.'string-array' | Where-Object { $_.name -eq "music_apps" } |
        ForEach-Object { $_.item } | Where-Object { $_ })
}

function Get-MemAvailableMB([string]$Device) {
    $line = Invoke-Tv $Device shell "grep MemAvailable /proc/meminfo"
    if ("$line" -match "(\d+)") { return [math]::Round([int64]$Matches[1] / 1024) }
    return $null
}
