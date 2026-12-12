# ALBA Forensic Audit — 2026-12-12
Branch dev @ e9dd3ab. Six modules. AppGraph 1973 lines, SettingsScreen 1531.
Findings (evidence-based):
- Anthropic/OpenAI engines lack streaming (Gemini + OpenAI-compatible stream).
- Legacy "Dawn" naming in 9 UI files; identity is Neon Matte.
- Voice: installed Supertonic female voice working on device 2026-12-12; recognition ar-SA device-based, error 7 frequent; wake ears exist, off on device.
- Battery capacity bug fixed e9dd3ab. Keyless DDG search added 65ab40a.
- Chat auto-scroll/keyboard, mic ownership, barge-in: need device verification.
- Tests: 448 last full count; lint green on Devot builds.
