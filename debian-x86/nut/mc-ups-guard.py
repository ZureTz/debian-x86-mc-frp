#!/usr/bin/env python3
"""Data-driven UPS monitor that gracefully stops Minecraft and shuts down Debian on sustained power loss."""
import argparse
import math
import os
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path

DEFAULT_CONF_PATH = Path("/etc/nut/mc-ups-guard.conf")
MC_CMD = Path("/home/mc/server/mc-cmd.sh")

# Calibrated Peukert reference matching ups.conf runtimecal = "180,100,480,50"
REF_SEC_FULL = 180.0
REF_SEC_HALF = 480.0
PEUKERT_EXP = math.log(REF_SEC_HALF / REF_SEC_FULL) / math.log(100.0 / 50.0)


@dataclass
class GuardConfig:
    ups_target: str = "ups@127.0.0.1"
    poll_online_sec: float = 5.0
    poll_onbatt_sec: float = 2.0
    outage_debounce_sec: float = 10.0
    min_wait_sec: int = 45
    max_wait_sec: int = 480
    shutdown_reserve_sec: int = 120
    runtime_derate_factor: float = 0.55
    wait_budget_fraction: float = 0.45
    low_voltage_floor: float = 11.40
    low_charge_floor: float = 35.0
    low_runtime_floor_sec: int = 180
    use_nut_fsd: bool = True


@dataclass
class UpsTelemetry:
    status_tokens: set[str]
    battery_voltage: float | None
    battery_charge: float | None
    battery_runtime_raw: float | None
    ups_load: float
    input_voltage: float | None
    output_voltage: float | None

    @property
    def is_online(self) -> bool:
        return "OL" in self.status_tokens and "OB" not in self.status_tokens

    @property
    def is_on_battery(self) -> bool:
        return "OB" in self.status_tokens and "OL" not in self.status_tokens

    @property
    def is_low_battery_hw(self) -> bool:
        return "LB" in self.status_tokens


@dataclass
class PowerEvaluation:
    est_runtime_sec: int
    wait_budget_sec: int
    immediate_reason: str | None


def log(msg: str) -> None:
    print(f"[MC-UPS-GUARD] {msg}", flush=True)


def load_config(path: Path = DEFAULT_CONF_PATH) -> GuardConfig:
    cfg = GuardConfig()
    if not path.is_file():
        return cfg
    kv: dict[str, str] = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        kv[k.strip()] = v.strip()
    cfg.ups_target = kv.get("UPS_TARGET", cfg.ups_target)
    cfg.poll_online_sec = float(kv.get("POLL_ONLINE_SEC", cfg.poll_online_sec))
    cfg.poll_onbatt_sec = float(kv.get("POLL_ONBATT_SEC", cfg.poll_onbatt_sec))
    cfg.outage_debounce_sec = float(kv.get("OUTAGE_DEBOUNCE_SEC", cfg.outage_debounce_sec))
    cfg.min_wait_sec = int(kv.get("MIN_WAIT_SEC", cfg.min_wait_sec))
    cfg.max_wait_sec = int(kv.get("MAX_WAIT_SEC", cfg.max_wait_sec))
    cfg.shutdown_reserve_sec = int(kv.get("SHUTDOWN_RESERVE_SEC", cfg.shutdown_reserve_sec))
    cfg.runtime_derate_factor = float(kv.get("RUNTIME_DERATE_FACTOR", cfg.runtime_derate_factor))
    cfg.wait_budget_fraction = float(kv.get("WAIT_BUDGET_FRACTION", cfg.wait_budget_fraction))
    cfg.low_voltage_floor = float(kv.get("LOW_VOLTAGE_FLOOR", cfg.low_voltage_floor))
    cfg.low_charge_floor = float(kv.get("LOW_CHARGE_FLOOR", cfg.low_charge_floor))
    cfg.low_runtime_floor_sec = int(kv.get("LOW_RUNTIME_FLOOR_SEC", cfg.low_runtime_floor_sec))
    cfg.use_nut_fsd = kv.get("USE_NUT_FSD", "true").lower() in ("1", "true", "yes", "on")
    return cfg


def parse_float(d: dict[str, str], key: str) -> float | None:
    v = d.get(key)
    if v is None:
        return None
    try:
        return float(v)
    except ValueError:
        return None


