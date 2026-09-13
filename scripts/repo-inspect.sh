#!/usr/bin/env bash
# scripts/repo-inspect.sh - Automated Repository Inspection & Preflight Audit
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

echo "========================================================"
echo "          CareFlow AI — Repository Inspection           "
echo "========================================================"
echo "Timestamp : $(date -u +"%Y-%m-%dT%H:%M:%SZ")"
echo "Directory : $REPO_ROOT"
echo "Git Branch: $(git rev-parse --abbrev-ref HEAD 2>/dev/null || echo 'uninitialized')"
echo ""

# 1. Directory Structure Snapshot
echo "--- 1. Directory Structure ---"
find . -maxdepth 3 -not -path '*/.*' -not -path './target*' -not -path './node_modules*' | sort
echo ""

# 2. Build Scripts & Package Verification
echo "--- 2. Build Tooling & Compilation Status ---"
if [ -f "backend/pom.xml" ]; then
    echo "[Backend] Found backend/pom.xml"
    if command -v mvn &> /dev/null; then
        echo "[Backend] Running compilation check (mvn clean compile)..."
        (cd backend && mvn -q -DskipTests=true -DskipITs=true compile) && echo "[Backend] Compilation SUCCESS" || echo "[Backend] Compilation FAILED"
    else
        echo "[Backend] WARN: mvn not found in PATH"
    fi
elif [ -f "pom.xml" ]; then
    echo "[Backend] Found root pom.xml"
    if command -v mvn &> /dev/null; then
        echo "[Backend] Running compilation check (mvn clean compile)..."
        mvn -q -DskipTests=true -DskipITs=true compile && echo "[Backend] Compilation SUCCESS" || echo "[Backend] Compilation FAILED"
    else
        echo "[Backend] WARN: mvn not found in PATH"
    fi
else
    echo "[Backend] No pom.xml detected (Preflight Greenfield State)"
fi

if [ -f "frontend/package.json" ]; then
    echo "[Frontend] Found frontend/package.json"
elif [ -f "package.json" ]; then
    echo "[Frontend] Found root package.json"
else
    echo "[Frontend] No package.json detected (Preflight Greenfield State)"
fi
echo ""

# 3. Database Migrations
echo "--- 3. Database Migrations ---"
MIGRATION_DIRS=("backend/src/main/resources/db/migration" "db/migration" "src/main/resources/db/migration")
FOUND_MIGRATIONS=0
for mdir in "${MIGRATION_DIRS[@]}"; do
    if [ -d "$mdir" ]; then
        echo "Found migration directory: $mdir"
        ls -la "$mdir"
        FOUND_MIGRATIONS=1
    fi
done
if [ $FOUND_MIGRATIONS -eq 0 ]; then
    echo "No database migrations found in repository."
fi
echo ""

# 4. Docker Compose Services
echo "--- 4. Docker Compose Services ---"
if [ -f "docker-compose.yml" ]; then
    echo "Found docker-compose.yml. Defined services:"
    grep -E '^\s{2}[a-zA-Z0-9_-]+:' docker-compose.yml || true
else
    echo "No docker-compose.yml detected."
fi
echo ""

# 5. Expected Environment Variables
echo "--- 5. Expected Environment Variables (.env.example) ---"
if [ -f ".env.example" ]; then
    echo "Found .env.example keys:"
    grep -v '^#' .env.example | grep '=' | cut -d '=' -f 1 || true
else
    echo "No .env.example detected."
fi
echo ""

# 6. Entity & Package Discovery
echo "--- 6. Package & Entity Discovery ---"
JAVA_ENTITIES=$(find . -name "*.java" -not -path '*/.*' -exec grep -l "@Entity" {} + 2>/dev/null || true)
if [ -n "$JAVA_ENTITIES" ]; then
    echo "Discovered JPA Entities:"
    echo "$JAVA_ENTITIES"
else
    echo "No @Entity classes discovered in repository."
fi

echo ""
echo "========================================================"
echo "          Inspection Completed Successfully             "
echo "========================================================"
