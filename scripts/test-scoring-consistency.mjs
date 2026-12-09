#!/usr/bin/env node

/**
 * Cross-platform AI scoring consistency benchmark runner.
 * Works on Windows, macOS, and Linux with Node.js >= 18 (built-in fetch).
 */

const args = process.argv.slice(2);

function getArg(flag, fallback) {
  const idx = args.indexOf(flag);
  if (idx !== -1 && idx + 1 < args.length) {
    return args[idx + 1];
  }
  return fallback;
}

if (args.includes("--help") || args.includes("-h")) {
  console.log(`Usage: node scripts/test-scoring-consistency.mjs [options]

Options:
  --base-url <url>    Backend base URL (default: $BASE_URL or http://localhost:8080)
  --runs <n>          Number of repeated evaluation calls (default: $RUNS or 5)
  --delay-ms <ms>     Delay between runs in ms (default: $DELAY_MS or 2000)
`);
  process.exit(0);
}

const baseUrl = (getArg("--base-url", process.env.BASE_URL || "http://localhost:8080")).replace(/\/+$/, "");
const runs = Math.max(1, Number.parseInt(getArg("--runs", process.env.RUNS || "5"), 10));
const delayMs = Math.max(0, Number.parseInt(getArg("--delay-ms", process.env.DELAY_MS || "2000"), 10));

const email = process.env.TEST_EMAIL || "consistency_test@mockmitra.local";
const password = process.env.TEST_PASSWORD || "Consistency2026!";

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function requestJson(url, options) {
  const res = await fetch(url, options);
  const text = await res.text();
  let json = null;
  try {
    json = JSON.parse(text);
  } catch {
    json = text;
  }
  return { ok: res.ok, status: res.status, data: json };
}

function summarize(values) {
  const min = Math.min(...values);
  const max = Math.max(...values);
  const mean = values.reduce((acc, v) => acc + v, 0) / values.length;
  const variance = values.reduce((acc, v) => acc + Math.pow(v - mean, 2), 0) / values.length;
  const stdDev = Math.sqrt(variance);
  return {
    min: Number(min.toFixed(2)),
    max: Number(max.toFixed(2)),
    mean: Number(mean.toFixed(2)),
    variance: Number(variance.toFixed(2)),
    stdDev: Number(stdDev.toFixed(2)),
  };
}

async function main() {
  // Best-effort registration; ignore if user already exists.
  await requestJson(`${baseUrl}/users/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username: "consistency_test", email, password }),
  }).catch(() => {});

  const login = await requestJson(`${baseUrl}/users/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });

  if (!login.ok || !login.data?.token) {
    throw new Error(`Login failed (${login.status}): ${JSON.stringify(login.data)}`);
  }

  const headers = {
    Authorization: `Bearer ${login.data.token}`,
    "Content-Type": "application/json",
  };

  const payload = {
    question: "Explain the N+1 Select Problem in JPA and how to solve it.",
    answer:
      "The N+1 select problem occurs when JPA runs 1 query to load N parent entities and then executes N extra queries to lazily fetch a related association per parent. You can solve it using JOIN FETCH in JPQL, @EntityGraph, or @BatchSize to batch lazy queries.",
  };

  const series = {
    overall: [],
    communication: [],
    technical_depth: [],
    correctness: [],
    confidence: [],
  };

  console.log(`Running ${runs} consistency evaluations against ${baseUrl}...`);
  for (let i = 1; i <= runs; i++) {
    let result = null;
    for (let attempt = 1; attempt <= 4; attempt++) {
      const resp = await requestJson(`${baseUrl}/api/interview/evaluate-answer`, {
        method: "POST",
        headers,
        body: JSON.stringify(payload),
      });
      if (resp.ok && resp.data) {
        result = resp.data;
        break;
      }
      if (attempt < 4) {
        console.warn(`Run ${i} transient error (attempt ${attempt}, status ${resp.status}) - retrying in 5s...`);
        await sleep(5000);
      } else {
        throw new Error(`Run ${i} failed (${resp.status}): ${JSON.stringify(resp.data)}`);
      }
    }

    const overall = Number(result.score);
    const comm = Number(result.metrics?.communication ?? 0);
    const depth = Number(result.metrics?.technical_depth ?? 0);
    const correct = Number(result.metrics?.correctness ?? 0);
    const conf = Number(result.metrics?.confidence ?? 0);

    series.overall.push(overall);
    series.communication.push(comm);
    series.technical_depth.push(depth);
    series.correctness.push(correct);
    series.confidence.push(conf);

    console.log(`Run ${i}: overall=${overall}, comm=${comm}, depth=${depth}, correctness=${correct}, conf=${conf}`);
    if (i < runs && delayMs > 0) {
      await sleep(delayMs);
    }
  }

  console.table({
    overall: summarize(series.overall),
    communication: summarize(series.communication),
    technical_depth: summarize(series.technical_depth),
    correctness: summarize(series.correctness),
    confidence: summarize(series.confidence),
  });
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
