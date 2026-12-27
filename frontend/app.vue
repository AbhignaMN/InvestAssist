<script setup lang="ts">
interface Opportunity {
  id: string
  name: string
  unitPriceInr: number
  unitsLeft: number
  expectedReturnMinPct: number
  expectedReturnMaxPct: number
  riskLevel: 'low' | 'medium' | 'high' | string
  lockInMonths: number
  notes: string
}

interface HealthResponse {
  status: string
  database: string
}

interface AskResponse {
  answer: string
  mode: 'fallback' | 'llm' | string
  guardrailTriggered: boolean
}

interface ChatMessage {
  id: number
  role: 'user' | 'assistant'
  text: string
  mode?: string
  guardrailTriggered?: boolean
}

const config = useRuntimeConfig()
const apiBase = config.public.apiBase

const opportunities = ref<Opportunity[]>([])
const loadingOpportunities = ref(true)
const opportunitiesError = ref('')
const dbStatus = ref<'checking' | 'connected' | 'offline'>('checking')

const question = ref('')
const asking = ref(false)
const askError = ref('')
const messages = ref<ChatMessage[]>([])
const chatInputRef = ref<HTMLInputElement | null>(null)
const chatSectionRef = ref<HTMLElement | null>(null)
let nextMessageId = 1

const sampleQuestions = [
  'Compare all three opportunities',
  'Compare OPP-101 and OPP-102',
  'I have Rs 2,00,000. How many units can I buy?',
  'How much do 5 units of OPP-102 cost?',
  'Which one should I buy?',
  'Are returns annual or total?',
  'What are the tax rules for OPP-101?'
]

async function checkHealth() {
  dbStatus.value = 'checking'
  try {
    const res = await $fetch<HealthResponse>(`${apiBase}/health`)
    dbStatus.value = res.status === 'ok' && res.database === 'connected' ? 'connected' : 'offline'
  } catch {
    dbStatus.value = 'offline'
  }
}

async function fetchOpportunities() {
  loadingOpportunities.value = true
  opportunitiesError.value = ''
  try {
    opportunities.value = await $fetch<Opportunity[]>(`${apiBase}/opportunities`)
    dbStatus.value = 'connected'
  } catch (err: any) {
    dbStatus.value = 'offline'
    opportunitiesError.value =
      err?.data?.error ||
      `Could not load opportunities from ${apiBase}/opportunities. Please make sure PostgreSQL and the Spring Boot backend are running.`
  } finally {
    loadingOpportunities.value = false
  }
}

async function refreshAll() {
  await Promise.all([checkHealth(), fetchOpportunities()])
}

