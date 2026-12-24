import { useState } from "react";
import { Answer, ClientQuestion } from "./ui";
import { LANGS, useI18n } from "../i18n";

/**
 * ASM-07 CBT pieces shared by the test runner: the instructions screen, the NTA-style palette state, the virtual
 * numeric keypad, and linked-passage / bilingual question text (CNT-09). Marks never depend on any of these.
 */
export type PaletteState = "notVisited" | "notAnswered" | "answered" | "marked" | "answeredMarked";
export function paletteState(visited: boolean, answered: boolean, marked: boolean): PaletteState {
  if (answered && marked) return "answeredMarked";
  if (marked) return "marked";
  if (answered) return "answered";
  return visited ? "notAnswered" : "notVisited";
}
export const STATE_KEYS: Record<PaletteState, "cbt.notVisited" | "cbt.notAnswered" | "cbt.answered" | "cbt.marked" | "cbt.answeredMarked"> = {
  notVisited: "cbt.notVisited", notAnswered: "cbt.notAnswered", answered: "cbt.answered", marked: "cbt.marked", answeredMarked: "cbt.answeredMarked",
};

export function Instructions({ title, questionCount, minutes, schemeLabel, pairNote, onBegin, busy }: {
  title: string; questionCount: number; minutes: number; schemeLabel: string; pairNote?: string; busy: boolean;
  onBegin(lang: string, bilingual: boolean): void;
}) {
  const { t, lang: uiLang } = useI18n();
  const [lang, setLang] = useState<string>(uiLang);
  const [bilingual, setBilingual] = useState(false);
  const [agreed, setAgreed] = useState(false);
  return (
    <section className="card cbt-instructions" aria-labelledby="ins-h">
      <h2 id="ins-h">{t("cbt.instructionsTitle", { title })}</h2>
      {pairNote ? <p className="notice">{pairNote}</p> : null}
      <ul>
        <li>{t("cbt.insQuestions", { n: questionCount, m: minutes })}</li>
        <li>{t("cbt.insClock")}</li>
        <li>{t("cbt.insPalette")}</li>
        <li>{t("cbt.insMarked")}</li>
        <li>{t("cbt.insLanguage")}</li>
        <li>{t("cbt.insScheme", { scheme: schemeLabel })}</li>
      </ul>
      <Legend />
      <div className="field">
        <label htmlFor="paper-lang">{t("cbt.paperLanguage")}</label>
        <select id="paper-lang" value={lang} onChange={(e) => setLang(e.target.value)}>
          {LANGS.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
        </select>
        <p className="hint-text">{t("cbt.paperLanguageHelp")}</p>
      </div>
      {lang !== "en" ? <label className="check"><input type="checkbox" checked={bilingual} onChange={(e) => setBilingual(e.target.checked)} /> {t("cbt.showEnglish")}</label> : null}
      <label className="check"><input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} /> {t("cbt.declaration")}</label>
      <div className="row"><button className="btn" disabled={!agreed || busy} onClick={() => onBegin(lang, lang !== "en" && bilingual)}>{t("cbt.begin")}</button></div>
    </section>
  );
}

export function Legend({ counts }: { counts?: Record<PaletteState, number> }) {
  const { t } = useI18n();
  return (
    <ul className="cbt-legend" aria-label={t("cbt.legend")}>
      {(Object.keys(STATE_KEYS) as PaletteState[]).map((s) => (
        <li key={s}><i className={"pal " + s} aria-hidden="true">{counts ? counts[s] : ""}</i> {t(STATE_KEYS[s])}{counts ? ` (${counts[s]})` : ""}</li>
      ))}
    </ul>
  );
}

/** On-screen keypad for numerical answers, as in the NTA CBT. Typing on a keyboard still works. */
export function Keypad({ answer, onChange, disabled }: { answer: Answer; onChange(a: Answer): void; disabled?: boolean }) {
  const { t } = useI18n();
  const v = answer && "value" in answer ? answer.value : "";
  const set = (s: string) => onChange(s === "" ? null : { value: s });
  const press = (k: string) => {
    if (k === "back") return set(v.slice(0, -1));
    if (k === "clear") return set("");
    if (k === "-") return set(v.startsWith("-") ? v.slice(1) : "-" + v);
    if (k === "." && v.includes(".")) return;
    if (v.replace(/[-.]/g, "").length >= 12) return;
    set(v + k);
  };
  const keys = ["7", "8", "9", "4", "5", "6", "1", "2", "3", "0", ".", "-"];
  return (
    <div className="keypad" role="group" aria-label={t("cbt.keypad")}>
      {keys.map((k) => <button key={k} type="button" className="btn quiet" disabled={disabled} onClick={() => press(k)} aria-label={k === "-" ? t("cbt.keyMinus") : k === "." ? t("cbt.keyPoint") : k}>{k === "-" ? "±" : k}</button>)}
      <button type="button" className="btn quiet" disabled={disabled} onClick={() => press("back")}>{t("cbt.keyBack")}</button>
      <button type="button" className="btn quiet" disabled={disabled} onClick={() => press("clear")}>{t("cbt.keyClear")}</button>
    </div>
  );
}

/** The linked passage (if any), then the stem; with a bilingual view the English text sits beside the translation. */
export function QuestionText({ q, stemId }: { q: ClientQuestion; stemId?: string }) {
  const { t } = useI18n();
  const both = !!q.english;
  return (
    <>
      {q.passage ? (
        <section className="passage" aria-label={t("cbt.passage")}>
          <h3>{t("cbt.passage")}: {q.passage.title}</h3>
          <div className={both && q.passage.english ? "bilingual" : undefined}>
            <p lang={q.passage.language}>{q.passage.body}</p>
            {q.passage.english ? <p lang="en" className="en">{q.passage.english.body}</p> : null}
          </div>
        </section>) : null}
      <div className={both ? "bilingual" : undefined}>
        <p className="stem" id={stemId} lang={q.language}>{q.stem}</p>
        {q.english ? <div lang="en" className="en"><p className="stem">{q.english.stem}</p>
          {q.english.options?.length ? <ul className="small">{q.english.options.map((o) => <li key={o.id}><b>{o.id}.</b> {o.text}</li>)}</ul> : null}</div> : null}
      </div>
      {q.translationNote ? <p className="small muted">{q.translationNote}</p> : null}
    </>
  );
}
