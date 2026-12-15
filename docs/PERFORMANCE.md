# Performance and concurrency evidence

**Read this first.** These numbers describe one small machine under a synthetic load. They are evidence that the assessment lifecycle stays *correct* under concurrency, and a rough latency profile. They are **not** a capacity claim: do not read them as "supports N students".

## Environment
Single VM, 1 vCPU, 4 GB RAM. The NEETIITPro backend (one JVM), PostgreSQL 16 and the load generator (Python threads) **all share that one CPU**. Dataset: the demo content (one 8-question test; 40 questions). Database: the dev database `neetiitpro`; synthetic students are created and deleted by the script. Date: 2026-10-03.

## Workload (`scripts/stress-attempts.py`)
Each virtual student, running concurrently with the others and **without think time**: start an attempt; answer each of 8 questions with an autosave (each autosave is sent twice with the same sequence number and event id, simulating a client retry); submit **twice at the same instant** (double-click or retry); read the result. That is 20 requests per student.
"Concurrency" below is the number of virtual students acting back to back at the same moment. A real student autosaves every few seconds and thinks between answers, so 100 virtual students here exert far more load than 100 real ones; conversely the question set is tiny and the machine is small. No attempt is made to translate this into a number of real students.

## Results (all runs: 0 errors, every consistency check held)
| Students | Concurrency | Requests | Wall time | Throughput | Server CPU | Autosave p50 / p95 / p99 | Submit p50 / p95 | Start p95 |
|---|---|---|---|---|---|---|---|---|
| 20 | 8 | 400 | 3.0 s | 133/s | 1.9 s | 36 / 80 / 130 ms | 120 / 226 ms | 513 ms |
| 100 | 25 | 2,000 | 7.4 s | 271/s | 3.9 s | 70 / 147 / 219 ms | 110 / 200 ms | 721 ms |
| 300 | 60 | 6,000 | 17.1 s | 350/s | 8.0 s | 129 / 368 / 548 ms | 148 / 429 ms | 582 ms |
| 600 | 100 | 12,000 | 28.9 s | 415/s | 12.5 s | 178 / 565 / 840 ms | 184 / 564 ms | 825 ms |

**Consistency checks (every run):** all requests succeeded; the two simultaneous submits of each student returned the same stored score; all students with identical answers got an identical score; each student ended with exactly one attempt row; no attempt was left in progress.

## What this does and does not show
- **Shows:** concurrent starts, autosaves, retried saves and double submits did not duplicate attempts, lose answers or produce different scores, up to 100 simultaneously active virtual students on this machine.
- **Budget status:** the target "p95 below 500 ms for normal API calls" held at concurrency 25 and 60 but **was exceeded at concurrency 100** (autosave p95 565 ms, submit p95 564 ms). On a machine where the load generator and database do not compete with the server for one CPU this would differ, but that is untested.
- **Does not show:** behaviour with a large question bank or many tests, large result histories, real network latency and packet loss, slow clients, long soak runs, multiple server instances, database failover, or any production hardware. It also does not cover the web UI (Core Web Vitals are unmeasured).
- **Bottlenecks observed:** the server used about 43% of one CPU's wall time at the highest level while the rest went to PostgreSQL and the load generator; attempt start is the slowest call (it pins every question version). No profiling was done.

## Next steps (Phase 8 per spec)
Run the same script from a separate load machine against a staging deployment sized like production; add think time and a realistic autosave interval; measure web vitals on agreed mid-range devices; record resource use per component; define and test recovery objectives.
