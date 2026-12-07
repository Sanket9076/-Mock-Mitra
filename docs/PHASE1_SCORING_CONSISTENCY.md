# Phase 1 — Structured AI Scoring & Consistency Results

## What Changed
1. **Anchored Rubric (`EvaluationRubric.FIXED_RUBRIC_PROMPT`):**
   - Evaluates five explicit dimensions on a `0–100` scale: `communication`, `technical_depth`, `correctness`, `confidence`, and `overall`.
   - Defines five score anchor bands (`0–20`, `21–40`, `41–60`, `61–80`, `81–100`) so scores map consistently to answer quality.
2. **Gemini Structured Output (`responseSchema`) & Deterministic Temperature:**
   - `AiService` sets `generationConfig.responseMimeType = "application/json"`, attaches OpenAPI-subset `responseSchema` definitions (`questionSchema`, `finalReportSchema`, `singleAnswerEvaluationSchema`), and lowers JSON evaluation `temperature` to `0.2`.
3. **Safe JSON Parsing & Single Retry:**
   - `AiService.callJson(...)` extracts JSON safely, validates required fields via schema predicates (`isValidQuestion`, `isValidFinalReport`, `isValidSingleEvaluation`), retries **once** with corrective instructions if output is malformed or incomplete, and `EvaluationRubric` clamps all numeric scores to `[0, 100]`.
4. **Per-Question Feedback:**
   - `submitAndAnalyze` generates `question_feedback` (`question`, `score`, `strengths`, `weaknesses`, `ideal_answer_summary`) for every Q&A item, merges each item's score and feedback into `qnaHistory` in MongoDB, and renders both the 5 rubric metrics and per-question cards in `Interview.tsx` and `Dashboard.tsx`.

---

## Consistency Benchmark Results

- **Script:** `scripts/test-scoring-consistency.ps1`
- **Model:** Google Gemini `gemini-2.5-flash` (`temperature = 0.2`, `responseSchema` enabled)
- **Endpoint:** `POST /api/interview/evaluate-answer`
- **Runs:** `5` independent calls with identical Q&A payload:
  - **Question:** *"Explain the N+1 Select Problem in JPA and how to solve it."*
  - **Answer:** *"The N+1 select problem occurs when JPA runs 1 query to load N parent entities and then executes N extra queries to lazily fetch a related association per parent. You can solve it using JOIN FETCH in JPQL, @EntityGraph, or @BatchSize to batch lazy queries."*

### Raw Run Scores

| Run | Overall | Communication | Technical Depth | Correctness | Confidence |
| :---: | :---: | :---: | :---: | :---: | :---: |
| 1 | 90 | 95 | 85 | 95 | 90 |
| 2 | 90 | 95 | 85 | 95 | 90 |
| 3 | 90 | 95 | 85 | 95 | 90 |
| 4 | 90 | 95 | 85 | 95 | 90 |
| 5 | 90 | 90 | 85 | 95 | 90 |

### Variance Summary

| Metric | Min | Max | Mean | Variance | StdDev |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `overall` | 90 | 90 | 90 | 0 | 0 |
| `communication` | 90 | 95 | 94 | 4 | 2 |
| `technical_depth` | 85 | 85 | 85 | 0 | 0 |
| `correctness` | 95 | 95 | 95 | 0 | 0 |
| `confidence` | 90 | 90 | 90 | 0 | 0 |
