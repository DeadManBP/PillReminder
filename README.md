# Pill Reminder

A personal, dark-themed, no-ads, no-account pill reminder for Android — a focused Pillo-style medication alarm and tracker strictly for taking pills (no extra health/vitals clutter).

- **OLED Dark Pillo-style Today view**: Week calendar strip, daily adherence ring and streak badge, grouped time slots with one-tap **Take all**, overdue indicators, and flexible snooze intervals (`5m`, `10m`, `15m`, `30m`, `1h`)
- **Full-screen persistent pill alarm**: Lock-screen alarm UI with 3 selectable styles (**Calm Pulse**, **Urgent / Pillo**, **Large Print**), selectable sound behavior (**Continuous ring**, **Single ring**, **Visual & vibrate**), per-medication alarm overrides, and a live preview in Settings
- **As-needed (PRN) medications**: Quick dose logging alongside scheduled pills with optional minimum spacing warnings and daily dose limits
- **Pill cabinet & supply tracking**: Custom pill shapes & colors, meal timing tags (`Before meal`, `With food`, `After meal`, `Empty stomach`), next-dose indicator, tablets-per-dose counting, refill alerts, and estimated days of supply remaining
- **History & adherence stats**: 7-day and 30-day adherence rates, 7-day compliance bar chart, per-medication filter, day-grouped log with undo support, and JSON backup/restore
- **Home screen widget**: Dark widget showing today's progress, upcoming doses, and quick **Take** buttons
- **Everything stays on-device**: No network permission, no account, alarms re-arm automatically after reboot or app update

Built with Kotlin + Jetpack Compose. Signed consistently with the release key so new builds install in-place without uninstalling. Releases publish an installable APK via GitHub Actions.
