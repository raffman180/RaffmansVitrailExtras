# Changelog – Raffman's Vitrail Extras

## v1.0.0 – 2026-11-28 (NeoForge 26.3, Beta)

First release.

### Added
- **Distant Horizons clouds & beacons drawn by the shader pack** (`dh_generic`, falling back to `dh_terrain`), with the pack's
  lighting and fog, written into `dhDepthTex`. Respects DH's generic-rendering switch and `DhApiBeforeGenericObjectRenderEvent`.
  Config: `dhGenericObjects` (default on, applies live).
- **Sodium 0.9.3 / 0.9.4 compatibility for Vitrail 0.13**: adapts Sodium's `ShaderChunkRenderer` at load time so Vitrail's
  hooks apply instead of crashing on world join, and corrects the camera fraction newer Sodium no longer pushes.
  Config: `sodiumCompat` (default on). If it can't adapt, a warning recommends Sodium 0.9.2.
- **Compatibility check on world join**: warns in chat when the game runs on OpenGL, when Vitrail/Sodium/DH versions are
  untested, or when a feature switched itself off. Config: `compatibilityCheck` (default on).
- **Safe with newer Vitrail versions**: before applying, every Vitrail hook target is checked; if a future Vitrail changed one,
  the affected feature stays off for the session (chat notice) instead of crashing. If Vitrail itself ships DH clouds or
  newer-Sodium support, the add-on steps back ("taken over by Vitrail").
- Distant Horizons 3.0+ accepted; below 3.3.2 only the cloud feature switches off.
- Config screen in NeoForge's mod list; English and German translations.

### Known limitations
- DH clouds don't cast shadows (same as Iris).
- Hooks are verified against Vitrail 0.13.0-beta+mc26.3; on other Vitrail versions affected features turn themselves off.
- Not tested in game yet on every GPU – please report issues with your `latest.log`.
