# 🤖 Mock Mitra
### AI Technical Interview, Coding Sandbox & Analytics Platform

![Version](https://img.shields.io/badge/version-2.0.0-A855F7?style=for-the-badge)
![Backend](https://img.shields.io/badge/Spring_Boot-3.4.5-6DB33F?style=for-the-badge&logo=springboot)
![Java](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk)
![Frontend](https://img.shields.io/badge/React-18_+_TypeScript-61DAFB?style=for-the-badge&logo=react)
![Deployment](https://img.shields.io/badge/Render_+_Vercel-Live-0F172A?style=for-the-badge)

- **Live App:** https://mock-mitra-ruddy.vercel.app
- **GitHub Repository:** https://github.com/Sanket9076/-Mock-Mitra

![Mock Mitra Hero](docs/assets/screenshots/hero_landing.png)

**Mock Mitra** is a full-stack AI technical interview platform combining voice/text technical Q&A, resume-personalized interviews, a multi-language Monaco coding round backed by Judge0, structured rubric grading, MongoDB progress analytics, and downloadable PDF evaluation reports.

---

## ✨ Key Capabilities

- **Calibrated AI Interviewer & Rubric Grading:** Fixed 5-dimension anchored rubric (`communication`, `technical_depth`, `correctness`, `confidence`, `overall`) enforced via Google Gemini structured JSON output (`responseSchema`), single malformed-output retry, and per-question strengths/weaknesses/ideal-answer feedback.
- **Resilient AI Pipeline:** Resilience4j exponential-backoff retries and per-provider circuit breakers with automatic fallback (`Gemini primary -> Gemini fallback -> NVIDIA NIM -> Curated Question Bank / Degraded Report Mode`), Caffeine-bounded sliding-window rate limiting (`HTTP 429` + `Retry-After`), and a Render cold-start `"Waking up the server"` UX banner.
- **Resume-Personalized Interviews:** Upload a PDF resume (`.pdf` MIME + `%PDF-` signature + 5 MB size check), extract text in memory with Apache PDFBox, parse skills/projects with AI, and interleave personalized project questions with domain track questions — with automatic post-session cleanup and explicit `DELETE /api/resume`.
- **Sandboxed Coding Round:** Embedded **Monaco Editor** (`JavaScript`, `Python 3`, `Java`) with curated track problems, live **Judge0** sandbox test execution (per-case PASS/FAIL and runtime ms), and AI complexity + code-style review merged directly into the final interview report.
- **Progress Analytics & PDF Reports:** Server-side **MongoDB aggregation pipelines** powering Recharts session-trend line charts, 5-axis skill radar charts, weak-topic detection, recommended next practice topics, and Apache PDFBox downloadable multi-page PDF reports (`/api/interview/{id}/report.pdf`).
- **Performance & Accessibility:** Route-level `React.lazy` code splitting, landing-page-only lazy 3D scenes with `prefers-reduced-motion` support, responsive interview layout, ARIA live regions, and `Ctrl+Enter` keyboard submission.

---

## 📺 Demo Walkthrough & Screenshots

![Mock Mitra Walkthrough](docs/assets/recordings/demo_walkthrough.webp)

---

## 🏗️ System Architecture

```mermaid
flowchart LR
    U["Candidate Browser<br/>(React 18 + TS + Tailwind)"] -->|"Lazy Routes, Monaco, Recharts, Wakeup UI"| FE["Vercel / Nginx SPA"]
    FE -->|"HTTPS / REST + Bearer JWT"| SEC["Spring Security + RateLimitInterceptor<br/>(Stateless JWT + Sliding Window 429)"]

    SEC --> INT["InterviewService & CodingController"]
    SEC --> RES["ResumeController & ResumeService<br/>(PDFBox In-Memory + TTL Store)"]
    SEC --> ANA["AnalyticsController & AnalyticsService<br/>(MongoTemplate Pipelines + PDFBox Reports)"]

    INT -->|"Resilience4j Retry + CircuitBreaker"| AI1["Primary: Google Gemini<br/>(gemini-2.5-flash + responseSchema)"]
    AI1 -.->|"503 / Circuit Open"| AI1B["Gemini Fallback<br/>(gemini-3.5-flash-lite)"]
    AI1B -.->|"Fallback"| AI2["Secondary: NVIDIA NIM<br/>(nvidia/nemotron-3.5-lightning-30b-a3b)"]
    AI2 -.->|"All AI Down Fallback"| BANK["Curated Question Bank<br/>& Degraded Report Mode"]

    INT -->|"Code Execution (JS / Python / Java)"| J0["Judge0 Sandbox API"]
    INT --> DB[("MongoDB<br/>users, interviews, questions")]
    ANA --> DB
```

---

## 🧠 Key Design Decisions

### 1. Fixed Scoring Rubric & Structured JSON Output
- **Decision:** Replaced open-ended evaluation prompts with a 5-band anchored rubric (`0–20`, `21–40`, `41–60`, `61–80`, `81–100`) defined in `EvaluationRubric.java`, enforced via Gemini's native `responseMimeType: "application/json"` and `responseSchema`, low temperature (`0.2`), server-side schema validation, score clamping (`0..100`), and one strict retry on malformed/invalid JSON.
- **Why:** Unconstrained LLM prompts drift in score calibration across identical answers and occasionally emit Markdown prose around JSON. Anchored rubrics + structured schemas keep evaluations deterministic and safe for downstream charts/MongoDB storage. See [Scoring Evaluation & Consistency Benchmark](docs/SCORING_EVALUATION.md) for measured 5-run variance (`0` variance across 4/5 dimensions, `stdDev = 2.0` on communication).

### 2. Multi-Layer Fallback Chain & Resilience
- **Decision:** Wrapped `RestClient` AI calls (`connectTimeout=10s`, `AI_CONNECT_TIMEOUT_MS=10000`, `readTimeout=60s`, `AI_READ_TIMEOUT_MS=60000`) with programmatic Resilience4j `Retry` (3 attempts, `500ms` exponential backoff on transient `5xx`/`429`/network timeouts) and `CircuitBreaker` (`slidingWindowSize=6`, `failureRateThreshold=50%`, `waitDurationInOpenState=30s`) per provider, chaining `Gemini (gemini-2.5-flash) -> Gemini Fallback (gemini-3.5-flash-lite) -> NVIDIA NIM (nvidia/nemotron-3.5-lightning-30b-a3b) -> Curated Bank / Degraded Report`.
- **Why:** External LLM APIs experience transient `429`/`503` spikes and latency stalls. Opening the circuit breaker avoids wasting retry budget on a downed primary provider, while curated question fallbacks and retryable degraded reports keep candidate sessions from breaking.

### 3. Ephemeral Privacy-First Resume Processing
- **Decision:** Validate uploaded PDFs strictly (`.pdf` MIME/extension, `%PDF-` magic header, `<= 5 MB`), extract text in memory with Apache PDFBox, discard raw PDF bytes immediately, cache only structured skills/projects in an auto-expiring TTL map (`RESUME_TTL_MINUTES=120`), auto-purge when a resume interview finishes, and expose `DELETE /api/resume`.
- **Why:** Storing raw candidate PDFs indefinitely creates unnecessary PII/retention risk; keeping only short-lived structured summaries in memory balances personalization with data minimization.

### 4. Standard `stdin`/`stdout` Contracts for Sandboxed Coding
- **Decision:** Curated coding problems specify language-agnostic `stdin`/`stdout` test cases with starter scaffolds for JavaScript, Python 3, and Java executed via a configurable Judge0 endpoint (`JUDGE0_BASE_URL`, optional RapidAPI `JUDGE0_API_KEY`/`JUDGE0_API_HOST`).
- **Why:** Evaluating untrusted candidate code inside the Spring Boot JVM container is unsafe. Delegating execution to Judge0 isolates CPU/memory limits while keeping multi-language test evaluation consistent.

---

## 🔐 Security Notes

- **Authentication:** Passwords are salted and hashed with `BCryptPasswordEncoder(10)`. Authentication uses stateless HMAC-SHA256 JWTs (`JwtService`, SHA-256 key derivation from `JWT_SECRET`). Startup fails fast in production (`APP_ENV=prod` / `prod` profile / Render) if `JWT_SECRET` is a default placeholder or shorter than 32 characters.
- **Authorization & Ownership:** `/api/interview/**`, `/api/resume/**`, `/api/coding/**`, and `/api/analytics/**` require a valid JWT and derive user identity strictly from the authenticated principal (`/api/interview/history/me`, `/api/analytics/me`, `403` on cross-user access or `"Anonymous"` reports); `/questions/add` requires `ADMIN`.
- **Rate Limiting & Abuse Resistance:** `RateLimitInterceptor` uses a Caffeine-bounded cache (`RATE_LIMIT_MAX_BUCKETS=10000`, `5m` idle TTL) to enforce `AI_RATE_LIMIT_RPM=60` on authenticated AI/sandbox endpoints and strict `BOT_IP_RATE_LIMIT_RPM=5` + `BOT_GLOBAL_RATE_LIMIT_RPM=30` budgets on public `/bot/chat`. Client IP resolution uses `TRUSTED_PROXY_COUNT` (default `0`, ignoring spoofed `X-Forwarded-For` unless configured behind reverse proxies).
- **CORS & Host Binding:** `CORS_ALLOWED_ORIGINS` restricts cross-origin requests to explicit configured origins (no wildcards). `docker-compose.yml` binds MongoDB strictly to `127.0.0.1:27017`.
- **Input & Secret Hygiene:** Uploaded files require `%PDF-` signature validation; all API keys (`GEMINI_API_KEY`, `NVIDIA_API_KEY`, `JWT_SECRET`, `MONGO_URI`, `JUDGE0_API_KEY`) are read strictly from environment variables (`.env` is gitignored; see `.env.example`).

---

## 📂 Project Structure

```text
├── .github/workflows/ci.yml        # GitHub Actions: Backend, Frontend Tests/Build, Docker check
├── frontend/                       # React 18 + TypeScript + Tailwind SPA
│   ├── src/api/                    # http client (wakeup/error parser), interview, resume, coding, analytics
│   ├── src/Components/             # Interview room, CodingRoundPanel (Monaco), ProgressAnalyticsPanel (Recharts), NavBar, Chatbot
│   ├── src/Pages/                  # Home, Dashboard, Login, Signup, Contact
│   ├── src/hooks/                  # Reduced-motion media query hook
│   └── Dockerfile                  # Multi-stage Node build + Nginx reverse proxy
├── springboot-backend/             # Java 21 + Spring Boot 3.4.5 API
│   ├── src/main/java/com/mockmitra # Config, Controllers, Services (Resilience4j, PDFBox, Judge0, Analytics), Security
│   ├── src/main/resources/data/    # Curated interview questions & coding problems JSON
│   ├── src/test/java/com/mockmitra # JUnit 5, MockRestServiceServer & @WebMvcTest security suites
│   └── Dockerfile                  # Multi-stage Maven build + Temurin 21 JRE runtime
├── docs/                           # Scoring evaluation benchmark, screenshots & demo walkthrough
├── scripts/                        # Cross-platform Node.js scoring consistency runner
├── docker-compose.yml              # MongoDB + Spring Boot + Nginx Frontend stack
├── render.yaml                     # Render Docker deployment spec
└── .env.example                    # Environment variables template
```

---

## ⚡ Quick Start & Environment Variables

1. Copy `.env.example` to `.env` and populate at minimum `GEMINI_API_KEY`, `JWT_SECRET`, and `MONGO_URI`.
2. **Docker Compose (Full Stack):**
   ```bash
   docker compose up --build
   ```
   - App UI (Nginx): `http://localhost`
   - Backend Health: `http://localhost:8080/api/health`
3. **Local Development:**
   - Backend: `cd springboot-backend && ./mvnw spring-boot:run`
   - Frontend: `cd frontend && npm install && npm run dev` *(set `VITE_API_URL` if backend is not on `http://localhost:8080`)*

### Running Tests Locally

```bash
# Backend unit, security, PDF, coding sandbox & API tests
cd springboot-backend && ./mvnw test package

# Frontend Vitest & Vite strict production build
cd frontend && CI=true npm test && CI=true npm run build
```

---

## ⚠️ Limitations and Future Work

- **Voice Recognition Browser Support:** Live speech-to-text uses `react-speech-recognition` (Web Speech API), which works best in Chromium-based browsers and requires microphone permissions; adding a typed-answer fallback toggle or Whisper/cloud STT option would broaden browser compatibility.
- **Single-Instance In-Memory State:** `RateLimitService` counters and `ResumeService` ephemeral TTL profiles currently reside in JVM memory. Deploying multiple horizontally scaled backend instances will require backing both with Redis.
- **Free-Tier Cold Starts & Public Judge0 Quotas:** Render's free tier spins down after inactivity (~30–50s wakeup handled via UI warmup/banner), and the unauthenticated public `ce.judge0.com` endpoint enforces strict rate limits unless `JUDGE0_API_KEY` or a self-hosted Judge0 instance is configured.
- **Coding Round Problem Bank:** Currently uses 8 curated problems across the 4 tracks; future work includes AI-generated follow-up coding challenges tailored to weak topics and custom multi-file project tasks.
