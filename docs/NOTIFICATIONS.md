# Notifications

**Status: preferences, quiet hours, an outbox and a provider seam exist. No notification is delivered to any phone.** The only adapter is `DevLoggingPushAdapter`, which writes a log line (never the device token). Real delivery needs Firebase Cloud Messaging and Apple Push Notification service credentials, the `expo-notifications` native module and a scheduler, none of which exist here. Outbox rows handled by the dev adapter are marked `LOGGED_DEV`, never `SENT`.

## What exists
- `POST /me/devices` (platform ANDROID or IOS, push token), idempotent per token; `DELETE /me/devices/{id}` (owner only).
- `GET/PUT /me/notification-prefs`: revision reminders, test-window reminders, content-report updates (all on by default; a switched-off category is never queued).
- Quiet hours come from the study profile (IST). They may wrap midnight (22:00-06:00). A notification created during quiet hours stays `PENDING` with `deliver_after` set to the end of the window (`QuietHoursTest`, `NotificationIT`).
- `POST /admin/notifications/run` (institute or platform admin): queues one revision reminder per student per day (when a topic is due, `revision-rules-v1`) and one reminder for each assigned test closing within 24 hours that the student has not attempted; then hands due rows to the adapter. De-duplicated by key. `GET /me/notifications` is a student's in-app inbox.
- **No private detail on a lock screen:** text never contains scores, answers or "wrong" (tested).

## Not built
Real adapters; a scheduler (the run endpoint is manual until Phase 8 operations); email and SMS (SMS needs an approved provider and opt-in); parent notifications; per-class announcements; delivery receipts and retry policy; unsubscribe links.
