"""Суточные итоги AirRouter. Один журнал на один источник счётчиков."""

from dataclasses import dataclass, field
from datetime import date
from typing import Literal


Pair = tuple[int, int]  # принятые и переданные байты


def delta(current: int, previous: int) -> int:
    """Если счётчик сбросили, учитываем байты, набранные с нуля."""
    return current - previous if current >= previous else current


@dataclass
class Traffic:
    source: Literal["wan", "clients"]
    last: dict[str, Pair] = field(default_factory=dict, init=False)
    days: dict[date, dict[str, Pair]] = field(default_factory=dict, init=False)

    def observe(
        self, day: date, rows: dict[str, Pair], *, reset_after: bool = False
    ) -> None:
        """Принять полный снимок перед возможной пересборкой правил учёта."""
        bucket = self.days.setdefault(day, {})
        for key, pair in rows.items():
            # Интерфейс мог работать до старта учёта. Правила клиентов
            # создаёт сам контроллер, поэтому их первый отсчёт начинается с нуля.
            baseline = (0, 0) if self.source == "clients" else pair
            old_rx, old_tx = self.last.get(key, baseline)
            rx, tx = bucket.get(key, (0, 0))
            bucket[key] = rx + delta(pair[0], old_rx), tx + delta(pair[1], old_tx)

        self.last = {} if reset_after else rows.copy()
        if len(self.days) > 400:
            del self.days[min(self.days)]
