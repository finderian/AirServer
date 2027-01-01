"""Сбор данных для ряда Snapshot.series. Запускается без прав администратора."""
import argparse
import json
import time
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Counters:
    total: int
    idle: int
    rx: int
    tx: int
    stamp: float


def point(previous: Counters, current: Counters, temperature: int | None,
          ram: int, total_ram: int) -> list | None:
    elapsed = current.stamp - previous.stamp
    ticks = current.total - previous.total
    idle = current.idle - previous.idle
    rx, tx = current.rx - previous.rx, current.tx - previous.tx
    if elapsed <= 0 or ticks <= 0 or not 0 <= idle <= ticks or min(rx, tx) < 0:
        return None
    if total_ram <= 0 or not 0 <= ram <= total_ram:
        return None
    return [
        round(100 * (ticks - idle) / ticks, 1),
        temperature,
        round(100 * ram / total_ram, 1),
        round(rx * 8 / 1e6 / elapsed, 4),
        round(tx * 8 / 1e6 / elapsed, 4),
    ]


def counters(interface: str) -> Counters:
    if Path(interface).name != interface or interface in ("", ".", ".."):
        raise ValueError("Укажите имя сетевого интерфейса")
    stats = Path("/sys/class/net") / interface / "statistics"
    cpu = list(map(int, Path("/proc/stat").read_text().splitlines()[0].split()[1:9]))
    return Counters(sum(cpu), cpu[3] + cpu[4], int((stats / "rx_bytes").read_text()),
                    int((stats / "tx_bytes").read_text()), time.monotonic())


def sample(interface: str) -> list | None:
    first = counters(interface)
    time.sleep(1)
    second = counters(interface)
    mem = {line.split(":")[0]: int(line.split()[1]) * 1024
           for line in Path("/proc/meminfo").read_text().splitlines()
           if line.startswith(("MemTotal:", "MemAvailable:"))}
    temperature = None
    for name in Path("/sys/class/hwmon").glob("*/name"):
        try:
            if name.read_text().strip() == "coretemp":
                temperature = round(int(name.with_name("temp1_input").read_text()) / 1000)
                break
        except (OSError, ValueError):
            continue
    return point(first, second, temperature, mem["MemTotal"] - mem["MemAvailable"], mem["MemTotal"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("interface", help="Интерфейс из /sys/class/net")
    args = parser.parse_args()
    row = sample(args.interface)
    print(json.dumps({"series": [row] if row else []}))