function askAboutOpportunity(opp: Opportunity) {
  submitQuestion(`Tell me about ${opp.id}`)
  chatSectionRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

async function submitQuestion(customQuestion?: string) {
  const trimmed = (customQuestion ?? question.value).trim()
  askError.value = ''

  if (!trimmed) {
    askError.value = 'Please enter a question before submitting.'
    return
  }

  messages.value.push({
    id: nextMessageId++,
    role: 'user',
    text: trimmed
  })

  if (!customQuestion) {
    question.value = ''
  }

  asking.value = true
  try {
    const response = await $fetch<AskResponse>(`${apiBase}/ask`, {
      method: 'POST',
      body: { question: trimmed }
    })

    messages.value.push({
      id: nextMessageId++,
      role: 'assistant',
      text: response.answer,
      mode: response.mode,
      guardrailTriggered: response.guardrailTriggered
    })
  } catch (err: any) {
    const backendMessage = err?.data?.error
    askError.value =
      backendMessage ||
      `Unable to reach the assistant at ${apiBase}/ask. Please make sure the Spring Boot backend is running.`
  } finally {
    asking.value = false
    nextTick(() => chatInputRef.value?.focus())
  }
}

function clearChat() {
  messages.value = []
  askError.value = ''
}

function formatInr(amount: number): string {
  return `Rs ${amount.toLocaleString('en-US')}`
}

function riskBadgeClass(risk: string): string {
  const normalized = risk.toLowerCase()
  if (normalized === 'low') return 'badge-low'
  if (normalized === 'medium') return 'badge-medium'
  return 'badge-high'
}

onMounted(() => {
  refreshAll()
})
</script>

<template>
  <div class="site">
    <!-- Top Navigation Bar -->
    <nav class="navbar">
      <div class="container nav-inner">
        <a href="#top" class="brand">
          <span class="brand-mark" aria-hidden="true">IA</span>
          <span class="brand-text">
            <strong>InvestAssist</strong>
            <small>Sample Opportunity Explorer</small>
          </span>
        </a>

        <div class="nav-links">
          <a href="#opportunities">Opportunities</a>
          <a href="#comparison-table">Comparison</a>
          <a href="#assistant">AI Assistant</a>
        </div>

        <div
          class="status-pill"
          :class="{
            'pill-ok': dbStatus === 'connected',
            'pill-err': dbStatus === 'offline',
            'pill-wait': dbStatus === 'checking'
          }"
        >
          <span class="status-dot" />
          <span v-if="dbStatus === 'connected'">Database connected</span>
          <span v-else-if="dbStatus === 'offline'">Backend offline</span>
          <span v-else>Connecting...</span>
        </div>
      </div>
    </nav>

    <!-- Hero Section -->
    <header id="top" class="hero">
      <div class="container hero-inner">
        <div class="hero-copy">
          <span class="eyebrow">Investor Comparison Tool</span>
          <h1>Understand &amp; compare sample opportunities clearly</h1>
          <p class="hero-lead">
            Review all three sample opportunities side by side directly from PostgreSQL and ask
            questions powered by deterministic Java calculations and strict guardrails.
          </p>
        </div>

        <div class="disclosure-card">
          <strong>Important disclosure</strong>
          <p>
            All facts come strictly from the three sample records in PostgreSQL. Expected return
            percentages are <strong>not guaranteed</strong>, and the data does <strong>not</strong>
            specify whether returns are annual or total. This tool does not provide investment advice.
          </p>
        </div>
      </div>
    </header>

    <main class="container main-content">
      <!-- Side-by-Side Opportunity Cards -->
      <section id="opportunities" class="section" aria-labelledby="opportunities-heading">
        <div class="section-header">
          <div>
            <h2 id="opportunities-heading">Sample Opportunities</h2>
            <p class="section-sub">Loaded live from PostgreSQL via <code>GET /opportunities</code></p>
          </div>
          <button
            type="button"
            class="btn-secondary"
            :disabled="loadingOpportunities"
            @click="refreshAll"
          >
            {{ loadingOpportunities ? 'Refreshing...' : 'Refresh Data' }}
          </button>
        </div>

        <div v-if="loadingOpportunities" class="status-box status-loading" role="status">
          Loading opportunities from the database...
        </div>

        <div v-else-if="opportunitiesError" class="status-box status-error" role="alert">
          <p>{{ opportunitiesError }}</p>
          <button type="button" class="btn-primary" @click="refreshAll">Retry Connection</button>
        </div>

        <div v-else-if="opportunities.length === 0" class="status-box status-loading">
          No opportunities found in the database.
        </div>

        <div v-else class="card-grid">
          <article v-for="opp in opportunities" :key="opp.id" class="card">
            <div class="card-header">
              <div class="card-badges">
                <span class="opp-id">{{ opp.id }}</span>
                <span v-if="opp.unitsLeft <= 5" class="scarcity-badge">
                  Only {{ opp.unitsLeft }} left
                </span>
              </div>
              <span class="risk-badge" :class="riskBadgeClass(opp.riskLevel)">
                {{ opp.riskLevel }} risk
              </span>
            </div>

            <h3 class="card-title">{{ opp.name }}</h3>

            <div class="price-block">
              <span class="price-value">{{ formatInr(opp.unitPriceInr) }}</span>
              <span class="price-unit">per unit</span>
            </div>

            <div class="metric-grid">
              <div class="metric-tile">
                <span class="tile-label">Expected Return</span>
                <strong class="tile-value">
                  {{ opp.expectedReturnMinPct }}–{{ opp.expectedReturnMaxPct }}%
                </strong>
                <span class="tile-hint">Basis unspecified</span>
              </div>

              <div class="metric-tile">
                <span class="tile-label">Lock-in Period</span>
                <strong class="tile-value">{{ opp.lockInMonths }} months</strong>
                <span class="tile-hint">&nbsp;</span>
              </div>

              <div class="metric-tile">
                <span class="tile-label">Units Left</span>
                <strong class="tile-value">{{ opp.unitsLeft }}</strong>
                <span class="tile-hint">Available now</span>
              </div>

              <div class="metric-tile">
                <span class="tile-label">Risk Level</span>
                <strong class="tile-value capitalize">{{ opp.riskLevel }}</strong>
                <span class="tile-hint">Not guaranteed</span>
              </div>
            </div>

            <div class="notes-box">
              <span class="notes-label">Exit &amp; Risk Notes</span>
              <p>{{ opp.notes }}</p>
            </div>

            <button
              type="button"
              class="card-action"
              :disabled="asking"
              @click="askAboutOpportunity(opp)"
            >
              Ask assistant about {{ opp.id }} →
            </button>
          </article>
        </div>
      </section>

      <!-- Side-by-Side Comparison Matrix -->
      <section
        v-if="!loadingOpportunities && !opportunitiesError && opportunities.length > 0"
        id="comparison-table"
        class="section"
        aria-labelledby="comparison-heading"
      >
        <div class="section-header">
          <div>
            <h2 id="comparison-heading">Side-by-Side Comparison</h2>
            <p class="section-sub">Quick scan of all fields from the source data</p>
          </div>
        </div>

        <div class="table-wrap">
          <table class="compare-table">
            <thead>
              <tr>
                <th>Attribute</th>
                <th v-for="opp in opportunities" :key="opp.id">
                  <span class="th-id">{{ opp.id }}</span>
                  <span class="th-name">{{ opp.name }}</span>
                </th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <th>Unit Price</th>
                <td v-for="opp in opportunities" :key="opp.id">
                  <strong>{{ formatInr(opp.unitPriceInr) }}</strong> / unit
                </td>
              </tr>
              <tr>
                <th>Units Left</th>
                <td v-for="opp in opportunities" :key="opp.id">{{ opp.unitsLeft }} units</td>
              </tr>
              <tr>
                <th>Expected Return*</th>
                <td v-for="opp in opportunities" :key="opp.id">
                  {{ opp.expectedReturnMinPct }}–{{ opp.expectedReturnMaxPct }}%
                </td>
              </tr>
              <tr>
                <th>Risk Level</th>
                <td v-for="opp in opportunities" :key="opp.id">
                  <span class="risk-badge" :class="riskBadgeClass(opp.riskLevel)">
                    {{ opp.riskLevel }}
                  </span>
                </td>
              </tr>
              <tr>
                <th>Lock-in Period</th>
                <td v-for="opp in opportunities" :key="opp.id">{{ opp.lockInMonths }} months</td>
              </tr>
              <tr>
                <th>Exit &amp; Risk Notes</th>
                <td v-for="opp in opportunities" :key="opp.id" class="notes-cell">
                  {{ opp.notes }}
                </td>
              </tr>
            </tbody>
          </table>
          <p class="table-footnote">
            *Expected returns are not guaranteed, and the source data does not state whether these
            percentages are annual or total.
          </p>
        </div>
      </section>

      <!-- AI Assistant Chat Section -->
      <section
        id="assistant"
        ref="chatSectionRef"
        class="section"
        aria-labelledby="chat-heading"
      >
        <div class="chat-panel">
          <div class="chat-header">
            <div>
              <h2 id="chat-heading">Ask the Investment Assistant</h2>
              <p class="section-sub">
                All math and comparisons run in Java (<code>POST /ask</code>). Works with or without an LLM API key.
              </p>
            </div>
            <button
              v-if="messages.length > 0"
              type="button"
              class="btn-ghost"
              @click="clearChat"
            >
              Clear chat
            </button>
          </div>

          <div class="sample-prompts">
            <span class="sample-label">Try a question:</span>
            <button
              v-for="sample in sampleQuestions"
              :key="sample"
              type="button"
              class="chip"
              :disabled="asking"
              @click="submitQuestion(sample)"
            >
              {{ sample }}
            </button>
          </div>

          <div class="chat-log" aria-live="polite">
            <div v-if="messages.length === 0" class="chat-empty">
              <strong>Start a conversation</strong>
              <p>
                Ask about unit costs, rupee budgets (e.g. Rs 2,00,000 or 1 lakh), lock-in periods,
                exit terms, or side-by-side differences. Out-of-scope questions and buy advice are
                guarded automatically.
              </p>
            </div>

            <div
              v-for="msg in messages"
              :key="msg.id"
              class="chat-message"
              :class="msg.role === 'user' ? 'msg-user' : 'msg-assistant'"
            >
              <div class="msg-meta">
                <strong>{{ msg.role === 'user' ? 'You' : 'InvestAssist' }}</strong>
                <span v-if="msg.role === 'assistant' && msg.mode" class="meta-pill">
                  {{ msg.mode === 'llm' ? 'LLM explained' : 'Deterministic Java' }}
                </span>
                <span
                  v-if="msg.role === 'assistant' && msg.guardrailTriggered"
                  class="meta-pill pill-guardrail"
                >
                  Guardrail active
                </span>
              </div>
              <p class="msg-text">{{ msg.text }}</p>
            </div>

            <div v-if="asking" class="status-box status-loading" role="status">
              Computing facts in Java and preparing your answer...
            </div>
          </div>

          <div v-if="askError" class="status-box status-error chat-error" role="alert">
            {{ askError }}
          </div>

          <form class="chat-form" @submit.prevent="submitQuestion()">
            <label for="question-input" class="sr-only">Ask a question about the opportunities</label>
            <input
              id="question-input"
              ref="chatInputRef"
              v-model="question"
              type="text"
              class="chat-input"
              placeholder="Ask about pricing, budget affordability, lock-in, risk, or comparisons..."
              :disabled="asking"
            />
            <button type="submit" class="btn-primary" :disabled="asking">
              {{ asking ? 'Asking...' : 'Ask' }}
            </button>
          </form>
        </div>
      </section>
    </main>

    <footer class="footer">
      <div class="container footer-inner">
        <span>InvestAssist · Sample Opportunity Comparison App</span>
        <span>Data source: PostgreSQL · Calculations: Java 21 / Spring Boot</span>
      </div>
    </footer>
  </div>
