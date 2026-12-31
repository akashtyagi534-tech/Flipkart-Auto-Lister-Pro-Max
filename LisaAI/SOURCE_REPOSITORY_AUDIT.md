# LisaAI Source Repository Audit

Audit of priority `HunterisLive-1` repositories mirrored for reference while building LisaAI.
Only LisaAI (`com.lisa.ai`) consumes ideas/schemas from this list. No third-party APKs,
smali, or secret-bearing files were copied into the app.

## Priority Repository Classification

| Repository | Classification | What was referenced / ported | Not ported (kept as reference mirror only) |
|---|---|---|---|
| `maya-ui` | **Port** | Visual and motion concepts: floating assistant stage, reactive orb/avatar energy, mic visualizer state, compact HUD layout. Reimplemented natively in Jetpack Compose (`LisaMotionAvatar`, `MainActivity`). | PySide6/Python runtime, Windows HUD window, `ui.bat`, system panels, audio/system workers. |
| `hunter-tts-lab` | **Schema-Only** | Voice catalog / engine preference schema (Hinglish-friendly persona and engine choices) reflected in Lisa persona presets. | Windows TTS lab app, `.bat` launchers, model downloads, GPU/CPU install scripts. |
| `omni-voice` | **Schema-Only** | Multilingual/zero-shot voice profile fields and language options as persona preset metadata. | Flask web UI, PyTorch/CUDA setup, model weights, Windows `setup.bat`/`run.bat`. |
| `Maya-RAG` | **Schema-Only** | Memory/context field names and Gemini Live configuration shape for journal/persona-aware replies. | ChromaDB/FastEmbed ingestion, Electron HUD, `installer.iss`, local `.env.local` handling. |
| `mobile-maya-skills` | **Port** | Hinglish mobile skill playbook structure (`index.json` + `SKILL.md` style playbooks) and skill selection concepts. Served through Lisa skills integrity flow. | Original repository history/branch content is not bundled; only the schema and playbook pattern were adapted. |
| `maya-skills-marketplace` | **Schema-Only** | Marketplace `index.json` manifest schema and SHA-256 content verification concept. Lisa uses strict v1 SHA-256 verification for `lisa-skills-hub`. | Python skill packages, downloader/installer scripts, remote fetching at runtime. |
| `maya-plugins-marketplace` | **Schema-Only** | Single-file plugin metadata schema (`MAYA_PLUGIN`-style name/description/tools/author fields) and plugin index shape. Lisa uses its own signed-off plugin manifest for `lisa-plugin-market`. | Python plugin runtime, dynamic code execution from marketplace artifacts. |
| `jarvis-v1` | **Schema-Only** | Gemini Live tool-calling and assistant/tool definition shape (`@tool`-style declarations, voice barge-in concepts). Reimplemented in Kotlin with BYOK Gemini REST flow. | Python desktop runtime, microphone/speaker device loop, `.env`/`.env.example` secrets workflow. |

## Backup-Mirror-Only Sources (Not Ported)

These categories are intentionally **`BACKUP_MIRROR_ONLY`**. They are mirrored for reference
and recovery, and LisaAI does not load, ship, or execute them:

- **Windows installers and launchers**: `installer.iss`, `setup.bat`, `run.bat`,
  `Start Hunter TTS Lab.bat`, `.bat`/`.ps1` installers, virtualenv factories, model-weight
  downloads. LisaAI is Android-native and uses Gradle only.
- **Termux setup scripts**: shell bootstrap scripts for Termux environments. LisaAI is a
  standard Android app and does not depend on Termux provisioning.
- **Screen casters**: `SyncCast-Studio` / `SyncCast-Engine` and related capture/stream
  utilities. Not part of LisaAI's assistant, voice, journal, skills, or market flows.
- **Downloaders**: `yt-downloader-`, downloader utilities, and media-fetching scripts.
  Not bundled and not invoked by LisaAI.

## Security and Integrity Notes

- `LisaCore` and `ByokGeminiEngine` remain the app contracts; BYOK API keys are stored only
  on-device and never logged or committed.
- Skill and plugin marketplaces are validated with strict v1 SHA-256 verification. Both
  `lisa-skills-hub` and `lisa-plugin-market` were verified against their expected main
  commits; this audit does not modify or re-push them.
- Mirrors containing embedded secrets (for example environment files) were skipped or
  sanitized during mirror preparation; no secret values are included in this document or
  in LisaAI source.
- Optional repositories blocked by GitHub secondary rate limits during mirror creation are
  local bare mirrors only under the temporary mirror workspace and are not required to
  build or test LisaAI.
