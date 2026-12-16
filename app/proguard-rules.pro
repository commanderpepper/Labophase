# ── Kotlin Serialization ─────────────────────────────────────────────────────
# Navigation route objects in Screen.kt are annotated with @Serializable.
# kotlinx-serialization ships consumer rules that keep each route's
# serializer() and INSTANCE, which is all Navigation needs; no package keep.
-keepattributes *Annotation*, InnerClasses

# ── Room ──────────────────────────────────────────────────────────────────────
# Room's runtime ships consumer rules that keep the KSP-generated *_Impl
# classes it looks up by name; no manual Room rules needed.

# ── Koin ──────────────────────────────────────────────────────────────────────
# Koin 4.x resolves dependencies through reified inline functions whose type
# references are baked in at compile time — no extra keep rules needed.

# ── AboutLibraries ────────────────────────────────────────────────────────────
# The library ships its own consumer rules. The generated license JSON is kept
# from resource shrinking by res/raw/keep.xml (class keep rules don't affect
# resources).