</template>

<style scoped>
:global(*) {
  box-sizing: border-box;
}

:global(html) {
  scroll-behavior: smooth;
}

:global(body) {
  margin: 0;
  font-family: 'Inter', -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Oxygen, Ubuntu, sans-serif;
  background-color: #f8fafc;
  color: #0f172a;
  line-height: 1.55;
  -webkit-font-smoothing: antialiased;
}

.site {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
}

.container {
  max-width: 1160px;
  margin: 0 auto;
  padding: 0 1.5rem;
}

/* Navbar */
.navbar {
  position: sticky;
  top: 0;
  z-index: 20;
  background: rgba(255, 255, 255, 0.94);
  backdrop-filter: blur(8px);
  border-bottom: 1px solid #e2e8f0;
}

.nav-inner {
  height: 64px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
}

.brand {
  display: flex;
  align-items: center;
  gap: 0.7rem;
  text-decoration: none;
  color: #0f172a;
}

.brand-mark {
  width: 36px;
  height: 36px;
  border-radius: 9px;
  background: linear-gradient(135deg, #0f172a 0%, #1d4ed8 100%);
  color: #ffffff;
  font-weight: 800;
  font-size: 0.9rem;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  letter-spacing: 0.02em;
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}

.brand-text strong {
  font-size: 1rem;
  font-weight: 700;
}

.brand-text small {
  font-size: 0.74rem;
  color: #64748b;
}

.nav-links {
  display: flex;
  align-items: center;
  gap: 1.5rem;
}

.nav-links a {
  text-decoration: none;
  color: #475569;
  font-size: 0.9rem;
  font-weight: 500;
}

.nav-links a:hover {
  color: #1d4ed8;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  font-size: 0.78rem;
  font-weight: 600;
  padding: 0.3rem 0.7rem;
  border-radius: 999px;
  border: 1px solid transparent;
}

.status-dot {
  width: 8px;
  height: 8px;
  border-radius: 999px;
}

.pill-ok {
  background: #f0fdf4;
  color: #166534;
  border-color: #bbf7d0;
}

.pill-ok .status-dot {
  background: #16a34a;
}

.pill-err {
  background: #fef2f2;
  color: #991b1b;
  border-color: #fecaca;
}

.pill-err .status-dot {
  background: #dc2626;
}

.pill-wait {
  background: #f1f5f9;
  color: #475569;
  border-color: #cbd5e1;
}

.pill-wait .status-dot {
  background: #64748b;
}

/* Hero */
.hero {
  background: linear-gradient(180deg, #0f172a 0%, #1e293b 100%);
  color: #f8fafc;
  padding: 2.5rem 0;
  margin-bottom: 2.25rem;
}

.hero-inner {
  display: grid;
  grid-template-columns: 1.45fr 1fr;
  gap: 2rem;
  align-items: center;
}

.eyebrow {
  display: inline-block;
  font-size: 0.76rem;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  color: #38bdf8;
  margin-bottom: 0.5rem;
}

.hero h1 {
  margin: 0 0 0.7rem;
  font-size: 2rem;
  line-height: 1.2;
  letter-spacing: -0.02em;
}

.hero-lead {
  margin: 0;
  color: #cbd5e1;
  font-size: 1rem;
  max-width: 58ch;
}

.disclosure-card {
  background: rgba(255, 255, 255, 0.07);
  border: 1px solid rgba(148, 163, 184, 0.28);
  border-radius: 12px;
  padding: 1.1rem 1.25rem;
}

.disclosure-card > strong {
  display: block;
  font-size: 0.85rem;
  color: #f8fafc;
  margin-bottom: 0.35rem;
}

.disclosure-card p {
  margin: 0;
  font-size: 0.85rem;
  color: #cbd5e1;
}

/* Main sections */
.main-content {
  flex: 1;
  width: 100%;
}

.section {
  margin-bottom: 2.5rem;
  scroll-margin-top: 84px;
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 1rem;
  margin-bottom: 1.1rem;
}

.section-header h2 {
  margin: 0;
  font-size: 1.35rem;
  letter-spacing: -0.01em;
  color: #0f172a;
}

.section-sub {
  margin: 0.2rem 0 0;
  font-size: 0.88rem;
  color: #64748b;
}

.section-sub code {
  background: #e2e8f0;
  color: #0f172a;
  padding: 0.1rem 0.35rem;
  border-radius: 4px;
  font-size: 0.82rem;
}

/* Cards */
.card-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 1.25rem;
}

.card {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  padding: 1.35rem;
  display: flex;
  flex-direction: column;
  box-shadow: 0 2px 6px rgba(15, 23, 42, 0.04);
  transition: box-shadow 0.15s ease, border-color 0.15s ease;
}

.card:hover {
  border-color: #cbd5e1;
  box-shadow: 0 8px 20px rgba(15, 23, 42, 0.07);
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 0.5rem;
  margin-bottom: 0.65rem;
}

.card-badges {
  display: flex;
  align-items: center;
  gap: 0.45rem;
}

.opp-id {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 0.8rem;
  font-weight: 700;
  color: #334155;
  background: #f1f5f9;
  border: 1px solid #e2e8f0;
  padding: 0.18rem 0.5rem;
  border-radius: 6px;
}

.scarcity-badge {
  font-size: 0.72rem;
  font-weight: 700;
  color: #9a3412;
  background: #ffedd5;
  padding: 0.18rem 0.5rem;
  border-radius: 999px;
}

.risk-badge {
  font-size: 0.76rem;
  font-weight: 700;
  text-transform: capitalize;
  padding: 0.22rem 0.62rem;
  border-radius: 999px;
  white-space: nowrap;
}

.badge-low {
  background: #dcfce7;
  color: #166534;
}

.badge-medium {
  background: #fef3c7;
  color: #92400e;
}

.badge-high {
  background: #fee2e2;
  color: #991b1b;
}

.card-title {
  margin: 0 0 0.75rem;
  font-size: 1.15rem;
  line-height: 1.3;
  color: #0f172a;
}

.price-block {
  display: flex;
  align-items: baseline;
  gap: 0.4rem;
  padding-bottom: 0.9rem;
  margin-bottom: 0.9rem;
  border-bottom: 1px solid #f1f5f9;
}

.price-value {
  font-size: 1.6rem;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: #0f172a;
}

.price-unit {
  font-size: 0.85rem;
  color: #64748b;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.65rem;
  margin-bottom: 1rem;
}

.metric-tile {
  background: #f8fafc;
  border: 1px solid #eef2f6;
  border-radius: 9px;
  padding: 0.65rem 0.75rem;
  display: flex;
  flex-direction: column;
}

.tile-label {
  font-size: 0.74rem;
  color: #64748b;
  font-weight: 500;
}

.tile-value {
  font-size: 0.98rem;
  font-weight: 700;
  color: #0f172a;
  margin-top: 0.1rem;
}

.tile-hint {
  font-size: 0.7rem;
  color: #64748b;
}

.capitalize {
  text-transform: capitalize;
}

.notes-box {
  margin-top: auto;
  background: #f8fafc;
  border-left: 3px solid #94a3b8;
  border-radius: 0 8px 8px 0;
  padding: 0.75rem 0.85rem;
  margin-bottom: 0.95rem;
}

.notes-label {
  display: block;
  font-size: 0.72rem;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.04em;
  color: #475569;
  margin-bottom: 0.25rem;
}

.notes-box p {
  margin: 0;
  font-size: 0.86rem;
  color: #334155;
}

.card-action {
  width: 100%;
  background: #eff6ff;
  color: #1d4ed8;
  border: 1px solid #bfdbfe;
  border-radius: 8px;
  padding: 0.58rem 0.9rem;
  font-size: 0.86rem;
  font-weight: 600;
  cursor: pointer;
}

.card-action:hover:not(:disabled) {
  background: #dbeafe;
}

.card-action:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

/* Comparison Table */
.table-wrap {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  overflow-x: auto;
  box-shadow: 0 2px 6px rgba(15, 23, 42, 0.04);
}

.compare-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.9rem;
  min-width: 680px;
}

