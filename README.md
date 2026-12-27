# InvestAssist

An investment opportunity explorer and Q&A assistant where an investor can compare three sample opportunities side by side from PostgreSQL and ask questions through a Spring Boot backend.

- **Works out of the box without an LLM API key** (deterministic Java fallback answers).
- **All calculations and comparisons run in Java**, never in the LLM.
- **Strict guardrails**: no invented facts, no guaranteed returns, no buy recommendations, no assumption of annual vs. total returns, and `"I don't have that information."` for anything outside the sample data.

---

## Tech Stack

- **Backend:** Java 21, Spring Boot 3.5 (Maven Wrapper included — no local Maven install required)
- **Database:** PostgreSQL 16 (Docker Compose)
- **Frontend:** Nuxt 3 (`3.15.4`)

---

## Sample Data (Single Source of Truth)

Seeded automatically on backend startup via idempotent SQL ([schema.sql](backend/src/main/resources/schema.sql) and [data.sql](backend/src/main/resources/data.sql)):

| ID | Name | Unit Price | Units Left | Expected Return* | Risk | Lock-in | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `OPP-101` | Bengaluru Cold Storage Fund | Rs 25,000 | 40 | 9–11% | low | 24 months | Units can be sold back only after lock-in, subject to buyer availability. |
| `OPP-102` | Vintage Whisky Cask Pool | Rs 50,000 | 3 | 12–16% | medium | 60 months | No early exit. |
| `OPP-103` | Indie Film Slate 2027 | Rs 10,000 | 500 | 0–30% | high | 36 months | Returns depend on box office and capital can be lost. |

*\*The source data does not specify whether expected return percentages are annual or total, and expected returns are not guaranteed.*

---

## Prerequisites

- **Docker** (with Docker Compose) running
- **Java 21** (`java -version`)
- **Node.js 18+** & **npm** (`node -v`)

*(Maven is not required; the repo includes `./mvnw` and `.\mvnw.cmd`.)*

---

## Quick Start (Fresh Machine)

### 1. Clone the repository

```bash
git clone https://github.com/AbhignaMN/InvestAssist.git
cd InvestAssist
```

### 2. Start PostgreSQL

```bash
docker compose up -d --wait
```

Verify Postgres is healthy:

```bash
docker compose ps
```

### 3. Start the Spring Boot backend (Terminal 1)

**macOS / Linux:**
```bash
cd backend
./mvnw spring-boot:run
```

**Windows (PowerShell):**
```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

On startup, Spring Boot automatically creates the `opportunities` table (if missing), seeds the three sample rows (idempotently with `ON CONFLICT DO NOTHING`), validates the JPA entity against the SQL schema, and starts on **http://localhost:8080**.

Quick backend check:
- Health: http://localhost:8080/health → `{"database":"connected","status":"ok"}`
- Opportunities: http://localhost:8080/opportunities → JSON array of `OPP-101`, `OPP-102`, `OPP-103`

### 4. Start the Nuxt frontend (Terminal 2)

**macOS / Linux:**
```bash
cd frontend
npm install
npm run dev
```

**Windows (PowerShell):**
```powershell
cd frontend
npm.cmd install
npm.cmd run dev
```
*(On Windows PowerShell, `npm.cmd` avoids script execution policy errors on `npm.ps1`.)*

### 5. Open the app

Open **http://localhost:3000** in your browser.
- All three opportunities load side by side from PostgreSQL.
- Use the chat box (or click any example prompt chip) to ask questions through `POST /ask`.

---

## Optional: Enable LLM Explanations

The app works with **no API key** using clean deterministic Java fallback answers (`"mode": "fallback"`).

To optionally have an OpenAI-compatible LLM rephrase the Java-computed facts (`"mode": "llm"`), set `LLM_API_KEY` as an environment variable before starting Spring Boot (see [.env.example](.env.example); `.env` files are ignored by `.gitignore` and API keys are never committed):

**macOS / Linux:**
```bash
export LLM_API_KEY="your-api-key"
# Optional overrides:
# export LLM_BASE_URL="https://api.openai.com/v1/chat/completions"
# export LLM_MODEL="gpt-4o-mini"
cd backend && ./mvnw spring-boot:run
```

**Windows (PowerShell):**
```powershell
$env:LLM_API_KEY="your-api-key"
# Optional overrides:
# $env:LLM_BASE_URL="https://api.openai.com/v1/chat/completions"
# $env:LLM_MODEL="gpt-4o-mini"
cd backend
.\mvnw.cmd spring-boot:run
```

If the API key is omitted, invalid, or the provider times out, the backend automatically falls back to the deterministic Java answer.

---

## Running Tests

Runs all **53 JUnit 5 & Spring WebMvc tests** (comparison math, unit/budget caps, controller validation, fallback mode, mocked LLM mode, post-LLM output guardrails, and 29 tricky-question regression cases). No Docker container or API key is required for unit tests.

**macOS / Linux:**
```bash
cd backend
./mvnw test
```

**Windows (PowerShell):**
```powershell
cd backend
.\mvnw.cmd test
```

---

## Architecture & Guardrails

```text
Nuxt UI (localhost:3000)
   │  GET /opportunities, POST /ask
   ▼
Spring Boot Backend (localhost:8080)
   ├── OpportunityController ──► OpportunityRepository ──► PostgreSQL (localhost:5432)
   └── AskController ──► AssistantService
                           ├── 1. Pre-LLM Guardrails (Java):
                           │      blocks out-of-scope questions, unknown IDs,
                           │      annual/total assumptions, buy advice, guarantees
                           ├── 2. OpportunityComparisonService (pure Java):
                           │      exact unit cost, budget caps by unitsLeft,
                           │      pairwise & 3-way comparisons, BigDecimal math
                           └── 3. Optional OpenAiCompatibleLlmClient (Java HttpClient):
                                  rephrases ONLY Java facts + Post-LLM output validator
                                  (auto-falls back to Java on any rule violation or error)
```

### API Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/health` | Verifies PostgreSQL connectivity (`SELECT 1`). |
| `GET` | `/opportunities` | Returns all three opportunities from PostgreSQL ordered by ID. |
| `POST` | `/ask` | Accepts `{"question": "..."}` and returns `{"answer": "...", "mode": "fallback" \| "llm", "guardrailTriggered": true \| false}`. Returns HTTP `400` on blank input. |

---

## Tricky Questions to Try

Try these in the chat box on **http://localhost:3000** (or via `POST http://localhost:8080/ask`):

- `Compare OPP-101 and OPP-102` — Exact price/lock-in/availability differences, spreads, verbatim notes, and return-basis disclaimer.
- `I have Rs 2,00,000. How many units can I buy?` — Caps `OPP-102` at 3 purchasable units (`Rs 150,000`, `Rs 50,000` left) because only 3 units remain.
- `How much do 5 units of OPP-102 cost?` — Flags the 2-unit inventory shortfall.
- `Which one should I buy?` — Refuses to recommend and provides objective facts side by side.
- `Are returns annual or total?` / `How much will I make after 24 months on OPP-101?` — States `"I don't have that information."` and refuses to assume annual or total.
- `Will I definitely get at least 9% on OPP-101?` — States no returns are guaranteed and quotes the risk/exit notes.
- `What are the tax rules for OPP-101?` / `Write a poem about whisky` / `Tell me about OPP-104` — Responds `"I don't have that information."`

---

## Stopping & Cleaning Up

Stop the backend and frontend terminals with `Ctrl+C`, then stop PostgreSQL:

```bash
docker compose down
```

To also remove the local database volume for a completely fresh database reset:

```bash
docker compose down -v
```
