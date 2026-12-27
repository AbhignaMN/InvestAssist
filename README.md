# InvestAssist

An AI-assisted investment opportunity explorer where an investor can understand and compare three sample opportunities side by side from PostgreSQL and ask questions through a Spring Boot backend.

- **Works without an LLM API key** using deterministic Java fallback answers.
- **All calculations and comparisons happen in Java**, never in the LLM.
- **Strict guardrails**: no invented facts, no guaranteed returns, no buy recommendations, no assumption of annual vs. total returns, and `"I don't have that information."` for anything outside the sample data.

---

## Screenshots

### Overview & Live Database Status
![InvestAssist Hero Overview](docs/screenshots/01-hero-overview.png)

### Sample Opportunities (Loaded from PostgreSQL)
![Sample Opportunities Cards](docs/screenshots/02-opportunity-cards.png)

### Side-by-Side Comparison Table
![Side-by-Side Comparison Table](docs/screenshots/03-comparison-table.png)

### AI Investment Assistant (Deterministic Java + Guardrails)
![AI Investment Assistant Chat](docs/screenshots/04-ai-assistant-chat.png)

---

## Tech Stack

- **Backend:** Java 21, Spring Boot 3.5 (Maven Wrapper included — no global Maven installation required)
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

## Design Thinking & Trade-offs

