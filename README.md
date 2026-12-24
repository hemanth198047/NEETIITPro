# NEETIITPro

A learning platform for NEET-UG, JEE Main and JEE Advanced preparation, for students, parents, teachers and institutes.

**Start here: [START_HERE.md](START_HERE.md).** Once Java 21, Node.js 20+ and Docker Desktop are installed, one command builds and starts everything:

| | Windows | macOS / Linux |
|---|---|---|
| Start / stop on this computer | `START.cmd` / `STOP.cmd` | `./scripts/start.sh` / `./scripts/stop.sh` |
| Phone app (Expo Go) | `START-MOBILE.cmd` | `./scripts/mobile.sh` |
| Staging in Docker (http://localhost:8090) | `START-STAGING.cmd` / `STOP-STAGING.cmd` | `./scripts/start.sh staging` / `./scripts/stop.sh staging` |
| Production (Linux server, owner's decision) | - | `./scripts/start.sh production` / `./scripts/stop.sh production` |

Then open http://localhost:8080. Development accounts use the password `NEETIITPro#Dev2026` and exist only on your own computer.

More: [docs/STATUS.md](docs/STATUS.md) (what is done and what is not), [docs/RUNBOOK.md](docs/RUNBOOK.md), [docs/MASTER_SPEC.md](docs/MASTER_SPEC.md), [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md). Licence: [LICENSE](LICENSE) (MIT) for this project's code; bundled libraries keep their own licences ([THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)).