.compare-table th,
.compare-table td {
  padding: 0.85rem 1rem;
  text-align: left;
  border-bottom: 1px solid #f1f5f9;
  vertical-align: top;
}

.compare-table thead th {
  background: #f8fafc;
  border-bottom: 1px solid #e2e8f0;
}

.compare-table tbody th {
  width: 180px;
  color: #475569;
  font-weight: 600;
  background: #fcfdff;
}

.th-id {
  display: block;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 0.75rem;
  color: #64748b;
}

.th-name {
  display: block;
  font-size: 0.92rem;
  color: #0f172a;
}

.notes-cell {
  font-size: 0.85rem;
  color: #334155;
}

.table-footnote {
  margin: 0;
  padding: 0.75rem 1rem;
  font-size: 0.8rem;
  color: #64748b;
  background: #f8fafc;
}

/* Chat Panel */
.chat-panel {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  padding: 1.5rem;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.05);
}

.chat-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 1rem;
  margin-bottom: 1rem;
}

.chat-header h2 {
  margin: 0;
  font-size: 1.3rem;
}

.sample-prompts {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  margin-bottom: 1rem;
}

.sample-label {
  font-size: 0.82rem;
  font-weight: 600;
  color: #64748b;
  margin-right: 0.2rem;
}

.chip {
  background: #f8fafc;
  color: #1e293b;
  border: 1px solid #cbd5e1;
  border-radius: 999px;
  padding: 0.35rem 0.8rem;
  font-size: 0.82rem;
  cursor: pointer;
  transition: background-color 0.12s ease, border-color 0.12s ease;
}

