# METAR — Metal models in AR

A Kithe product for adults. Solo Android AR puzzle game: elegant metal model kits, built step by step from a
manual, fully in AR on your real table.

- `engine/` plain Kotlin: kit blueprints (`app/src/main/assets/kits/*.json`), parts made from code, step rules. `gradle :engine:test` checks every kit.
- `app/` the Android app (Kotlin, Google ARCore, OpenGL ES 2).

Phase 1: the photo anchor (the player photographs a patterned spot on the table; it becomes an ARCore
augmented image at run time), one anchor per kit, freeze view, lost-table rescue, size by pinch, zoom,
parts on the table that glide into place, press-and-hold screws and tabs, the manual card, kits 1-3,
English and Spanish, and diary.txt for reading play-tests.

Every push to `main` builds a test APK as a GitHub release (test-only signing key).
