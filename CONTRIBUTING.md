# Contributing to Apertone Recorder

Device testing, translations, documentation, accessibility fixes and focused patches are welcome from contributors. Keep third-party terms with each contribution and check [distribution limits](THIRD_PARTY_NOTICES.md). Resolve terms with the maintainer before contributing code whose licensing is unclear.

1. Start with a [device report](COMPATIBILITY.md) or an issue describing the user-visible change. For new capabilities, explain the hardware prerequisite and fallback.
2. Branch from main. Keep the existing camera, audio and UI responsibilities separate. Preserve package IDs, source encodings, saved preferences and third-party notices. Include provenance and license evidence for any added asset.
3. Follow the [build guide](docs/BUILD.md). Run both variants, relevant host checks and Lint. Include exact tested hardware and list untested paths. Provide only sanitized screenshots.
4. Open a pull request. A maintainer reviews compatibility, design, language, privacy, attribution and test evidence before merging. Releases and signing remain maintainer tasks.

Translations should preserve format placeholders and use existing Android resources. For camera changes include portrait and landscape checks. For audio changes test fallback, pause, resume and file playback.

欢迎提交设备反馈、翻译、适配和修复。请写明测试范围和未验证项，避免上传未授权素材、签名文件、完整日志或个人媒体。合并与发布由维护者审核。
