import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./App";
import "@fontsource-variable/plus-jakarta-sans"; // headings (brand sheet); self-hosted, so the CSP stays font-src 'self'
import "@fontsource-variable/inter"; // body and UI
import "@fontsource/stix-two-math"; // formulas shown as text
import "./styles.css";

createRoot(document.getElementById("root")!).render(<StrictMode><App /></StrictMode>);
