// Camera-settings advice for AI Shot on a camera whose exposure the app can set (a Sony over Wi-Fi).
// The app sends what the photographer wants to shoot and the values the camera allows right now; the AI may
// only pick from those. Mirrors Focal/AIShot/SettingsAdvice.swift and android/.../aishot/SettingsAdvice.kt.
// The apps check the answer again against the camera before showing it.

export const INTENTS = {
  auto: "Work out what the photo is about and set the camera for that.",
  portrait: "A portrait: blurred background with a wide aperture, sharp eyes, natural skin tones.",
  motion: "Something moving: a fast shutter speed (1/500 s or faster) to freeze it; raise ISO if needed.",
  landscape: "A landscape: sharp from front to back (about f/8 to f/11) at the lowest clean ISO.",
  night: "Low light, handheld: the widest aperture, a shutter speed that is still safe handheld (about 1/60 s), then raise ISO.",
  detail: "A close-up detail: enough depth of field (about f/5.6 to f/8) and a shutter fast enough to avoid shake.",
};
export const SETTINGS = ["iso", "aperture", "shutter", "white_balance", "compensation"];
export const SCENES = ["portrait", "motion", "landscape", "night", "detail", "general"];

const text = (v, max) => (typeof v === "string" ? v.replace(/[\u0000-\u001f\u007f]/g, " ").trim().slice(0, max) : null);

/** The `camera` part of a request, cleaned; null when absent or unusable. */
export function validateCamera(raw) {
  if (!raw || typeof raw !== "object") return null;
  const options = {};
  for (const key of SETTINGS) {
    const list = raw.options?.[key];
    if (!Array.isArray(list)) continue;
    const values = [...new Set(list.map((v) => text(v, 24)).filter(Boolean))].slice(0, 120);
    if (values.length) options[key] = values;
  }
  const locked = Array.isArray(raw.locked) ? raw.locked.filter((k) => SETTINGS.includes(k) && !options[k]) : [];
  if (!Object.keys(options).length && !locked.length) return null;
  const current = {};
  for (const key of SETTINGS) { const v = text(raw.current?.[key], 24); if (v) current[key] = v; }
  return { intent: INTENTS[raw.intent] ? raw.intent : "auto", mode: text(raw.mode, 32), options, current, locked };
}

export function advicePrompt(c) {
  let p = `\nThis view comes from a camera in exposure mode "${c.mode || "unknown"}". The photographer is shooting: ${INTENTS[c.intent]}\n`;
  p += "Also recommend camera settings for this photo. Choose each value ONLY from its list (exact text). Leave a setting out to keep it as it is; only change what helps.\n";
  for (const [key, values] of Object.entries(c.options)) {
    p += `- ${key}: [${values.map((v) => JSON.stringify(v)).join(", ")}]${c.current[key] ? ` (now: ${c.current[key]})` : ""}\n`;
  }
  if (c.locked.length) {
    p += `These cannot be changed in the current mode: ${c.locked.join(", ")}. If one of them matters for this photo, set "mode" to the dial letter that allows it (M, A, S or P); otherwise null.\n`;
  }
  p += `Add to the JSON: "scene": "${SCENES.join("|")}", "settings": {${Object.keys(c.options).map((k) => `"${k}": "..."`).join(", ")}}, "mode": null, "why": "why these settings, max 12 words"`;
  return p;
}

/** The advice fields of a model answer, limited to the values the camera allows. */
export function normalizeAdvice(data, c) {
  const settings = {};
  if (data.settings && typeof data.settings === "object") {
    for (const [key, values] of Object.entries(c.options)) {
      const raw = data.settings[key];
      if (raw === null || raw === undefined) continue;
      const value = String(raw).trim();
      // Exact values pass; near forms ("f/4", "1/1000s", 0.33) are passed on for the app to match against the camera.
      if (values.includes(value) || /^[-+0-9a-zA-Z./" ]{1,24}$/.test(value)) settings[key] = value;
    }
  }
  const mode = typeof data.mode === "string" && ["M", "A", "S", "P"].includes(data.mode.trim().toUpperCase()) ? data.mode.trim().toUpperCase() : null;
  const scene = SCENES.includes(String(data.scene).toLowerCase()) ? String(data.scene).toLowerCase() : "general";
  const why = text(data.why, 90) || "";
  return { scene, settings, mode, why };
}
