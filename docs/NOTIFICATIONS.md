# Notifications

**Status: everything is built; nothing is delivered until the owner configures real providers.** By default every channel uses a development adapter that only logs (outbox rows are marked `LOGGED_DEV`, never `SENT`). The real adapters (Expo push, SMTP email, a JSON SMS gateway) were tested **only against fake local servers** (`ProvidersIT`).

## Channels and adapters
| Channel | Setting | Real adapter | Needs |
|---|---|---|---|
| Push | `PUSH_PROVIDER=expo` | `ExpoPushAdapter` (Expo forwards to FCM and APNs); removes a phone that answers DeviceNotRegistered | The app built with an EAS project id; FCM/APNs credentials in the Expo account; optional `EXPO_ACCESS_TOKEN` |
| Email | `EMAIL_PROVIDER=smtp` | `SmtpEmailProvider` (STARTTLS or implicit TLS, AUTH PLAIN, UTF-8; refuses a password without TLS except to this machine; never stores the body) | An SMTP account (SES, SendGrid, Zoho, own server), `EMAIL_FROM` on a domain with SPF/DKIM |
| SMS | `SMS_PROVIDER=http` | `SmsProvider.HttpJson` (POST {to, message, sender, templateId} with a Bearer key; message cut to 300 characters) | A gateway account and **DLT registration** of the sender and every template (Indian rules) |

Email notifications go only to addresses the user has confirmed (update 7, ID-06); others are recorded as `SKIPPED_UNVERIFIED`. Password-reset and confirmation links are sent regardless (they are how an address gets confirmed).

## Phones and the in-app inbox
- `POST /me/devices` registers a phone for push (platform `ANDROID` or `IOS`, the Expo push token). Registering the same token again only refreshes it (one row per person and token). `DELETE /me/devices/{did}` removes a phone; only its owner can.
- `GET /me/notifications` is a person's in-app inbox: the same notifications, newest first, whether or not a push or email was delivered.

## Who gets what
- Students: revision due, test closing within 24 hours, office hours cancelled, paper answers to check, support replies, announcements.
- Parents: the weekly summary (limited by what the student shares), support replies.
- Preferences (`GET/PUT /me/notification-prefs`): each category, plus "also by email" (on) and "also by SMS" (off; needs a phone number in international form, `PUT /me/phone`; removing the number switches SMS off).
- Quiet hours (study profile, IST, may wrap midnight) delay delivery to the end of the window.
- No private detail on a lock screen: text never contains scores, answers or "wrong" (tested).

## Delivery
- Background jobs start with the server (`NOTIFY_EVERY_MINUTES`, default 5; 0 = off): delivery every few minutes, reminders for every institute hourly, weekly summaries from Monday 08:00 IST (once per ISO week by dedupe key). `POST /admin/notifications/run` does the same for one institute at once.
- A due row is **claimed** (`SENDING`) in a short transaction with `SKIP LOCKED`, then sent **outside** any transaction, so overlapping runs never send twice and a slow provider holds no database locks. A failed send is retried up to 3 times (5, then 10 minutes later), then `FAILED`. A row left `SENDING` by a crash is reclaimed after 15 minutes (`NotificationDeliveryIT`).
- Retention: processed rows are purged after 90 days.

## Not built / not verified
No delivery receipts beyond the provider's answer; no unsubscribe links in email (people change preferences in the app); nothing has been sent to a real phone, inbox or SMS gateway.
