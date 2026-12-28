# Doc Optimizer — Poco X7 Pro (`rodin`) Optimization Suite

Companion app and KernelSU-Next RAM-only optimization modules for the **Xiaomi Poco X7 Pro (`rodin`, Dimensity 8400-Ultra / `mt6899`)** on a **locked bootloader** running **HyperOS 3 (`OS3.0.304.0.WOJINXM`, kernel `6.6.118`)** with ephemeral **Sesame / GhostLock** temporary root.

> **Safety Notice:** Everything in this repository respects locked-bootloader AVB / `dm-verity` constraints — zero physical partition `rw` remounts, zero raw block-device writes, zero custom flashing. Review [`AGENTS.md`](AGENTS.md) and [`docs/PROJECT_RULES.md`](docs/PROJECT_RULES.md) before modifying scripts.

## Branches
- **`main`** — Clean checkpoint snapshot of the legacy Java Doc Optimizer (`v1.7.5`) and RAM-only KernelSU-Next modules (`poco_appops_standby v1.2.3`, `poco_x7pro_optimizer v1.2.1`). Binaries are distributed only via **GitHub Releases** (never committed to git).
- **`kotlin-hyperos`** — Active rewrite branch: Kotlin + Jetpack Compose + Material 3 (pure AMOLED black), MaxManager-inspired single write arbiter & read-back verification, capability probing for HyperOS 3/4 + kernel `6.6.118`, module-led GhostLock-safe re-assert engine, and GitHub Actions CI. Design spec: [`docs/superpowers/specs/2026-12-28-doc-optimizer-kotlin-hyperos3-design.md`](docs/superpowers/specs/2026-12-28-doc-optimizer-kotlin-hyperos3-design.md).

## Checkpoint Release (`v1.7.5-checkpoint`)
Prebuilt binaries for the last Java release live under [Releases](../../releases):
- `PocoOptHelper.apk` — Doc Optimizer `v1.7.5` (`versionCode 121`)
- `poco-x7pro-optimizer.zip` — `v1.2.1` (`versionCode 121`)
- `poco-appops-standby.zip` — `v1.2.3` (`versionCode 123`)
