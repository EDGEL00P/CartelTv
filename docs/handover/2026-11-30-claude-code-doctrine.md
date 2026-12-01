# 2026-11-30 — Claude Code doctrine in OpenCode

**Status: complete (config). Not device-verified.**

Request: make every OpenCode model act like Claude Code — fast, terse, tool-disciplined — by overriding configs, not patching a second personality on top. Stay functional.

## Done

- `~/.claude/claude-code-ops.md` — distilled Claude Code operating rules (leaked 2025 prompt + Piebald v2.1.331 fragments + official best practices): brevity, parallel tools, no comments unless why, git safety, scratchpad, malware/url rails.
- `~/.claude/CLAUDE.md` — Rule 0 + existing doctrine; points at ops file. Backup: `~/.claude/backup-20261130/`.
- `~/.claude/output-styles/Smart.md` — 2026 Concise style merged with the old Smart style.
- `~/.config/opencode/agent/core/openagent.md` — replaced the 675-line approval-gate OpenAgent with a Claude Code primary agent. Ordinary edits/builds run without approval; irreversible actions still confirm.
- `~/.config/opencode/agent/core/deep.md` — same voice, max-effort analysis.
- `~/.config/opencode/opencode.json` `instructions` — CC doctrine for every model: CLAUDE.md, claude-code-ops.md, no-slop, android-tv, workflow, code-craft, ui-design. Removed core.md, memory-protocol, frontend-web, backend-data from the always-on set.
- `CLAUDE.md` in the repo root — points at project `AGENTS.md`.
- `~/.claude/sync-doctrine.py` now also copies the ops file into Copilot. Ran once; `opencode.json` parses.

## Not done / not verified

- Did not restart OpenCode, so this session still mixes old and new instructions until reload.
- `fcc-claude.exe` (REA/Ghidra): 47 KB PE launcher, 201 procs / 71 strings, no prompt or doctrine inside. FCC config lives in Python (`harnesses/claude.py`): `ANTHROPIC_BASE_URL`, `CLAUDE_CODE_AUTO_COMPACT_WINDOW=190000`, watchdogs off. Not installed here.
- `default_agent: core/openagent`. Built-in `build` and `plan` prompts replaced with `{file:claude-code-ops.md}`. Model and fallback plugin unchanged.

## Next

Reload OpenCode (or `/reload` if available) and confirm a one-line answer to a trivial question. Kotlin subagents (`kotlin-coder`, etc.) keep their domain prompts and inherit the global doctrine.
