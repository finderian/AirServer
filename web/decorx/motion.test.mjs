import { test } from "node:test";
import assert from "node:assert/strict";
import { followMotion, motionEnabled } from "./motion.mjs";

test("Явный выбор приоритетнее системной настройки", () => {
  assert.equal(motionEnabled(null, true), false);
  assert.equal(motionEnabled(null, false), true);
  assert.equal(motionEnabled("on", true), true);
  assert.equal(motionEnabled("off", false), false);
});

test("Без хранилища переключатель работает до выхода со страницы", () => {
  const button = new EventTarget();
  button.setAttribute = (name, value) => { button[name] = value; };
  const media = new EventTarget();
  media.matches = false;
  const states = [];
  const fail = () => { throw new Error("Storage unavailable"); };
  const stop = followMotion({
    button, media, storage: { getItem: fail, setItem: fail },
    render: state => states.push(state),
  });

  media.matches = true;
  media.dispatchEvent(new Event("change"));
  assert.equal(button["aria-pressed"], "true");
  button.dispatchEvent(new Event("click"));
  assert.equal(button["aria-pressed"], "false");
  media.dispatchEvent(new Event("change"));
  stop();
  button.dispatchEvent(new Event("click"));
  assert.deepEqual(states, [true, false, true]);
});