.chip:hover:not(:disabled) {
  background: #eff6ff;
  border-color: #93c5fd;
  color: #1d4ed8;
}

.chip:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.chat-log {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #f8fafc;
  padding: 1.1rem;
  min-height: 200px;
  max-height: 460px;
  overflow-y: auto;
  margin-bottom: 1rem;
  display: flex;
  flex-direction: column;
  gap: 0.9rem;
}

.chat-empty {
  margin: auto;
  text-align: center;
  max-width: 52ch;
  color: #64748b;
}

.chat-empty strong {
  display: block;
  color: #334155;
  margin-bottom: 0.3rem;
  font-size: 0.96rem;
}

.chat-empty p {
  margin: 0;
  font-size: 0.88rem;
}

.chat-message {
  padding: 0.9rem 1.05rem;
  border-radius: 12px;
  max-width: 90%;
}

.msg-user {
  align-self: flex-end;
  background: #1d4ed8;
  color: #ffffff;
  border-bottom-right-radius: 4px;
}

.msg-assistant {
  align-self: flex-start;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  color: #0f172a;
  border-bottom-left-radius: 4px;
}

.msg-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 0.45rem;
  margin-bottom: 0.35rem;
  font-size: 0.78rem;
}

.meta-pill {
  background: #f1f5f9;
  color: #334155;
  padding: 0.12rem 0.5rem;
  border-radius: 999px;
  font-size: 0.72rem;
  font-weight: 600;
}

