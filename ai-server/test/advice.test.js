import { test } from "node:test";
import assert from "node:assert/strict";
import { normalize, validateInput } from "../src/index.js";
import { advicePrompt, validateCamera } from "../src/advice.js";

const camera = {
  intent: "motion", mode: "Program Auto",
  options: { iso: ["100", "800"], shutter: ["1/60", "1/1000"], bogus: ["x"] },
  current: { iso: "100" },
  locked: ["aperture", "iso", "nonsense"],
};

test("camera context is cleaned", () => {
  const c = validateCamera(camera);
  assert.deepEqual(Object.keys(c.options), ["iso", "shutter"]);
  assert.deepEqual(c.locked, ["aperture"]); // iso is writable, nonsense is unknown
  assert.equal(validateCamera({ intent: "x", options: {} }), null);
  assert.equal(validateCamera({ intent: "x", options: { iso: ["100"] } }).intent, "auto");
  const prompt = advicePrompt(c);
  assert.ok(prompt.includes('"1/1000"') && prompt.includes("cannot be changed in the current mode: aperture"));
});

test("advice fields come back only when a camera was sent", () => {
  const image = "A".repeat(200);
  const input = validateInput({ image, aspect: 1.5, zoom: 1, maxZoom: 4, zoomsByHand: true, camera });
  const answer = { box_2d: [100, 100, 900, 900], scene: "motion", settings: { shutter: "1/1000", aperture: "2.8" }, mode: "s", why: "Freeze it" };
  const r = normalize(answer, input);
  assert.deepEqual(r.settings, { shutter: "1/1000" }); // aperture is not offered
  assert.equal(r.mode, "S");
  assert.equal(r.scene, "motion");
  const phone = normalize(answer, validateInput({ image, aspect: 0.75 }));
  assert.equal(phone.settings, undefined);
});
