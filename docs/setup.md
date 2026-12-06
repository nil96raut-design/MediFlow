# MediFlow AI — Setup, Environment & Deployment Guide

This guide covers environment configuration, local development execution, production builds, and Docker Compose deployment for **MediFlow AI**.

---

## 1. Prerequisites

- **Docker Compose Deployment:** Docker Engine + Docker Compose v2 (`docker compose`)
- **Local Development / Tests:**
  - Java **21+** (`java -version`) and Maven **3.9+** (`mvn -version`)
  - Node.js **20+** / **22+** (`node -v`) and npm (`npm -v`)
  - Optional: Local MySQL **8.x** server if using the `local` Spring profile

---

## 2. Environment Variables (`.env`)

No database passwords, JWT signing keys, HMAC keys, or user passwords are stored in version control.

1. Copy the template:
   ```bash
   cp .env.example .env
   ```
2. Replace every `CHANGE_ME_...` entry in `.env`:

| Variable | Required In | Purpose |
| :--- | :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | Local / Docker | `local`, `docker`, or `embedded` |
| `SERVER_PORT` | All | Backend HTTP port (default `8080`; use e.g. `8085` if `8080` is occupied) |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD` | `docker`, `local` | MySQL 8 datasource & container credentials |
| `JWT_SECRET` | `docker`, `local` | Minimum 32-character secret key for HS256 JWT signing (`JwtService` fails fast if blank outside `embedded`/`test`) |
| `QR_HMAC_SECRET` | `docker`, `local` | Minimum 32-character secret key for HMAC-SHA256 dispatch verification |
| `CORS_ALLOWED_ORIGINS` | All | Comma-separated allowed browser origins (`http://localhost:3000,http://localhost:5173`) |
| `MEDIFLOW_DEMO_ENABLED` | All | Enable/disable deterministic startup demo dataset (`true`/`false`) |
| `DEMO_USER_PASSWORD` | Demo startup | Password hashed for the 8 synthetic hackathon user accounts when seeding an empty database |
| `VITE_DEMO_USER_PASSWORD` | Optional dev UI | Unset by default; if set in untracked `frontend/.env.local`, enables one-click sidebar role switching during a live presentation |

> Note: In `embedded` and `test` profiles only, if `JWT_SECRET` or `QR_HMAC_SECRET` are omitted, MediFlow AI generates ephemeral in-memory 256-bit keys at JVM startup so automated tests require zero committed secrets.

---

## 3. Running with Docker Compose (Full MySQL 8 + Backend + Nginx Stack)

From the repository root:

```bash
docker compose --env-file .env up --build -d
```

Or from `infra/`:

```bash
docker compose -f infra/docker-compose.yml --env-file .env up --build -d
```

Verify container health:
```bash
docker compose ps
```

- **Frontend (Nginx serving Vite production build + reverse proxy `/api/` & `/actuator/`):** `http://localhost:3000`
- **Backend API & Actuator:** `http://localhost:8080/api/v1/health` and `http://localhost:8080/actuator/health`

---

## 4. Running Locally Without Docker (`embedded` or `local` Profile)

### Option A — Local MySQL 8 (`local` profile, default)
Ensure MySQL 8 is running and export credentials + signing keys (`DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `QR_HMAC_SECRET`, `DEMO_USER_PASSWORD`):

```powershell
cd backend
mvn spring-boot:run
```

### Option B — Zero-Dependency In-Memory MySQL-Mode Fallback (`embedded` profile)
Ideal when local MySQL credentials are unavailable or port `8080` is occupied:

```powershell
cd backend
$env:SPRING_PROFILES_ACTIVE = "embedded"
$env:SERVER_PORT = "8085"
$env:DEMO_USER_PASSWORD = "YourDemoPassword#2026"
mvn spring-boot:run
```

Start the frontend development server against the backend:

```powershell
cd frontend
npm install
$env:VITE_PROXY_TARGET = "http://localhost:8085"
npm run dev
```

Verify health:
- `GET http://localhost:8085/api/v1/health` → `200 OK` (`databaseStatus: "UP"`)
- `GET http://localhost:5173` → Vite React SPA

---

## 5. Production Builds

**Backend Executable JAR:**
```bash
cd backend
mvn clean package
# Produces backend/target/mediflow-backend-0.1.0-SNAPSHOT.jar
```

**Frontend Static Bundle:**
```bash
cd frontend
npm ci
npm run build
# Runs strict `tsc -b` + Vite production build into frontend/dist/
```