.pill-guardrail {
  background: #fef3c7;
  color: #92400e;
}

.msg-text {
  margin: 0;
  white-space: pre-line;
  font-size: 0.92rem;
}

.chat-form {
  display: flex;
  gap: 0.65rem;
}

.chat-input {
  flex: 1;
  padding: 0.75rem 0.95rem;
  border: 1px solid #cbd5e1;
  border-radius: 8px;
  font-size: 0.95rem;
  color: #0f172a;
  background: #ffffff;
}

.chat-input:focus {
  outline: 2px solid #2563eb;
  border-color: #2563eb;
}

/* Buttons & status boxes */
.btn-primary,
.btn-secondary,
.btn-ghost {
  border-radius: 8px;
  font-size: 0.9rem;
  font-weight: 600;
  padding: 0.65rem 1.2rem;
  cursor: pointer;
}

.btn-primary {
  background: #1d4ed8;
  color: #ffffff;
  border: none;
}

.btn-primary:hover:not(:disabled) {
  background: #1e40af;
}

.btn-secondary {
  background: #ffffff;
  color: #334155;
  border: 1px solid #cbd5e1;
}

.btn-secondary:hover:not(:disabled) {
  background: #f1f5f9;
}

.btn-ghost {
  background: transparent;
  color: #64748b;
  border: 1px solid transparent;
  padding: 0.4rem 0.75rem;
  font-size: 0.84rem;
}

.btn-ghost:hover {
  color: #0f172a;
  background: #f1f5f9;
}

.btn-primary:disabled,
.btn-secondary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.status-box {
  padding: 0.95rem 1.1rem;
  border-radius: 10px;
  font-size: 0.92rem;
}

.status-loading {
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #1e40af;
}

.status-error {
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #991b1b;
}

.status-error p {
  margin: 0 0 0.65rem;
}

.chat-error {
  margin-bottom: 0.85rem;
}

/* Footer */
.footer {
  border-top: 1px solid #e2e8f0;
  background: #ffffff;
  padding: 1.25rem 0;
  margin-top: 1rem;
}

.footer-inner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 0.5rem;
  font-size: 0.82rem;
  color: #64748b;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}

/* Responsive */
@media (max-width: 960px) {
  .hero-inner {
    grid-template-columns: 1fr;
  }

  .card-grid {
    grid-template-columns: 1fr;
  }

  .nav-links {
    display: none;
  }
}

@media (max-width: 600px) {
  .chat-form {
    flex-direction: column;
  }

  .hero h1 {
    font-size: 1.6rem;
  }
}
</style>