def query_upsc(target: str) -> UpsTelemetry | None:
    try:
        out = subprocess.check_output(
            ["upsc", target], stderr=subprocess.DEVNULL, timeout=8
        ).decode("utf-8", errors="replace")
    except Exception as exc:
        log(f"WARN: upsc {target} query failed: {exc}")
        return None

    kv: dict[str, str] = {}
    for line in out.splitlines():
        if ":" in line:
            k, v = line.split(":", 1)
            kv[k.strip()] = v.strip()

    status_raw = kv.get("ups.status", "").strip()
    if not status_raw:
        log("WARN: upsc returned empty ups.status; ignoring poll.")
        return None

    load_val = parse_float(kv, "ups.load")
    return UpsTelemetry(
        status_tokens=set(status_raw.split()),
        battery_voltage=parse_float(kv, "battery.voltage"),
        battery_charge=parse_float(kv, "battery.charge"),
        battery_runtime_raw=parse_float(kv, "battery.runtime"),
        ups_load=load_val if load_val is not None else 15.0,
        input_voltage=parse_float(kv, "input.voltage"),
        output_voltage=parse_float(kv, "output.voltage"),
    )


def evaluate_telemetry(t: UpsTelemetry, cfg: GuardConfig) -> PowerEvaluation:
    eff_load = min(max(t.ups_load, 10.0), 100.0)
    charge_pct = t.battery_charge
    if charge_pct is None and t.battery_voltage is not None:
        charge_pct = max(0.0, min(100.0, (t.battery_voltage - 10.6) / (13.6 - 10.6) * 100.0))
    if charge_pct is None:
        charge_pct = 100.0
    charge_frac = min(max(charge_pct / 100.0, 0.05), 1.0)

    peukert_full = REF_SEC_FULL * ((100.0 / eff_load) ** PEUKERT_EXP)
    peukert_est = peukert_full * cfg.runtime_derate_factor * charge_frac

    if t.battery_runtime_raw is not None and t.battery_runtime_raw > 0:
        est_runtime = int(min(t.battery_runtime_raw, peukert_est))
    else:
        est_runtime = int(peukert_est)

    usable = max(0, est_runtime - cfg.shutdown_reserve_sec)
    raw_budget = int(usable * cfg.wait_budget_fraction)
    wait_budget = max(cfg.min_wait_sec, min(cfg.max_wait_sec, raw_budget))

    reason: str | None = None
    if t.is_low_battery_hw:
        reason = "UPS hardware Low Battery (LB)"
    elif t.battery_voltage is not None and t.battery_voltage <= cfg.low_voltage_floor:
        reason = f"battery.voltage {t.battery_voltage:.2f}V <= {cfg.low_voltage_floor:.2f}V"
    elif t.battery_charge is not None and t.battery_charge <= cfg.low_charge_floor:
        reason = f"battery.charge {t.battery_charge:.0f}% <= {cfg.low_charge_floor:.0f}%"
    elif est_runtime <= cfg.low_runtime_floor_sec:
        reason = f"estimated runtime {est_runtime}s <= {cfg.low_runtime_floor_sec}s"

    return PowerEvaluation(
        est_runtime_sec=est_runtime,
        wait_budget_sec=wait_budget,
        immediate_reason=reason,
    )


