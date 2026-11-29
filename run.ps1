[CmdletBinding()]
param(
    [ValidateSet('Demo', 'Real')][string]$Mode = 'Demo',
    [ValidateSet('Start', 'Stop', 'Backup')][string]$Action = 'Start',
    [ValidatePattern('^[a-zA-Z0-9][a-zA-Z0-9-]{0,23}$')][string]$Profile
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$name = $Mode.ToLowerInvariant()
if ($Profile) { $name += '-' + $Profile.ToLowerInvariant() }
$project = "nba-local-$name"
$port = if ($Mode -eq 'Real') { '13327' } else { '13326' }
$configDir = Join-Path $root '.local'
$config = Join-Path $configDir "$name.env"
$windowsHost = $env:OS -eq 'Windows_NT'
$javaName = if ($windowsHost) { 'java.exe' } else { 'java' }
$javacName = if ($windowsHost) { 'javac.exe' } else { 'javac' }
$gradle = Join-Path $root $(if ($windowsHost) { 'gradlew.bat' } else { 'gradlew' })
$jar = Join-Path $root 'build/libs/nba-gm-0.1.0.jar'
$catalog = Join-Path $root $(if ($Mode -eq 'Real') { "data/private/$name-catalog.json" } else { 'data/fictional-catalog.json' })

function Invoke-Checked {
    param([string]$Program, [string[]]$CommandArguments)
    & $Program @CommandArguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed (exit $LASTEXITCODE)." }
}

function Require-Command {
    param([string]$Program, [string]$Help)
    if (!(Get-Command $Program -ErrorAction SilentlyContinue)) { throw $Help }
}

function Find-Java24 {
    $candidates = @(
        Get-Command $javaName -CommandType Application -All -ErrorAction SilentlyContinue | ForEach-Object Source
        if ($env:JAVA_HOME) { Join-Path ($env:JAVA_HOME.Trim('"')) "bin/$javaName" }
        if ($windowsHost) {
            Get-ChildItem -Path "$env:ProgramFiles/Java", "$env:ProgramFiles/Eclipse Adoptium", "$env:USERPROFILE/.jdks" `
                -Directory -ErrorAction SilentlyContinue | ForEach-Object { Join-Path $_.FullName "bin/$javaName" }
        }
    )
    foreach ($candidate in ($candidates | Select-Object -Unique)) {
        if (!(Test-Path -LiteralPath $candidate -PathType Leaf)) { continue }
        $ErrorActionPreference = 'Continue'
        try { $settings = & $candidate -XshowSettings:properties -version 2>&1 | Out-String }
        finally { $ErrorActionPreference = 'Stop' }
        if ($LASTEXITCODE -ne 0 -or $settings -notmatch '(?m)^\s*java\.specification\.version\s*=\s*24\s*$') { continue }
        if ($settings -match '(?m)^\s*java\.home\s*=\s*(.+)$') {
            $jdk = $Matches[1].Trim()
            if (Test-Path -LiteralPath (Join-Path $jdk "bin/$javacName") -PathType Leaf) { return $jdk }
        }
    }
    throw 'Java 24 JDK was not found. Install Java 24 or download it in IntelliJ, then reopen the terminal.'
}

function Prepare-RealCatalog {
    $python = 'python3'
    $pythonArgs = @()
    if (Get-Command py -ErrorAction SilentlyContinue) {
        $python = 'py'
        $pythonArgs = @('-3')
    } elseif (!(Get-Command $python -ErrorAction SilentlyContinue)) {
        $python = 'python'
    }
    Require-Command $python 'Install Python 3.10 or later with the launcher or on PATH, then reopen PowerShell.'
    & $python @pythonArgs -c 'import sys; sys.exit(0 if sys.version_info >= (3, 10) else 1)'
    if ($LASTEXITCODE -ne 0) { throw 'Python 3.10 or later is required to prepare the real catalog.' }

    $venv = Join-Path $configDir 'data-python'
    $dataPython = Join-Path $venv $(if ($windowsHost) { 'Scripts/python.exe' } else { 'bin/python' })
    if (!(Test-Path $dataPython -PathType Leaf)) {
        Invoke-Checked $python ($pythonArgs + @('-m', 'venv', $venv))
    }
    & $dataPython -c 'import importlib.util,sys; sys.exit(0 if importlib.util.find_spec("duckdb") else 1)'
    if ($LASTEXITCODE -ne 0) {
        Invoke-Checked $dataPython @('-m', 'pip', 'install', '--disable-pip-version-check', '-r', 'scripts/requirements-data.txt')
    }
    $arguments = @('scripts/build-real-catalog.py', '--output', $catalog, '--report', "data/private/$name-import-report.json")
    foreach ($inputFile in @(@('--contracts', 'data/private/opening-contracts.csv'), @('--draft-picks', 'data/private/opening-picks.json'))) {
        if (Test-Path $inputFile[1] -PathType Leaf) { $arguments += $inputFile }
    }
    Write-Host 'Preparing the private player catalog. The first run downloads historical data.'
    Invoke-Checked $dataPython $arguments
}

# Compose interpolation prefers process variables over --env-file. Use and restore this profile explicitly.
$original = @{}
foreach ($key in 'NBA_DB_URL', 'NBA_DB_USER', 'NBA_DB_PASSWORD', 'NBA_DB_PORT', 'NBA_CATALOG_FILE', 'SERVER_ADDRESS', 'SERVER_PORT', 'JAVA_HOME') {
    $original[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
}

Push-Location $root
try {
    Require-Command docker 'Install Docker Desktop and reopen PowerShell.'
    Invoke-Checked docker @('compose', 'version')
    $dockerVersion = & docker info --format '{{.ServerVersion}}'
    if ($LASTEXITCODE -ne 0 -or !$dockerVersion) { throw 'Start Docker Desktop and wait for its engine before retrying.' }
    if ($Action -eq 'Start') {
        Require-Command node 'Install Node.js 22.12 or later and reopen the PowerShell terminal.'
        $npmName = if ($windowsHost) { 'npm.cmd' } else { 'npm' }
        Require-Command $npmName 'Install npm with Node.js and reopen the PowerShell terminal.'
        $nodeVersion = & node --version
        if ($LASTEXITCODE -ne 0 -or $nodeVersion -notmatch '^v([0-9]+\.[0-9]+\.[0-9]+)' -or
                [version]$Matches[1] -lt [version]'22.12.0') {
            throw 'Node.js 22.12 or later is required for the React build.'
        }
        $env:JAVA_HOME = Find-Java24
        $java = Join-Path $env:JAVA_HOME "bin/$javaName"
        $hasCatalog = Test-Path $catalog -PathType Leaf
        $hasConfig = Test-Path $config -PathType Leaf
        if (!$hasCatalog -or !$hasConfig) {
            $volume = & docker volume ls --filter "name=^$($project)_nba-db$" --format '{{.Name}}'
            if ($LASTEXITCODE -ne 0) { throw 'Could not inspect the local MariaDB volume.' }
            if ($volume -and !$hasConfig) { throw "The $project database already exists. Restore $config or choose a new -Profile." }
            if ($volume -and !$hasCatalog) { throw "The $project database already exists. Restore $catalog or choose a new -Profile." }
        }
        if (!$hasCatalog) {
            if ($Mode -ne 'Real') { throw "Catalog missing: $catalog. Restore it from the project archive." }
            Prepare-RealCatalog
        }
        Invoke-Checked $gradle @('--console=plain', 'bootJar')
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

    Invoke-Checked docker ($compose + @('up', '-d', '--wait', 'db'))
    Write-Host "NBA GM ($Mode) at http://localhost:8080. Press Ctrl+C to stop Java."
    Invoke-Checked $java @('-jar', $jar)
} finally {
    foreach ($key in $original.Keys) {
        [Environment]::SetEnvironmentVariable($key, $original[$key], 'Process')
    }
    Pop-Location
}
