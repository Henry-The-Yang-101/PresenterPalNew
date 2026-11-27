param(
    [switch]$Stop,
    [ValidateRange(1024, 65535)][int]$Port = 8098
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$stateDir = Join-Path $root 'backend/build/team-caption-relay'
$stateFile = Join-Path $stateDir 'processes.json'

function Stop-SavedProcess($saved) {
    $running = Get-Process -Id $saved.id -ErrorAction SilentlyContinue
    if ($running -and $running.StartTime.ToUniversalTime().Ticks -eq $saved.startedAt) {
        Stop-Process -Id $running.Id
    }
}

if ($Stop) {
    if (Test-Path $stateFile) {
        $state = Get-Content $stateFile -Raw | ConvertFrom-Json
        Stop-SavedProcess $state.tunnel
        Stop-SavedProcess $state.relay
        Remove-Item -LiteralPath $stateFile
    }
    Write-Output 'Team captions relay stopped.'
    exit
}

function Invoke-Git {
    & git @args
    if ($LASTEXITCODE -ne 0) { throw "Git failed: $($args -join ' ')" }
}

function Wait-ForRelay($uri, $process) {
    $hostname = ([uri]$uri).DnsSafeHost
    for ($attempt = 0; $attempt -lt 25; $attempt++) {
        if ($process.HasExited) { throw "Process stopped. Logs are in $stateDir" }
        try {
            $response = Invoke-WebRequest -Uri $uri -UseBasicParsing -TimeoutSec 3
            if ($response.Content.Trim() -eq 'Presenter Pal Backend is Running!') { return }
        } catch {
            # A newly created hostname can be visible publicly before the host's DNS cache updates.
            if ($hostname.EndsWith('.trycloudflare.com')) {
                $address = Resolve-DnsName $hostname -Server 1.1.1.1 -Type A -DnsOnly -QuickTimeout -ErrorAction SilentlyContinue |
                    Where-Object Type -eq 'A' | Select-Object -First 1 -ExpandProperty IPAddress
                if ($address) {
                    $body = curl.exe --silent --fail --max-time 4 --resolve ("${hostname}:443:$address") $uri
                    if ($LASTEXITCODE -eq 0 -and $body -eq 'Presenter Pal Backend is Running!') { return }
                }
            }
        }
        Start-Sleep -Seconds 1
    }
    throw "Relay did not respond at $uri. Logs are in $stateDir"
}

function Read-TunnelLog($path) {
    $stream = [IO.File]::Open($path, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite)
    $reader = [IO.StreamReader]::new($stream)
    try { $reader.ReadToEnd() } finally { $reader.Dispose() }
}

Push-Location $root
$relay = $null
$tunnel = $null
$published = $false
try {
    if ((Invoke-Git branch --show-current) -ne 'phone-captions' -or (Invoke-Git status --porcelain)) {
        throw 'Switch to phone-captions and commit or stash working tree changes first.'
    }
    if (Test-Path $stateFile) {
        throw 'Run this script with -Stop before starting a new team relay.'
    }
    if (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue) {
        throw "Port $Port is in use. Stop the listener or choose a free -Port."
    }

    $cloudflared = (Get-Command cloudflared.exe).Source
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { (Get-Command java.exe).Source }
    $backend = Join-Path $root 'backend'
    Push-Location $backend
    try {
        & .\gradlew.bat buildFatJar --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Could not build the captions relay.' }
    } finally { Pop-Location }

    New-Item -ItemType Directory -Path $stateDir -Force | Out-Null
    $relay = Start-Process -FilePath $java -ArgumentList @('-jar', 'build/libs/backend-all.jar', '-host=127.0.0.1', "-port=$Port") `
        -WorkingDirectory $backend -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $stateDir 'relay.out.log') -RedirectStandardError (Join-Path $stateDir 'relay.err.log')
    $local = "http://127.0.0.1:$Port"
    Wait-ForRelay $local $relay
    $tunnelLog = Join-Path $stateDir 'tunnel.err.log'
    $tunnel = Start-Process -FilePath $cloudflared -ArgumentList @('tunnel', '--protocol', 'http2', '--url', $local) `
        -WorkingDirectory $root -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $stateDir 'tunnel.out.log') -RedirectStandardError $tunnelLog
    $public = $null
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        if ($tunnel.HasExited) { throw "Cloudflare tunnel stopped. See $tunnelLog" }
        $public = [regex]::Match((Read-TunnelLog $tunnelLog), 'https://[a-z0-9-]+\.trycloudflare\.com').Value
        if ($public) { break }
        Start-Sleep -Seconds 1
    }
    if (!$public) { throw "Cloudflare did not assign an HTTPS address. See $tunnelLog" }
    Wait-ForRelay $public $tunnel

    $knownHost = '(?:presenter-pal\.duckdns\.org|[a-z0-9-]+\.trycloudflare\.com)'
    $clientFiles = @(
        'chrome-extension/scripts/connection.js'
        'mobile/PresenterPal/shared/src/commonMain/kotlin/com/presenterpal/app/pairing/PhoneBackend.kt'
        'chrome-extension/manifest.json'
    )
    $updates = @{}
    foreach ($file in $clientFiles) {
        $path = Join-Path $root $file
        $source = [IO.File]::ReadAllText($path)
        $prefix = if ($file -eq 'chrome-extension/manifest.json') { '"' } else { 'BACKEND_URL = "' }
        $suffix = if ($file -eq 'chrome-extension/manifest.json') { '/*"' } else { '"' }
        $pattern = [regex]::Escape($prefix) + 'https://' + $knownHost + [regex]::Escape($suffix)
        if ([regex]::Matches($source, $pattern).Count -ne 1) { throw "Cannot identify the test relay URL in $file" }
        $updates[$path] = [regex]::Replace($source, $pattern, "$prefix$public$suffix")
    }
    foreach ($path in $updates.Keys) { [IO.File]::WriteAllText($path, $updates[$path]) }
    Invoke-Git add -- @clientFiles
    Invoke-Git -c core.safecrlf=false diff --cached --check
    Invoke-Git commit -m 'Point captions test clients at the laptop relay'
    Invoke-Git push origin HEAD:refs/heads/phone-captions

    @{
        relay = @{ id = $relay.Id; startedAt = $relay.StartTime.ToUniversalTime().Ticks }
        tunnel = @{ id = $tunnel.Id; startedAt = $tunnel.StartTime.ToUniversalTime().Ticks }
    } | ConvertTo-Json -Compress | Set-Content -LiteralPath $stateFile
    $published = $true
    Write-Output "Team relay is running at $public"
    Write-Output 'Teammates can now pull phone-captions, reload the extension, and run the iOS app from Xcode.'
    Write-Output 'Keep the laptop awake. Run this script with -Stop to stop the relay and tunnel.'
} finally {
    Pop-Location
    if (!$published) {
        foreach ($process in @($tunnel, $relay)) {
            if ($process -and !$process.HasExited) { Stop-Process -Id $process.Id -ErrorAction SilentlyContinue }
        }
    }
}
