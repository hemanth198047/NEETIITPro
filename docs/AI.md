# Optional AI (Phase 7)

**NEETIITPro is complete without AI.** Everything here is off by default, can be turned off at three levels, and has a plain non-AI answer for every failure.

## What exists
| Helper | For | What it does | What it never does |
|---|---|---|---|
| Tutor (`POST /ai/tutor`) | students | Hint-first Socratic help on a practice question: level 1 a nudge, then the question's approved hints one by one, and the approved solution only after the student has answered the question or used every hint | Reveal the answer earlier; work during a test; use anything that is not approved material |
| Plan explanation (`POST /ai/plan/explain`) | students | Restates, in plain words, why the planner put an item in the plan | Predict an exam score or invent a reason |
| Doubt suggestions (`POST /ai/doubts/{id}/suggest`) | teachers, admins | Related approved lessons and an editable draft | Send anything: it is a draft only |
| Report a reply (`POST /ai/interactions/{id}/report`) | students | Flags the reply and puts it in front of a teacher as a doubt | |

| Translation drafts (`POST /ai/translate-draft`) | content authors (switch "authoring", off by default) | A Hindi or Telugu machine draft of a lesson, question or passage, using approved glossary terms. The structure is kept or the reply is refused; option ids never change; missing numbers are flagged | Save or publish anything: the author saves it as MACHINE_ASSISTED and a second person must approve it |
| Draft questions (`POST /ai/question-draft`) | content authors (same switch) | One original question from the published lessons of a concept, checked by the normal question rules | Save itself: when the author saves it, it is marked `AI_DRAFT` and goes through the normal review |
| Photo doubts | teachers (doubt suggestions) | With `AI_VISION=true` and a vision-capable `http` model, the student's first photo is sent with the doubt | Send a photo to a text-only model; the notes say whether the photo was read |

Update 7 (batch 2) added the last three. They were tested with the rule-based adapter (which does not translate and only writes a template question) and a fake AI server; no real model has been used or evaluated for them. Learner-facing "language help" (explaining a question in Hindi or Telugu) was not built: unreviewed machine text in front of students conflicts with the review rules in docs/LAUNCH.md.

## The switches (all must be on)
1. **Platform:** `AI_ENABLED=true` and a provider (`AI_PROVIDER`).
2. **Institute:** the institute admin turns AI on and chooses which helpers (Institute page). Turning it on is a decision about how students' questions are handled.
3. **Person:** each student can switch the helpers off for themselves (Dashboard); the switch always stays visible so they can turn them back on.
`GET /ai/status` tells the screen which one is off and why, in plain words.

## Providers (provider-neutral)
`AiProvider` is the only seam. Available adapters:
- `none`: AI unavailable.
- `extractive` ("dev-extractive"): **not a language model.** It assembles hint-first replies from approved material with fixed templates, so every feature, limit, citation and guardrail can be exercised and evaluated without any external service. Replies are labelled "not an AI model".
- `http`: any service that accepts the common chat-completions JSON (`AI_BASE_URL/v1/chat/completions`). **Tested only against a local fake server; never run against a real vendor; no model has been evaluated.** Claude, Cursor or Codex development subscriptions are not production API credentials: you need a separately provisioned key, quota and budget.

## How every request is handled
availability (all switches) -> per-person limit (6 a minute, and a daily limit the admin sets) -> cache (per institute, 24 hours) -> monthly budget check -> provider call with a timeout -> **guardrails** -> reply with citations, or a non-AI answer.
- **Evidence only:** the model is given numbered evidence blocks (approved, published lesson passages the person may see, the question's approved hints, and the solution only when allowed) and must cite them (`[E1]`). Answers must cite only evidence it was given; uncited answers are rejected; "INSUFFICIENT_EVIDENCE" becomes an honest "nothing approved covers this".
- **Answer protection:** before an answer is allowed, any material that already states the question's answer is removed from the evidence (a lesson example with the same numbers, for instance), and any model output that states it is blocked, compared with punctuation ignored and with short numeric answers like "45°" included.
- **Prompt injection:** the student's words and all content are placed in `<data>` blocks with angle brackets neutralised; the system prompt says data is never instructions; and outputs that echo injection phrases or system-prompt talk are blocked. This reduces the risk; it cannot prove a model will never be fooled, which is why a model must pass the evaluation.
- **Privacy:** emails, phone numbers and links are removed from what the student types before it is sent or stored; names, emails and ids are never part of a prompt; outputs containing contact details or links that were not in the evidence are blocked.
- **Metering and audit:** every call writes a usage row (feature, provider, model, status, tokens, cost, time, never the text); settings changes are audited; the admin sees counts, cost and median time (after 5 calls). Refusals and rate limits are recorded.
- **Failures are invisible to learning:** provider error, timeout, budget, a blocked answer or a daily limit never stops practice: the student gets the approved hint or lesson text directly, labelled as shown without AI.
- **Integrity:** AI never publishes content, changes a score or mark, or creates an official announcement; there is no code path for it. The tutor refuses questions that are part of a test the student is taking.

## Production gate
Outside `APP_ENV=dev`, a real provider is **refused** unless `AI_EVAL_REPORT` points to a file with `"gatesPassed": true` for that exact provider and model name (see docs/AI_EVAL.md). Until then the status reads "not allowed in production".

## Legal and policy
Sending students' question text to an external service needs legal review for minors and a decision on data location and retention before any real provider is enabled. None of that has been done.
