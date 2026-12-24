# Offline reading and practice

## Policy
- A signed-in **student** may keep lessons and practice questions on a device for **14 days** (`validUntil` in the manifest). After that the app refuses to use them until they are refreshed. This is a policy boundary enforced by the app, **not DRM**: a determined user can read what is stored on their own phone.
- **Tests never work offline.** Timed tests need the server clock, atomic submission and answer-key secrecy. Questions that are part of a test the student is running cannot be answered offline either (the server refuses them on sync).
- Offline practice questions **include their answers and solutions** so practice works without a connection. That is why they are practice-only, are scoped to what the student may already see, and expire.
- **The server scores everything.** The device shows instant, clearly provisional feedback; on sync the server rescoring is the only one recorded. A client can never claim an answer was correct.
- **Recall checks count only when done online.** Offline reading can be synced as OPENED/READ; reading alone is not mastery.

## Downloads (resumable, integrity-checked)
1. `GET /offline/manifest[?lite=1]` lists every lesson (`LESSON`) and every concept's practice set (`QUESTIONS`) with `sha256`, `bytes`, and the validity window.
2. `GET /offline/items/{lesson|questions}/{id}[?lite=1]` returns one item. The client hashes the **raw response text** and keeps the item only if it equals the manifest hash (verified in `OfflineIT`; on the phone with `expo-crypto`). A corrupted or mid-change download is discarded.
3. A refresh downloads only items that are missing or whose hash changed, so an interrupted download resumes where it stopped. Items no longer in the manifest are deleted. If any item fails, the old validity window is kept.
4. `lite=1` (text-first mode) omits figure SVGs (alt text and captions are kept): in the demo content the lessons shrink to under half their size (`OfflineIT.textFirstMode…`).

## Sync and conflict rules (`POST /offline/sync`, up to 200 events per request)
Each event is applied independently (a bad event never discards good ones) and gets a status `APPLIED`, `DUPLICATE` or `REJECTED` with a reason.

| Situation | Rule |
|---|---|
| Same event sent twice (retry, two devices) | Idempotent by `clientEventId`: second time is `DUPLICATE`, nothing changes |
| Practice answer for a question updated after the download | Scored against the **version the student saw** (`questionVersion`), recorded with that version, and the result carries `versionDrift` and a note |
| Version named by the client was never published (draft) or does not exist | `REJECTED` (so the endpoint cannot be used to probe unpublished answer keys) |
| Question is part of a test the student is running | `REJECTED` |
| Answer older than 30 days | `REJECTED`: refresh downloads and answer again |
| Device clock in the future | Clamped to now (never trusted); evidence is otherwise placed at `answeredAt`, so mastery ordering is right |
| Lesson progress from two devices | **Monotonic merge**: OPENED < READ, a status never goes backwards, so an older OPENED can never undo READ; the self-rating from the newer timestamp wins |
| Lesson not visible to the student | `REJECTED` |
Offline answers are stored with `source = OFFLINE` and feed mastery, revision and the error notebook exactly like online ones.

## Bandwidth
- Responses over 1 KB are gzip-compressed when the client sends `Accept-Encoding: gzip`.
- Lesson and offline responses carry an `ETag`; a repeat request with `If-None-Match` gets `304` and no body. Only these public-ish responses are revalidatable (`Cache-Control: private, no-cache`); everything else stays `no-store`.
- Text-first mode is a saved profile preference on the web and a setting on the phone.

## Known limits
Entitlement is by time only (no per-plan seat model until payments, Phase 8). The manifest and sets are built on request, which is fine for hundreds of items but needs caching beyond that. Storage is AsyncStorage (not suited to hundreds of MB). Update 7 added a storage screen (what is stored, sizes, expiry, remove one item or all; removed items stay off this phone at the next refresh; answers waiting to be sent are never deleted) and background sync: `expo-background-task` asks the operating system to run a sync at most every 30 minutes (the OS decides when, often much less often on iOS), and the app also syncs when it comes back to the foreground; a setting turns both off. Downloads are only refreshed when the student asks (they can be large). **None of this has run on a phone.** Conflicts are resolved by the rules above, never by asking the student.