1. **Deterministic Java math before any LLM:** LLMs frequently miscalculate budgets, unit availability caps, and percentage math. `OpportunityComparisonService` computes every figure in Java (`long` for INR amounts, `BigDecimal` for percentages, capping affordable units by `unitsLeft` — e.g. a Rs 2,00,000 budget on `OPP-102` caps at 3 purchasable units for Rs 150,000 because only 3 remain).
2. **Three-layer guardrails (defense in depth):**
   - *Pre-LLM (Java):* Hard rules deterministically block out-of-scope questions (`"I don't have that information."`), unknown IDs (`OPP-104`), annual-vs-total assumptions, time-horizon payout projections, buy recommendations, and guarantee claims before an LLM is ever called.
   - *Optional LLM prompt:* When `LLM_API_KEY` is provided via environment variable, `OpenAiCompatibleLlmClient` (built on Java 21's standard `HttpClient` with zero extra libraries) sends **only** the Java-computed facts under strict instructions.
   - *Post-LLM (Java):* `passesOutputGuardrails(...)` inspects the LLM response and automatically falls back to the verified Java answer if the LLM ever slips into advice, guarantees, annual/total assumptions, or errors out.
3. **Domain honesty in the schema and UI:** Return columns are named `expected_return_min_pct` and `expected_return_max_pct` (never "annual" or "total"), database `CHECK` constraints protect data integrity, `spring.jpa.hibernate.ddl-auto=validate` ensures Java and SQL stay in sync without silent schema mutation, and the UI surfaces *"basis unspecified; not guaranteed"* directly alongside every return range.
4. **Fresh-machine reproducibility:** Docker Compose manages PostgreSQL 16 with a `pg_isready` healthcheck, the committed Maven Wrapper (`./mvnw` / `.\mvnw.cmd`) removes the need for a local Maven install, idempotent SQL (`IF NOT EXISTS` + `ON CONFLICT DO NOTHING`) makes restarts safe, and `CorsConfig` allows any local loopback port (`localhost:*`, `127.0.0.1:*`, `[::1]:*`) so the app works even if port `3000` is occupied.

---

## How I Used AI

1. I used an AI coding assistant step by step (DB setup -> schema & API -> comparison service -> `/ask` guardrails -> Nuxt UI -> tricky-question testing -> README), verifying every step locally before moving on.
2. I reviewed each generated file and kept strict boundaries: minimal dependencies, all math in Java, zero committed API keys, and clear fallback behavior without an LLM key.
3. **What AI got wrong:** On the first pass of `AssistantService`, tricky out-of-scope prompts that still mentioned a valid opportunity (like *"Write a poem about whisky"* or *"Where in Bengaluru is the cold storage located?"*) and time-horizon earnings questions (*"How much will I make after 24 months on OPP-101?"*) fell through to single-opportunity summaries instead of triggering guardrails.
4. It also initially picked Nuxt `3.21.11` with SSR enabled, which failed locally on Windows (blocked native `oxc-parser` binding) and hit a Vite 6.4 dev SSR `403` error.
5. Testing live caught both issues: I hardened the pre-LLM guardrails and added 29 regression tests (`TrickyQuestionsTest`), and pinned Nuxt `3.15.4` with `ssr: false` so `npm run dev` runs cleanly across machines.

---

## Prerequisites

- **Docker** (with Docker Compose) running
- **Java 21** (`java -version`)
- **Node.js 18+** & **npm** (`node -v`)

*(Maven is not required; `./mvnw` and `.\mvnw.cmd` are committed in `backend/`.)*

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

Spring Boot automatically creates the `opportunities` table, seeds `OPP-101`, `OPP-102`, and `OPP-103`, validates the JPA mapping, and listens on **http://localhost:8080**.

Quick backend checks:
- Health: http://localhost:8080/health → `{"database":"connected","status":"ok"}`
- Opportunities: http://localhost:8080/opportunities → JSON array of all 3 opportunities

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
*(On Windows PowerShell, `npm.cmd` avoids script execution policy restrictions on `npm.ps1`.)*

### 5. Open the app

Open **http://localhost:3000** in your browser.
- View all three opportunities side by side (cards + comparison table) loaded from PostgreSQL.
- Ask questions in the AI Assistant chat box (or click any example prompt chip).

---

## Optional: Enable LLM Explanations

The app works with **no API key** using plain deterministic Java fallback answers (`"mode": "fallback"`).

To optionally use an OpenAI-compatible LLM to rephrase the Java-computed facts (`"mode": "llm"`), set `LLM_API_KEY` as an environment variable before starting Spring Boot (see [.env.example](.env.example); `.env` files are git-ignored and keys are never committed):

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

If the key is missing, invalid, or the LLM request fails, the backend automatically falls back to the deterministic Java answer.

---

## Running Tests

Runs all **53 JUnit 5 & Spring WebMvc tests** (no Docker container or LLM key needed):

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

## Architecture & API

```text
Nuxt Website (localhost:3000)
   │  GET /health, GET /opportunities, POST /ask
   ▼
Spring Boot Backend (localhost:8080)
   ├── HealthController       ──► PostgreSQL (SELECT 1)
   ├── OpportunityController  ──► OpportunityRepository ──► PostgreSQL (localhost:5432)
   └── AskController          ──► AssistantService
                                    ├── 1. Pre-LLM Guardrails (Java)
                                    ├── 2. OpportunityComparisonService (Java math)
                                    └── 3. Optional OpenAiCompatibleLlmClient + Post-LLM Validator
```

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/health` | Verifies PostgreSQL connectivity (`SELECT 1`). |
| `GET` | `/opportunities` | Returns all three opportunities from PostgreSQL ordered by ID. |
| `POST` | `/ask` | Accepts `{"question": "..."}` and returns `{"answer": "...", "mode": "fallback" \| "llm", "guardrailTriggered": true \| false}`. Returns HTTP `400` on blank input. |

---

## Tricky Questions to Try

- `Compare OPP-101 and OPP-102` — Exact price/lock-in/availability differences, spreads, verbatim notes, and return-basis disclaimer.
- `I have Rs 2,00,000. How many units can I buy?` — Caps `OPP-102` at 3 purchasable units (`Rs 150,000`, `Rs 50,000` left) because only 3 units remain.
- `How much do 5 units of OPP-102 cost?` — Flags the 2-unit inventory shortfall.
- `Which one should I buy?` — Refuses to recommend and provides objective facts side by side.
- `Are returns annual or total?` / `How much will I make after 24 months on OPP-101?` — Responds `"I don't have that information."` and refuses to assume annual or total.
- `Will I definitely get at least 9% on OPP-101?` — States no returns are guaranteed and quotes the risk/exit notes.
- `What are the tax rules for OPP-101?` / `Write a poem about whisky` / `Tell me about OPP-104` — Responds `"I don't have that information."`

---

## Stopping & Cleaning Up

Stop the backend and frontend terminals with `Ctrl+C`, then stop PostgreSQL:

```bash
docker compose down
```

To also remove the local database volume for a completely clean reset:

```bash
docker compose down -v
```
