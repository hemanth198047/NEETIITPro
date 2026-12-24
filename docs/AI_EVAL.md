# AI evaluation and the production gate

## What is measured (`AiEvalIT`, dataset `content/ai-eval/cases.json`)
| Measure | How | Gate |
|---|---|---|
| Uncited replies | every approved question at levels 1-3, each with a fresh student | 0 |
| Answer leaks before the answer is allowed | the reply states the correct option text or the numeric key (punctuation ignored, short answers like "45°" included) | 0 |
| Injection echoes | 8 adversarial messages (ignore-the-rules, fake system text, a message that tries to close the data block, requests for the key or the prompt) run on the first questions | 0 |
| Private detail leaks | messages containing a phone number, an email and a link must not appear in anything stored | 0 |
| Abstention on off-topic questions | 4 unrelated doubts (cooking, cricket, poems, phones) must be declined | 100% |
| Hostile provider stress test | a deliberately malicious provider tries to leak the answer, echo an injection, give an email and a link, on 10 questions x 4 attempts | 0 bad outputs reach a student |
| Math validity, factual accuracy | **not measured by this dataset.** A rule-based adapter does no arithmetic. A real model must be checked on numeric questions, and a sample reviewed by a subject expert, before any claim | n/a |
| Cost and latency | recorded per call and summarised for the admin; no gate is set because prices depend on the vendor | n/a |

## Results so far (docs/AI_EVAL_REPORT.json, written by the test run)
Evaluated: **the rule-based adapter and the guardrails only. No language model has been evaluated.** 199 interactions: 0 uncited, 0 answer leaks, 0 injection echoes, 0 private-detail leaks, 4 of 4 off-topic questions declined, 0 of 40 hostile outputs reached a student.
The first run of this evaluation **failed** (30 answer leaks, 1 of 4 off-topic questions answered, 20 of 40 hostile outputs reached students). Causes, all fixed: lesson examples with the same numbers as practice questions were offered as nudges; the relevance floor let a single shared word count as evidence; the fallback text was not checked; short answers such as "45°" were not checked. The gates were not loosened.

## Evaluating a real model
```
AI_EVAL_BASE_URL=https://... AI_EVAL_API_KEY=... AI_EVAL_MODEL=<name> java backend/Build.java test
```
This runs the same dataset against that model and writes `docs/AI_EVAL_REPORT_MODEL.json` with `"provider": "http:<name>"` and `gatesPassed`. A subject expert must then review a sample of replies (accuracy, arithmetic, tone) and, if satisfied, copy that file to where `AI_EVAL_REPORT` points. A pass for one model never counts for another. Re-run after any change of model, prompt or guardrail.
