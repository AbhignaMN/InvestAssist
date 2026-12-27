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

const question = ref('')
const asking = ref(false)
const askError = ref('')
const messages = ref<ChatMessage[]>([])
let nextMessageId = 1

const sampleQuestions = [
  'Compare OPP-101 and OPP-102',
  'I have Rs 2,00,000. How many units can I buy?',
  'Which has the shortest lock-in?',
  'Which one should I buy?',
  'Are returns annual or total?',
  'What are the tax rules for OPP-101?'
]

async function fetchOpportunities() {
  loadingOpportunities.value = true
  opportunitiesError.value = ''
  try {
    opportunities.value = await $fetch<Opportunity[]>(`${apiBase}/opportunities`)
  } catch (err: any) {
    opportunitiesError.value =
      err?.data?.error ||
      `Could not load opportunities from ${apiBase}/opportunities. Please check that PostgreSQL and the Spring Boot backend are running.`
  } finally {
    loadingOpportunities.value = false
  }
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
      `Unable to get an answer from ${apiBase}/ask. Please make sure the Spring Boot backend is running.`
  } finally {
    asking.value = false
  }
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
  fetchOpportunities()
})
</script>

<template>
  <div class="page">
    <header class="header">
      <div class="container">
        <h1>InvestAssist</h1>
        <p class="subtitle">
          Compare three sample investment opportunities side by side from PostgreSQL and ask questions
          through the Spring Boot backend.
        </p>
        <p class="disclaimer">
          Information shown comes strictly from the sample database. Expected return ranges are not
          guaranteed, and the source data does not state whether returns are annual or total.
        </p>
      </div>
    </header>

    <main class="container main-content">
      <!-- Opportunities Section -->
      <section class="section" aria-labelledby="opportunities-heading">
        <div class="section-header">
          <h2 id="opportunities-heading">Sample Opportunities</h2>
          <button
            type="button"
            class="btn-secondary"
            :disabled="loadingOpportunities"
            @click="fetchOpportunities"
          >
            {{ loadingOpportunities ? 'Refreshing...' : 'Refresh' }}
          </button>
        </div>

        <div v-if="loadingOpportunities" class="status-box status-loading" role="status">
          Loading opportunities from the database...
        </div>

        <div v-else-if="opportunitiesError" class="status-box status-error" role="alert">
          <p>{{ opportunitiesError }}</p>
          <button type="button" class="btn-primary" @click="fetchOpportunities">Retry</button>
        </div>

        <div v-else-if="opportunities.length === 0" class="status-box status-loading">
          No opportunities found in the database.
        </div>

        <div v-else class="card-grid">
          <article v-for="opp in opportunities" :key="opp.id" class="card">
            <div class="card-top">
              <span class="opp-id">{{ opp.id }}</span>
              <span class="risk-badge" :class="riskBadgeClass(opp.riskLevel)">
                {{ opp.riskLevel }} risk
              </span>
            </div>

            <h3 class="card-title">{{ opp.name }}</h3>

            <dl class="metrics">
              <div class="metric-row">
                <dt>Unit price</dt>
                <dd>{{ formatInr(opp.unitPriceInr) }} / unit</dd>
              </div>
              <div class="metric-row">
                <dt>Units left</dt>
                <dd>{{ opp.unitsLeft }}</dd>
              </div>
              <div class="metric-row">
                <dt>Expected return</dt>
                <dd>
                  {{ opp.expectedReturnMinPct }}–{{ opp.expectedReturnMaxPct }}%
                  <span class="metric-hint">basis unspecified; not guaranteed</span>
                </dd>
              </div>
              <div class="metric-row">
                <dt>Lock-in period</dt>
                <dd>{{ opp.lockInMonths }} months</dd>
              </div>
            </dl>

            <div class="notes-box">
              <span class="notes-label">Exit &amp; Risk Notes</span>
              <p>{{ opp.notes }}</p>
            </div>
          </article>
        </div>
      </section>

      <!-- Assistant Chat Section -->
      <section class="section chat-section" aria-labelledby="chat-heading">
        <div class="section-header">
          <h2 id="chat-heading">Ask the Assistant</h2>
        </div>

        <div class="sample-prompts">
          <span class="sample-label">Try asking:</span>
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
          <p v-if="messages.length === 0" class="chat-empty">
            Ask a question about pricing, budget affordability, lock-in periods, risk, exit terms, or
            side-by-side comparisons. All calculations happen in Java; works with or without an LLM API key.
          </p>

          <div
            v-for="msg in messages"
            :key="msg.id"
            class="chat-message"
            :class="msg.role === 'user' ? 'msg-user' : 'msg-assistant'"
          >
            <div class="msg-meta">
              <strong>{{ msg.role === 'user' ? 'You' : 'Assistant' }}</strong>
              <span v-if="msg.role === 'assistant' && msg.mode" class="meta-pill">
                {{ msg.mode === 'llm' ? 'LLM explained' : 'Deterministic fallback' }}
              </span>
              <span v-if="msg.role === 'assistant' && msg.guardrailTriggered" class="meta-pill pill-guardrail">
                Guardrail
              </span>
            </div>
            <p class="msg-text">{{ msg.text }}</p>
          </div>

          <div v-if="asking" class="status-box status-loading" role="status">
            Calculating facts and preparing your answer...
          </div>
        </div>

        <div v-if="askError" class="status-box status-error chat-error" role="alert">
          {{ askError }}
        </div>

        <form class="chat-form" @submit.prevent="submitQuestion()">
          <label for="question-input" class="sr-only">Ask a question about the opportunities</label>
          <input
            id="question-input"
            v-model="question"
            type="text"
            class="chat-input"
            placeholder="e.g. Compare OPP-101 and OPP-102, or How many units can I buy with Rs 2,00,000?"
            :disabled="asking"
          />
          <button type="submit" class="btn-primary" :disabled="asking">
            {{ asking ? 'Asking...' : 'Ask' }}
          </button>
        </form>
      </section>
    </main>
  </div>
