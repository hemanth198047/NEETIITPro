# Institution features: roles, privacy and limits (Phase 6)

## Who can do what
| Capability | Student | Parent | Teacher | Institute admin |
|---|---|---|---|---|
| See classes | own classes (no roster) | - | classes they teach | all classes of the institute |
| Create class, import roster, schedule sessions, mark attendance | - | - | **only classes they teach** | all classes of the institute |
| Assign a test | - | - | to **a class they teach** | to a class or the whole institute |
| Gradebook for an assignment | - | - | class assignments of their classes | all; institute-wide assignments are admin-only |
| Doubts | own doubts | **never** | doubts routed to them, their subject queue, or students in their classes | all doubts of the institute (oversight, moderation) |
| Hide a doubt message | - | - | - | yes (reason recorded) |
| Meetings | see meetings about them | request for an approved-link child; confirm | propose a time, complete | read all |
| Attendance | own record and percentage | approved-link child | mark and read for their classes | via classes |
| Accounts, seats, roles, status, roster export | - | - | - | institute only; STUDENT/TEACHER/PARENT roles only; never administrators or content staff |
Everything is limited to the person's own institute (tenant); another institute's people are indistinguishable from people who do not exist.

## Doubts
- A doubt is a **structured thread between one student and the staff it is routed to**. There is no free private messaging between adults and minors, and no public discussion board exists.
- Routing: the active teacher of that subject with the fewest open doubts; otherwise the subject queue. Teachers choose the subjects they answer. Reply expected within **24 hours** (`SLA_HOURS`); an unanswered doubt becomes "overdue", and the student (after 24 h) or any staff member can **escalate** it so the institute admin sees it.
- Photos: PNG or JPEG only, up to 2 MB, at most 3 per doubt; the **file content must match the declared type** (SVG, PDF and anything else are refused). Photos are stored in the database and shown only to people who may see the doubt. **There is no virus scanning and no OCR or handwriting review yet.**
- Moderation: anyone in a thread can report a message; only an institute admin can remove it (reason recorded and audited). Students then see "[removed by a moderator]"; admins still see the original and the reason.
- Rate limit: 10 new doubts per student per day.
- Helpfulness: the student rates an answer; the admin dashboard shows a median response time and a helpful percentage **only after 5 cases**.
- Parents cannot see doubts. **Policy decision needed:** institute admins can read every doubt and photo of their institute; retention and deletion rules are not defined.

## Live classes
**No live-streaming provider is connected.** The `MANUAL_LINK` provider lets a teacher paste an `https://` meeting link from a tool the institute already uses. NEETIITPro schedules the session, shows the link to class members, stores a replay link (visible to the class only after the teacher releases it) and a captions-available flag, and records attendance. It does not stream, record, transcribe or caption anything. A real provider adapter (for example a conferencing API) needs credentials and a decision on data location.

## Attendance
Statuses present, late, absent, excused. Marking opens when a session starts. A percentage appears only after 5 counted sessions; excused sessions are left out. Parents of an approved-link child can read it through the API (no parent screen yet).

## Accounts and passwords
Institute admins create STUDENT, TEACHER or PARENT accounts. The system generates a one-time temporary password, shown **once** to the admin to pass on privately; until the person changes it, **every endpoint except `/me`, `/me/password` and sign-out returns 403 `PASSWORD_CHANGE_REQUIRED`**. Changing a password signs out all other sessions. Disabling an account signs it out everywhere at once. Seat limits count active students and are set by the platform administrator (a licence matter, not the institute admin's).
**Not built:** email delivery of credentials, password reset/recovery, MFA, SSO, bulk user import (class roster import exists), applying the saved brand colour and title in the UI.