def is_mc_active() -> bool:
    return subprocess.run(
        ["systemctl", "is-active", "--quiet", "mc-server.service"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    ).returncode == 0


def mc_rcon(cmd: str) -> None:
    if not MC_CMD.is_file() or not is_mc_active():
        return
    try:
        subprocess.run(
            ["sudo", "-u", "mc", str(MC_CMD), cmd],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=15,
        )
    except Exception as exc:
        log(f"WARN: RCON '{cmd}' failed: {exc}")


def execute_graceful_shutdown(reason: str, cfg: GuardConfig) -> None:
    log(f"CRITICAL: Triggering graceful MC stop and host shutdown! Reason: {reason}")
    mc_rcon(f"say [UPS] 达到断电保护关机阈值 ({reason})，正在立即保存存档并关闭服务器...")

    if is_mc_active():
        log("Stopping mc-server.service cleanly (save-all flush + stop + sync)...")
        subprocess.run(["systemctl", "stop", "mc-server.service"], check=False)

    os.sync()

    if cfg.use_nut_fsd:
        log("Invoking `upsmon -c fsd` (sets killpower for UPS shutdown.return on AC restore)...")
        r = subprocess.run(["/usr/sbin/upsmon", "-c", "fsd"], check=False)
        if r.returncode == 0:
            return
        log(f"WARN: upsmon -c fsd exited {r.returncode}; falling back to systemctl poweroff.")

    log("Invoking `systemctl poweroff`...")
    subprocess.run(["systemctl", "poweroff"], check=False)


def cmd_status(cfg: GuardConfig) -> int:
    t = query_upsc(cfg.ups_target)
    if t is None:
        print(f"ERROR: Could not read UPS telemetry from {cfg.ups_target}", file=sys.stderr)
        return 1
    ev = evaluate_telemetry(t, cfg)
    status_str = " ".join(sorted(t.status_tokens))
    print(f"UPS Target           : {cfg.ups_target}")
    print(f"Status               : {status_str} ({'市电正常 Online' if t.is_online else ('电池供电 On Battery' if t.is_on_battery else 'Other')})")
    print(f"Input / Output       : {t.input_voltage or 0:.1f} V -> {t.output_voltage or 0:.1f} V")
    print(f"Current Load         : {t.ups_load:.0f}%")
    print(f"Battery              : {t.battery_voltage or 0:.2f} V ({t.battery_charge or 0:.0f}%)")
    print(f"Est. Total Runtime   : ~{ev.est_runtime_sec // 60}m {ev.est_runtime_sec % 60}s ({ev.est_runtime_sec}s, derated x{cfg.runtime_derate_factor})")
    print(f"Dynamic Wait Budget  : {ev.wait_budget_sec}s ({ev.wait_budget_sec / 60:.1f} min before graceful MC stop + host shutdown)")
    print(f"Safety Floors        : voltage <= {cfg.low_voltage_floor:.2f}V | charge <= {cfg.low_charge_floor:.0f}% | runtime <= {cfg.low_runtime_floor_sec}s | hw LB")
    print(f"Shutdown Mode        : {'NUT FSD (shutdown.return auto-wake on AC restore)' if cfg.use_nut_fsd else 'systemctl poweroff'}")
    return 0


def cmd_simulate(cfg: GuardConfig) -> int:
    scenarios = [
        ("Normal N100 light load (13% load, 13.4V, 98%)", UpsTelemetry({"OB"}, 13.4, 98.0, None, 13.0, 0.0, 220.0)),
        ("Moderate load (30% load, 12.5V, 80%)", UpsTelemetry({"OB"}, 12.5, 80.0, None, 30.0, 0.0, 220.0)),
        ("Heavy load (55% load, 12.2V, 85%)", UpsTelemetry({"OB"}, 12.2, 85.0, None, 55.0, 0.0, 220.0)),
        ("Rapid voltage sag (13% load, 11.35V, 45%)", UpsTelemetry({"OB"}, 11.35, 45.0, None, 13.0, 0.0, 220.0)),
        ("Low charge floor (13% load, 11.6V, 32%)", UpsTelemetry({"OB"}, 11.6, 32.0, None, 13.0, 0.0, 220.0)),
        ("Hardware LB alarm (13% load, 11.8V, 50%)", UpsTelemetry({"OB", "LB"}, 11.8, 50.0, None, 13.0, 0.0, 220.0)),
    ]
    print(f"{'SCENARIO':<46} | {'EST RUNTIME':>11} | {'WAIT BUDGET':>11} | IMMEDIATE OVERRIDE")
    print("-" * 105)
    for name, tel in scenarios:
        ev = evaluate_telemetry(tel, cfg)
        imm = ev.immediate_reason or "(none - waits up to budget)"
        print(f"{name:<46} | {ev.est_runtime_sec:>9}s | {ev.wait_budget_sec:>9}s | {imm}")

    # Assertions for sanity
    e_light = evaluate_telemetry(scenarios[0][1], cfg)
    e_heavy = evaluate_telemetry(scenarios[2][1], cfg)
    e_sag = evaluate_telemetry(scenarios[3][1], cfg)
    e_lb = evaluate_telemetry(scenarios[5][1], cfg)
    assert e_light.wait_budget_sec > e_heavy.wait_budget_sec, "Light load must allow longer wait than heavy load"
    assert e_light.immediate_reason is None
    assert e_sag.immediate_reason is not None and "battery.voltage" in e_sag.immediate_reason
    assert e_lb.immediate_reason is not None and "LB" in e_lb.immediate_reason
    print("-" * 105)
    print("SIMULATION SELF-TEST PASSED!")
    return 0


def cmd_daemon(cfg: GuardConfig) -> int:
    log(
        f"Started daemon watching {cfg.ups_target} "
        f"(wait=[{cfg.min_wait_sec}s..{cfg.max_wait_sec}s], V_floor={cfg.low_voltage_floor}V, "
        f"charge_floor={cfg.low_charge_floor}%, FSD={cfg.use_nut_fsd})"
    )
    ob_since: float | None = None
    outage_announced = False
    last_chat_announce = 0.0
    online_confirm_polls = 0
    critical_streak = 0
    hw_lb_streak = 0

    while True:
        t = query_upsc(cfg.ups_target)
        now = time.monotonic()

        if t is None:
            time.sleep(cfg.poll_online_sec)
            continue

        if t.is_online:
            if ob_since is not None:
                online_confirm_polls += 1
                if online_confirm_polls >= 2:
                    elapsed = int(now - ob_since)
                    log(f"AC power restored (OL, input={t.input_voltage}V) after {elapsed}s on battery. Cancelling shutdown.")
                    if outage_announced:
                        mc_rcon(f"say [UPS] 市电已恢复 (输入 {t.input_voltage or 220:.0f}V)，断电保护关机倒计时已取消！")
                    ob_since = None
                    outage_announced = False
                    online_confirm_polls = 0
                    critical_streak = 0
                    hw_lb_streak = 0
                else:
                    time.sleep(cfg.poll_onbatt_sec)
                    continue
            time.sleep(cfg.poll_online_sec)
            continue

        if t.is_on_battery:
            online_confirm_polls = 0
            if ob_since is None:
                ob_since = now
                log(
                    f"Detected OB (On Battery): V={t.battery_voltage}V, "
                    f"charge={t.battery_charge}%, load={t.ups_load}%"
                )

            elapsed_ob = now - ob_since
            ev = evaluate_telemetry(t, cfg)

            # Hardware LB requires 2 consecutive polls (~4s); soft floors require 3 polls (~6s)
            if t.is_low_battery_hw:
                hw_lb_streak += 1
            else:
                hw_lb_streak = 0

            if ev.immediate_reason is not None:
                critical_streak += 1
            else:
                critical_streak = 0

            if hw_lb_streak >= 2:
                execute_graceful_shutdown("UPS 硬件低电告警 LB", cfg)
                return 0

            if critical_streak >= 3:
                execute_graceful_shutdown(ev.immediate_reason or "电池安全阈值触发", cfg)
                return 0

            if elapsed_ob >= cfg.outage_debounce_sec:
                if not outage_announced:
                    outage_announced = True
                    last_chat_announce = now
                    log(
                        f"Confirmed outage ({int(elapsed_ob)}s OB): flushing MC world; "
                        f"est_runtime={ev.est_runtime_sec}s, dynamic_wait_budget={ev.wait_budget_sec}s"
                    )
                    mc_rcon("save-all flush")
                    mc_rcon(
                        f"say [UPS] 检测到市电中断！当前电池 {t.battery_voltage or 0:.1f}V "
                        f"({t.battery_charge or 0:.0f}%, 负载 {t.ups_load:.0f}%)，"
                        f"已先行保存存档；若约 {max(1, round(ev.wait_budget_sec / 60))} 分钟内未恢复供电将自动优雅关服。"
                    )

                remaining = int(ev.wait_budget_sec - elapsed_ob)
                if remaining <= 0:
                    execute_graceful_shutdown(
                        f"断电已持续 {int(elapsed_ob)}s (达到动态等待上限 {ev.wait_budget_sec}s)", cfg
                    )
                    return 0

                # Periodic status warning every 60s, or at <=30s when close to shutdown
                warn_interval = 25.0 if remaining <= 60 else 60.0
                if now - last_chat_announce >= warn_interval:
                    last_chat_announce = now
                    log(
                        f"On battery {int(elapsed_ob)}s / {ev.wait_budget_sec}s "
                        f"(remaining={remaining}s, V={t.battery_voltage}V, charge={t.battery_charge}%, load={t.ups_load}%)"
                    )
                    mc_rcon(
                        f"say [UPS] 市电仍未恢复 (电池 {t.battery_voltage or 0:.1f}V / {t.battery_charge or 0:.0f}%)，"
                        f"预计 {remaining} 秒后保存并关闭服务器..."
                    )

            time.sleep(cfg.poll_onbatt_sec)
            continue

        # Unknown intermediate status (e.g. CAL / TEST): do nothing, keep polling
        time.sleep(cfg.poll_online_sec)


def main() -> int:
    parser = argparse.ArgumentParser(description="Data-driven UPS -> Minecraft graceful shutdown guard")
    parser.add_argument("--config", type=Path, default=DEFAULT_CONF_PATH, help="Path to mc-ups-guard.conf")
    sub = parser.add_subparsers(dest="cmd")
    sub.add_parser("status", help="Show live UPS telemetry and computed dynamic wait budget")
    sub.add_parser("simulate", help="Run dry-run decision table self-tests")
    sub.add_parser("daemon", help="Run continuous UPS protection daemon")

    args = parser.parse_args()
    cfg = load_config(args.config)
    cmd = args.cmd or "status"
    if cmd == "status":
        return cmd_status(cfg)
    if cmd == "simulate":
        return cmd_simulate(cfg)
    if cmd == "daemon":
        return cmd_daemon(cfg)
    return 1


if __name__ == "__main__":
    sys.exit(main())
