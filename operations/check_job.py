"""Check a recurring systemd oneshot using only read-only service properties."""
import argparse
import subprocess
import time


JOBS = {
    "backup": ("air-local-backup", 26 * 3600),
    "cloud": ("aircloud-cron", 15 * 60),
}


def inspect_unit(name, *properties):
    output = subprocess.check_output(
        ["systemctl", "show", "--all", "--property=" + ",".join(properties), name],
        text=True,
        timeout=5,
    )
    return dict(line.split("=", 1) for line in output.splitlines() if "=" in line)


def evaluate(timer, service, now_us, max_age_s):
    """Return a short status and process exit code. Timestamps use CLOCK_MONOTONIC."""
    if timer.get("ActiveState") != "active":
        return "timer-off", 2
    state = service.get("ActiveState")
    if state in ("activating", "active"):
        return "running", 1
    if state == "failed" or service.get("Result") != "success":
        return "failed", 2
    if state != "inactive":
        return "unknown", 1
    try:
        finished = int(service.get("ExecMainExitTimestampMonotonic", ""))
    except ValueError:
        return "unknown", 1
    if not 0 < finished <= now_us:
        return "unknown", 1
    if now_us - finished > max_age_s * 1_000_000:
        return "stale", 2
    return "ok", 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("job", choices=JOBS)
    args = parser.parse_args()
    unit, max_age = JOBS[args.job]
    try:
        timer = inspect_unit(unit + ".timer", "ActiveState")
        service = inspect_unit(
            unit + ".service", "ActiveState", "Result", "ExecMainExitTimestampMonotonic"
        )
    except (OSError, subprocess.SubprocessError):
        parser.exit(1, "Cannot read systemd properties\n")
    status, code = evaluate(timer, service, time.monotonic_ns() // 1000, max_age)
    print(f"{args.job}: {status}")
    return code


if __name__ == "__main__":
    raise SystemExit(main())
