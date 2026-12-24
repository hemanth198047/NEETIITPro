/** Reads a chosen file as base64 (without the data: prefix) for the JSON upload API. */
export function fileToBase64(f: File): Promise<string> {
  return new Promise((ok, fail) => {
    const r = new FileReader();
    r.onload = () => { const s = String(r.result); ok(s.slice(s.indexOf(",") + 1)); };
    r.onerror = () => fail(r.error ?? new Error("Could not read the file"));
    r.readAsDataURL(f);
  });
}
