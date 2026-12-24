# Third-party components

Jars in `backend/libs/` are redistributed unmodified. They are the versions packaged by Ubuntu 24.04 and are **older than current releases**; upgrade them (and add a dependency scanner) before any real deployment.

| Component | Version | Licence |
|---|---|---|
| HikariCP | 2.7.9 | Apache-2.0 |
| Jackson (annotations, core, databind) | 2.14.x | Apache-2.0 |
| PostgreSQL JDBC driver | 42.7.2 | BSD-2-Clause |
| SLF4J (api, nop) | 1.7.32 | MIT |
| JUnit Platform Console Standalone (tests only) | 1.9.1 | EPL-2.0 |
| Apache PDFBox, PDFBox IO, FontBox (PDF text for content import; update 7) | 3.0.3 | Apache-2.0 |
| Apache Commons Logging (needed by PDFBox and Spring) | 1.4.0 | Apache-2.0 |
| Spring Boot (`spring-boot`, `spring-boot-web-server`, `spring-boot-tomcat`; update 8) | 4.2.1 | Apache-2.0 |
| Spring Framework (aop, beans, context, core, expression, web, webmvc) | 7.1.1 | Apache-2.0 |
| Apache Tomcat embed core, Tomcat annotations API | 11.0.30 | Apache-2.0 |
| Micrometer commons and observation (needed by Spring) | 1.18.1 | Apache-2.0 |
| Jakarta Annotations API | 3.0.0 | EPL-2.0 or GPL-2.0 with Classpath Exception |
| JSpecify | 1.0.1 | Apache-2.0 |

PDFBox and Commons Logging (update 7) and the Spring, Tomcat, Micrometer, Jakarta Annotations and JSpecify jars (update 8) were downloaded from Maven Central and their SHA-1 checksums were checked against the ones Maven Central publishes. They are current releases, unlike the Ubuntu-packaged jars above.

Web (`frontend/web`), mobile (`frontend/mobile`) and e2e (`tests/e2e`) dependencies are declared in their `package.json`/`package-lock.json` and installed with `npm ci`. Notable: React (MIT), Vite (MIT), KaTeX (MIT), Expo and React Native (MIT), Playwright (Apache-2.0), axe-core (MPL-2.0).

Original lessons, questions and figures in `content/` are demo content authored for this project; their licence field says "CC BY-NC-SA 4.0 (original), pending legal confirmation" and no third-party material is included.

## Web app fonts and icons (update 11; bundled with the web build, no CDN)
| Component | Version | Licence |
|---|---|---|
| @fontsource-variable/plus-jakarta-sans (Plus Jakarta Sans) | 5.3.1 | SIL Open Font License 1.1 (font), MIT (package) |
| @fontsource-variable/inter (Inter) | 5.3.2 | SIL Open Font License 1.1 (font), MIT (package) |
| @fontsource/stix-two-math (STIX Two Math) | 5.3.1 | SIL Open Font License 1.1 (font), MIT (package) |
| lucide-react (icons) | 1.96.0 | ISC |

