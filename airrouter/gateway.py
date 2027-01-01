"""Проверка отметки контроллера перед показом режима в AirPanel."""

from collections.abc import Mapping
from math import isfinite


def gateway_mode(
    status: Mapping[str, object], *, now: float, main_pid: int, max_age: float
) -> str | None:
    """Время снимка и now должны относиться к одним монотонным часам."""
    pid = status.get("pid")
    if type(pid) is not int or pid <= 0 or pid != main_pid:
        return None

    stamp = status.get("stamp")
    if type(stamp) not in (int, float) or not isfinite(stamp):
        return None
    if not 0 <= now - stamp < max_age:
        return None

    mode = status.get("mode")
    return mode if isinstance(mode, str) and mode else None
