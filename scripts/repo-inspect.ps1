# scripts/repo-inspect.ps1 - Automated Repository Inspection & Preflight Audit (PowerShell)
$ErrorActionPreference = "Continue"

$RepoRoot = (Get-Item $PSScriptRoot).Parent.FullName
Set-Location $RepoRoot

Write-Host "========================================================" -ForegroundColor Cyan
Write-Host "          CareFlow AI -- Repository Inspection           " -ForegroundColor Cyan
Write-Host "========================================================" -ForegroundColor Cyan
Write-Host "Timestamp : $((Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ'))"
Write-Host "Directory : $RepoRoot"
$branch = git rev-parse --abbrev-ref HEAD 2>$null
if (-not $branch) { $branch = "uninitialized" }
Write-Host "Git Branch: $branch"
Write-Host ""

# 1. Directory Structure Snapshot
Write-Host "--- 1. Directory Structure ---" -ForegroundColor Yellow
Get-ChildItem -Path $RepoRoot -Recurse -Depth 3 | Where-Object { $_.FullName -notmatch '\\\.git($|\\)' -and $_.FullName -notmatch '\\target($|\\)' -and $_.FullName -notmatch '\\node_modules($|\\)' } | ForEach-Object {
    $_.FullName.Substring($RepoRoot.Length)
}
Write-Host ""

# 2. Build Tooling & Compilation Status
Write-Host "--- 2. Build Tooling and Compilation Status ---" -ForegroundColor Yellow
if (Test-Path "backend/pom.xml") {
    Write-Host "[Backend] Found backend/pom.xml" -ForegroundColor Green
    if (Get-Command mvn -ErrorAction SilentlyContinue) {
        Write-Host "[Backend] Running compilation check (mvn clean compile)..."
        Push-Location backend
        mvn -q -DskipTests=true -DskipITs=true compile
        if ($LASTEXITCODE -eq 0) {
            Write-Host "[Backend] Compilation SUCCESS" -ForegroundColor Green
        } else {
            Write-Host "[Backend] Compilation FAILED" -ForegroundColor Red
        }
        Pop-Location
    } else {
        Write-Host "[Backend] WARN: mvn not found in PATH" -ForegroundColor Yellow
    }
} elseif (Test-Path "pom.xml") {
    Write-Host "[Backend] Found root pom.xml" -ForegroundColor Green
    if (Get-Command mvn -ErrorAction SilentlyContinue) {
        Write-Host "[Backend] Running compilation check (mvn clean compile)..."
        mvn -q -DskipTests=true -DskipITs=true compile
        if ($LASTEXITCODE -eq 0) {
            Write-Host "[Backend] Compilation SUCCESS" -ForegroundColor Green
        } else {
            Write-Host "[Backend] Compilation FAILED" -ForegroundColor Red
        }
    } else {
        Write-Host "[Backend] WARN: mvn not found in PATH" -ForegroundColor Yellow
    }
} else {
    Write-Host "[Backend] No pom.xml detected (Preflight Greenfield State)" -ForegroundColor Gray
}

if (Test-Path "frontend/package.json") {
    Write-Host "[Frontend] Found frontend/package.json" -ForegroundColor Green
} elseif (Test-Path "package.json") {
    Write-Host "[Frontend] Found root package.json" -ForegroundColor Green
} else {
    Write-Host "[Frontend] No package.json detected (Preflight Greenfield State)" -ForegroundColor Gray
}
Write-Host ""

# 3. Database Migrations
Write-Host "--- 3. Database Migrations ---" -ForegroundColor Yellow
$migrationDirs = @("backend/src/main/resources/db/migration", "db/migration", "src/main/resources/db/migration")
$foundMigrations = $false
foreach ($mdir in $migrationDirs) {
    if (Test-Path $mdir) {
        Write-Host "Found migration directory: $mdir" -ForegroundColor Green
        Get-ChildItem -Path $mdir | Select-Object Name, Length, LastWriteTime
        $foundMigrations = $true
    }
}
if (-not $foundMigrations) {
    Write-Host "No database migrations found in repository." -ForegroundColor Gray
}
Write-Host ""

# 4. Docker Compose Services
Write-Host "--- 4. Docker Compose Services ---" -ForegroundColor Yellow
if (Test-Path "docker-compose.yml") {
    Write-Host "Found docker-compose.yml. Defined services:" -ForegroundColor Green
    Select-String -Path "docker-compose.yml" -Pattern '^\s{2}[a-zA-Z0-9_-]+:' | ForEach-Object { $_.Line.Trim() }
} else {
    Write-Host "No docker-compose.yml detected." -ForegroundColor Gray
}
Write-Host ""

# 5. Expected Environment Variables
Write-Host "--- 5. Expected Environment Variables (.env.example) ---" -ForegroundColor Yellow
if (Test-Path ".env.example") {
    Write-Host "Found .env.example keys:" -ForegroundColor Green
    Get-Content ".env.example" | Where-Object { $_ -notmatch '^\s*#' -and $_ -match '=' } | ForEach-Object { ($_ -split '=')[0].Trim() }
} else {
    Write-Host "No .env.example detected." -ForegroundColor Gray
}
Write-Host ""

# 6. Entity and Package Discovery
Write-Host "--- 6. Package and Entity Discovery ---" -ForegroundColor Yellow
$javaEntities = Get-ChildItem -Path $RepoRoot -Recurse -Filter "*.java" | Where-Object { $_.FullName -notmatch '\\\.git($|\\)' -and $_.FullName -notmatch '\\target($|\\)' } | Select-String -Pattern "@Entity"
if ($javaEntities) {
    Write-Host "Discovered JPA Entities:" -ForegroundColor Green
    $javaEntities | Select-Object -ExpandProperty Path -Unique
} else {
    Write-Host "No @Entity classes discovered in repository." -ForegroundColor Gray
}

Write-Host ""
Write-Host "========================================================" -ForegroundColor Cyan
Write-Host "          Inspection Completed Successfully             " -ForegroundColor Cyan
Write-Host "========================================================" -ForegroundColor Cyan
