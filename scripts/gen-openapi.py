#!/usr/bin/env python3
"""Regenerates packages/contracts/openapi.json from the Spring @GetMapping/@PostMapping/@PutMapping/@DeleteMapping routes in backend/src/main/java. Then run check-contract.py."""
import json, pathlib, re, collections
root = pathlib.Path(__file__).resolve().parent.parent
routes = sorted({(m, p) for f in (root / "backend/src/main/java").rglob("*.java") for m, p in ((m.upper(), p) for m, p in re.findall(r'@(Get|Post|Put|Delete)Mapping\("([^"]+)"\)', f.read_text()))}, key=lambda x: (x[1], x[0]))
TAGS = {"auth": "Identity", "me": "Identity", "parent": "Family", "lessons": "Lessons", "practice": "Practice", "studio": "Studio", "tests": "Assessments",
        "attempts": "Assessments", "progress": "Progress", "dashboard": "Progress", "exam-profiles": "Curriculum", "sources": "Curriculum", "admin": "Curriculum",
        "curriculum": "Curriculum", "feedback": "Studio", "glossary": "Studio", "health": "Operations", "ready": "Operations", "system": "Operations",
        "metrics": "Operations", "billing": "Billing", "dev": "Operations", "announcements": "Operations", "branding": "Operations", "support": "Support",
        "community": "Community", "integration": "Integration", "i18n": "Interface strings", "assets": "Studio", "leaderboard": "Study tools", "office-hours": "Classes",
        "classes": "Classes", "sessions": "Classes", "live": "Classes", "teacher": "Teaching", "launch": "Launch", "doubts": "Doubts", "meetings": "Meetings", "clarity": "Launch",
        "notifications": "Notifications", "sources": "Curriculum", "ai": "AI", "diagnostic": "Planning", "notebook": "Planning", "plan": "Planning", "revision": "Planning", "offline": "Offline"}
STUDY = r"/me/(bookmarks|highlights|notes|formulas|search|flashcards|daily-practice|pyq|study-sessions|milestones|leaderboard|calibration|sharing|rubric-scores|topic-plan|omr)(/|$)"
OPS = r"/admin/(audit|announcements|flags|support|providers|usage|campuses|classes/\{cid\}/campus|branding|api-keys|notifications|sources|source-checks)(/|$)"
# no session needed: sign-in steps, recovery, the payment provider's signed webhook, the token-protected metrics, and the dev-only outbox
PUBLIC = {"/api/v1/auth/login", "/api/v1/health", "/api/v1/ready", "/api/v1/system", "/api/v1/auth/mfa", "/api/v1/auth/forgot", "/api/v1/auth/reset",
          "/api/v1/billing/webhook/{provider}", "/api/v1/metrics", "/api/v1/dev/outbox", "/api/v1/legal/notices", "/api/v1/i18n/{lang}", "/api/v1/auth/verify-email"}
paths = collections.OrderedDict()
for m, p in routes:
    seg = p.split("/")[3]
    params = re.findall(r"\{(\w+)\}", p)
    tag = "Assessments" if "/test-pairs" in p else "Notices" if "notices" in p and "/legal" not in p and "legal-notices" not in p else "Billing" if "/billing" in p or p.endswith("/entitlement") or re.search(r"/admin/(tax|plans)", p) else "Privacy" if re.search(r"/(legal|legal-notices|date-of-birth|guardian-status)(/|$)", p) else "Privacy" if re.search(r"/(privacy|retention|consents?|export|deletion-request)(/|$)", p) else "Security" if re.search(r"/(mfa|forgot|reset|security)(/|$)", p) else "Study tools" if re.search(STUDY, p) else "Operations" if re.search(OPS, p) else TAGS.get(seg, "Other")
    op = {"tags": [tag], "operationId": m.lower() + "".join(w.title() for w in re.sub(r"[{}]", "", p[8:]).replace("-", "/").replace(".", "/").split("/") if w),
          "responses": {"200": {"description": "OK"}, **{c: {"$ref": "#/components/responses/Error"} for c in ("400", "401", "403", "404")}},
          "security": [] if p in PUBLIC else [{"apiKeyAuth": []}] if p.startswith("/api/v1/integration/") else [{"cookieAuth": []}, {"bearerAuth": []}]}
    if params: op["parameters"] = [{"name": n, "in": "path", "required": True, "schema": {"type": "string"}} for n in params]
    if m in ("POST", "PUT"): op["requestBody"] = {"required": False, "content": {"application/json": {"schema": {"type": "object"}}}}
    paths.setdefault(p[7:], {})[m.lower()] = op
spec = {"openapi": "3.0.3", "info": {"title": "NEETIITPro API", "version": "0.3.0", "description": "Every route registered in backend/src/main/java is listed (checked by scripts/check-contract.py). Request/response schemas are intentionally loose. The web and mobile apps use a client generated from this file by scripts/gen-api-client.mjs: routes and path parameters are typed, bodies are not (ARC-04). Login returns the session token in the body only when the request carries header X-NeetIITPro-Client: mobile."},
        "servers": [{"url": "http://localhost:8080/api/v1"}], "paths": paths,
        "components": {"securitySchemes": {"cookieAuth": {"type": "apiKey", "in": "cookie", "name": "neetiitpro_session"}, "bearerAuth": {"type": "http", "scheme": "bearer"},
                                               "apiKeyAuth": {"type": "apiKey", "in": "header", "name": "Authorization", "description": "Institute integration key, sent as 'ApiKey <key>'. Read-only, scoped (roster:read, gradebook:read, attendance:read)."}},
                       "responses": {"Error": {"description": "Error body {error, message, requestId}", "content": {"application/json": {"schema": {"type": "object", "properties": {"error": {"type": "string"}, "message": {"type": "string"}, "requestId": {"type": "string"}}}}}}}}}
(root / "packages/contracts/openapi.json").write_text(json.dumps(spec, indent=1) + "\n")
print(len(routes), "routes written")