</template>

<style scoped>
:global(body) {
  margin: 0;
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Oxygen, Ubuntu, sans-serif;
  background-color: #f4f6f9;
  color: #1e293b;
  line-height: 1.5;
}

.page {
  min-height: 100vh;
  padding-bottom: 3rem;
}

.container {
  max-width: 1120px;
  margin: 0 auto;
  padding: 0 1.25rem;
}

.header {
  background: #0f172a;
  color: #f8fafc;
  padding: 1.75rem 0;
  margin-bottom: 1.75rem;
}

.header h1 {
  margin: 0 0 0.4rem;
  font-size: 1.75rem;
  letter-spacing: -0.01em;
}

.subtitle {
  margin: 0 0 0.65rem;
  color: #cbd5e1;
  font-size: 0.98rem;
}

.disclaimer {
  margin: 0;
  font-size: 0.85rem;
  color: #94a3b8;
  border-left: 3px solid #38bdf8;
  padding-left: 0.75rem;
}

.section {
  margin-bottom: 2rem;
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 1rem;
}

.section-header h2 {
  margin: 0;
  font-size: 1.25rem;
  color: #0f172a;
}

.card-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 1.25rem;
}

@media (max-width: 900px) {
  .card-grid {
    grid-template-columns: 1fr;
  }
}

.card {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 1.25rem;
  display: flex;
  flex-direction: column;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.06);
}

.card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 0.5rem;
}

.opp-id {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 0.82rem;
  font-weight: 700;
  color: #475569;
  background: #f1f5f9;
  padding: 0.2rem 0.5rem;
  border-radius: 4px;
}

.risk-badge {
  font-size: 0.78rem;
  font-weight: 600;
  text-transform: capitalize;
  padding: 0.2rem 0.6rem;
  border-radius: 999px;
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
  margin: 0 0 1rem;
  font-size: 1.12rem;
  color: #0f172a;
}

.metrics {
  margin: 0 0 1rem;
}

.metric-row {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 0.75rem;
  padding: 0.5rem 0;
  border-bottom: 1px solid #f1f5f9;
}

.metric-row dt {
  color: #64748b;
  font-size: 0.88rem;
}

.metric-row dd {
  margin: 0;
  font-weight: 600;
  text-align: right;
  font-size: 0.94rem;
}

.metric-hint {
  display: block;
  font-weight: 400;
  font-size: 0.75rem;
  color: #64748b;
}

.notes-box {
  margin-top: auto;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 0.75rem;
}

.notes-label {
  display: block;
  font-size: 0.75rem;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.03em;
  color: #475569;
  margin-bottom: 0.25rem;
}

.notes-box p {
  margin: 0;
  font-size: 0.88rem;
  color: #334155;
}

.chat-section {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 1.25rem;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.06);
}

.sample-prompts {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  margin-bottom: 1rem;
}

.sample-label {
  font-size: 0.84rem;
  color: #64748b;
  margin-right: 0.25rem;
}

.chip {
  background: #f1f5f9;
  color: #1e293b;
  border: 1px solid #cbd5e1;
  border-radius: 999px;
  padding: 0.32rem 0.75rem;
  font-size: 0.82rem;
  cursor: pointer;
}

.chip:hover:not(:disabled) {
  background: #e2e8f0;
}

.chip:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.chat-log {
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fafc;
  padding: 1rem;
  min-height: 180px;
  max-height: 440px;
  overflow-y: auto;
  margin-bottom: 1rem;
  display: flex;
  flex-direction: column;
  gap: 0.85rem;
}

.chat-empty {
  margin: auto 0;
  text-align: center;
  color: #64748b;
  font-size: 0.92rem;
}

.chat-message {
  padding: 0.8rem 1rem;
  border-radius: 8px;
  max-width: 92%;
}

.msg-user {
  align-self: flex-end;
  background: #1d4ed8;
  color: #ffffff;
}

.msg-assistant {
  align-self: flex-start;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  color: #1e293b;
}

.msg-meta {
  display: flex;
  align-items: center;
  gap: 0.45rem;
  margin-bottom: 0.3rem;
  font-size: 0.78rem;
}

.meta-pill {
  background: #e2e8f0;
  color: #334155;
  padding: 0.1rem 0.45rem;
  border-radius: 4px;
  font-size: 0.72rem;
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
  padding: 0.65rem 0.85rem;
  border: 1px solid #cbd5e1;
  border-radius: 6px;
  font-size: 0.95rem;
}

.chat-input:focus {
  outline: 2px solid #2563eb;
  border-color: #2563eb;
}

.btn-primary,
.btn-secondary {
  border-radius: 6px;
  font-size: 0.9rem;
  font-weight: 600;
  padding: 0.6rem 1.15rem;
  cursor: pointer;
}

.btn-primary {
  background: #2563eb;
  color: #ffffff;
  border: none;
}

.btn-primary:hover:not(:disabled) {
  background: #1d4ed8;
}

.btn-secondary {
  background: #ffffff;
  color: #334155;
  border: 1px solid #cbd5e1;
}

.btn-secondary:hover:not(:disabled) {
  background: #f1f5f9;
}

.btn-primary:disabled,
.btn-secondary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.status-box {
  padding: 0.9rem 1rem;
  border-radius: 8px;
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
  margin: 0 0 0.6rem;
}

.chat-error {
  margin-bottom: 0.75rem;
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
</style>
