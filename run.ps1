[CmdletBinding()]
param(
    [ValidateSet('Demo', 'Real')][string]$Mode = 'Demo',
    [ValidateSet('Start', 'Stop', 'Backup')][string]$Action = 'Start'
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$name = $Mode.ToLowerInvariant()
$project = "nba-local-$name"
$port = if ($Mode -eq 'Real') { '13327' } else { '13326' }
$configDir = Join-Path $root '.local'
$config = Join-Path $configDir "$name.env"
$jar = Join-Path $root 'target/nba-gm-0.1.0.jar'
$catalog = Join-Path $root $(if ($Mode -eq 'Real') { 'data/private/real-catalog.json' } else { 'data/fictional-catalog.json' })

function Invoke-Checked {
    param([string]$Program, [string[]]$CommandArguments)
    & $Program @CommandArguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed (exit $LASTEXITCODE)." }
}

# Compose interpolation prefers process variables over --env-file. Use and restore this profile explicitly.
$original = @{}
foreach ($key in 'NBA_DB_URL', 'NBA_DB_USER', 'NBA_DB_PASSWORD', 'NBA_DB_PORT', 'NBA_CATALOG_FILE', 'SERVER_ADDRESS', 'SERVER_PORT') {
    $original[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
}

Push-Location $root
try {
    if ($Action -eq 'Start' -and !(Test-Path $catalog -PathType Leaf)) {
        throw "Catalog missing: $catalog. Follow the import steps in README.md."
    }
    if (!(Test-Path $config -PathType Leaf)) {
        if ($Action -ne 'Start') { throw "The $Mode profile has not been started yet." }
        New-Item -ItemType Directory -Force $configDir | Out-Null
        $password = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
        Set-Content -LiteralPath $config -Value "NBA_DB_PASSWORD=$password" -Encoding ASCII
    }
    $setting = Get-Content -LiteralPath $config | Where-Object { $_ -match '^NBA_DB_PASSWORD=[a-f0-9]{64}$' }
    if (@($setting).Count -ne 1) { throw "Invalid local profile: $config" }
    $env:NBA_DB_PASSWORD = $setting.Substring('NBA_DB_PASSWORD='.Length)
    $env:NBA_DB_PORT = $port
    $env:NBA_DB_URL = "jdbc:mariadb://127.0.0.1:$port/nba_gm"
    $env:NBA_DB_USER = 'nba_gm'
    $env:NBA_CATALOG_FILE = $catalog
    $env:SERVER_ADDRESS = '127.0.0.1'
    $env:SERVER_PORT = '8080'
    $compose = @('compose', '-p', $project)

    if ($Action -eq 'Stop') {
        Invoke-Checked docker ($compose + @('stop', 'db'))
        return
    }

    if ($Action -eq 'Backup') {
        Invoke-Checked docker ($compose + @('up', '-d', '--wait', 'db'))
        $outputDir = Join-Path $configDir 'backups'
        New-Item -ItemType Directory -Force $outputDir | Out-Null
        $stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
        $file = "nba-$name-$stamp.sql"
        $temporary = "/tmp/$file"
        $dump = 'MYSQL_PWD="$MARIADB_PASSWORD" mariadb-dump --single-transaction --user="$MARIADB_USER" "$MARIADB_DATABASE"'
        Invoke-Checked docker ($compose + @('exec', '-T', 'db', 'sh', '-c', "$dump > $temporary"))
        try {
            Invoke-Checked docker ($compose + @('cp', "db:$temporary", (Join-Path $outputDir $file)))
        } finally {
            Invoke-Checked docker ($compose + @('exec', '-T', 'db', 'rm', '-f', $temporary))
        }
        Write-Host "Backup: $outputDir/$file"
        return
    }

    if (!(Test-Path $jar -PathType Leaf)) {
        Invoke-Checked mvn @('-B', 'package')
    }
    Invoke-Checked docker ($compose + @('up', '-d', '--wait', 'db'))
    Write-Host "NBA GM ($Mode) at http://localhost:8080. Press Ctrl+C to stop Java."
    Invoke-Checked java @('-jar', $jar)
} finally {
    foreach ($key in $original.Keys) {
        [Environment]::SetEnvironmentVariable($key, $original[$key], 'Process')
    }
    Pop-Location
}
