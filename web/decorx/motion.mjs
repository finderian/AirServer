// Явное решение посетителя имеет приоритет над системной настройкой.
export function motionEnabled(preference, reduced) {
  return preference === null ? !reduced : preference === "on";
}

export function followMotion({ media, button, render, storage }) {
  const key = "decorx-motion";
  let choice = null;
  try {
    choice = storage.getItem(key);
  } catch {
    // Без доступа к хранилищу настройка действует до перезагрузки.
  }

  const update = () => {
    const enabled = motionEnabled(choice, media.matches);
    button.setAttribute("aria-pressed", String(!enabled));
    render(enabled);
  };
  const toggle = () => {
    choice = motionEnabled(choice, media.matches) ? "off" : "on";
    update();
    try {
      storage.setItem(key, choice);
    } catch {
      // Для текущей страницы выбор уже сохранён в памяти.
    }
  };
  const onSystemChange = () => {
    if (choice === null) update();
  };

  update();
  button.addEventListener("click", toggle);
  media.addEventListener("change", onSystemChange);
  return () => {
    button.removeEventListener("click", toggle);
    media.removeEventListener("change", onSystemChange);
  };
}
