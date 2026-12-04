# FontLens — working notes (for future fixing sessions)

Offline Android font viewer/inspector. Kotlin 1.9.24, AGP 8.4.0, Gradle 8.7, minSdk 26, target/compile 34, ViewBinding, Navigation (no safeargs, no kapt).

## Supported fonts
`.ttf`, `.otf`, `.ttc` (first font of a collection). **WOFF/WOFF2 are intentionally not scanned/opened** (Android can't render them). Metadata *editing* is rejected for `.ttc`.

## Architecture
- `data/` — `FontMeta.kt` (pure: `CharCoverage`, `FontMeta`, `META_FIELDS`), `FontData.kt` (FontItem, AppSettings, enums), `FontRepository` (single source of truth: StateFlows `fonts/favorites/folders/ready`, immutable snapshots, debounced cache save), `FontCache` (`font_cache_v2.json`, streaming Gson + AtomicFile), `LanguageData`.
- `utils/` — `FontParser` (pure JVM; reads only needed tables via `FontSource`), `SfntNameEditor` (pure JVM; correct checksums), `FontMetadataEditor` (backup → write → read-back verify → restore on failure), `FolderScanner` (global scan state/events; parses only unknown files; prunes missing ones only when the listing was complete), `FontLoader`, `FontImporter` (copies foreign fonts into `filesDir/imported`), `TypefaceLoader` (LRU 64, de-duplicated, failure memory), `StorageDeleteHelper` (reports exactly which URIs were deleted), `ThemeManager` (palette read from theme attributes).
- `ui/list/` — ONE `FontListFragment` for Library and Favorites (nav arg `favorites`), `FontListViewModel` (combine+debounce+flowOn), `FontListAdapter` (payload updates, DiffUtil by identity).
- `ui/preview/PreviewFragment` serves both in-app and "Open with" (`tempMode`, hosted by `FontPreviewActivity` with a programmatic start destination of the same nav graph). `ColorPickerDialog` is separate.
- Meta/Info/Glyph fragments are shared by both hosts. Navigation is by destination id + `bundleOf("fontId" …)`.

## Decisions / conventions
- Font id = `"${fileName}_${uri.hashCode()}"` (unchanged so old favorites survive).
- "Remove from library" of a folder font hides it (`FontRepository.hideFromLibrary`) so rescans don't resurrect it; "Reload" in the drawer clears the hidden list.
- Language support is decided at parse time with `AppSettings.langCoverageThreshold` (default 40 %); Settings → "Re-analyse all fonts" re-parses.
- Never call `FontRepository.settings = …` directly; use `updateSettings { it.copy(...) }` (persists).
- Theme: `setTheme(...)` then `ThemeManager.applyTheme(this)` BEFORE `super.onCreate` in every activity.
- UI strings live in `res/values/strings.xml`; `META_FIELDS` labels in `FontMeta.kt` are English keys only (UI uses `metaLabel()`).
- Release signing is optional (falls back to debug key) — CI uses secret `KEYSTORE` when present.

## Verification
- `app/src/test`: JUnit tests with a synthetic font builder (`SyntheticFont`). Run `./gradlew testDebugUnitTest`.
- This environment has no Android SDK. Pure-JVM files were compiled with the embedded kotlinc and checked against fontTools on 60 system fonts (coverage identical; edited fonts have valid checksums, whole-file sum 0xB1B0AFBA).
- **The Android/UI code (ui/**, MainActivity, FontPreviewActivity, StorageDeleteHelper, FolderScanner, TypefaceLoader, …) has NOT been compiled or run.** It was syntax-checked and cross-referenced (resources, symbols) only. First step next session: `./gradlew assembleDebug testDebugUnitTest lint` and fix whatever the compiler finds.

## Known limits / ideas
- Per-card chip choices (script/language) are not kept across rotation.
- Bitmap background ignores EXIF rotation. TTC editing unsupported. Imported-font copies are deleted when the library entry is removed.
- Ideas: favourites export, collection (TTC) member picker, instrumented UI tests.

## Change log
- Session 1: review (removable code, bugs, features, perf). Session 2: full refactor — WOFF dropped, parser/editor rewritten, FolderScanner + ViewModel, merged list/preview fragments, settings (threshold, re-analyse, about), glyph map (more blocks, "Other", hex search, background build), resources cleaned, strings externalised, tests added.

## Preview styling (Bg / font colour dialogs)
- `ui/preview/StyleDialog.kt`: tabbed dialogs. Background = Solid | Gradient | Texture (+ "+" tile → existing image picker); font colour = Solid | Gradient. Solid tab embeds `ColorPickerDialog.createContent`.
- `GradientSpec.kt`: `GradientType` (linear, horizontal, diagonal, radial, sweep) + `shader(w,h)` / `drawable()`. Add a type there and it shows up as a chip everywhere.
- `TextureStore.kt`: reads `assets/textures/*.{jpg,png,webp}` (512×512 seamless tiles); drop a file in to add a texture. Tiled with `BitmapDrawable` REPEAT, `DENSITY_NONE`.
- State lives in `PreviewState` (`bgKind`, `bgGradient`, `bgTexture`, `fontGradient`, existing `bgColor`/`bgImageUri`). Background layer = `ivBgImage` (drawable as its *background* for gradient/texture, bitmap for custom image). Text gradient = `etPreview.paint.shader`, rebuilt in `updateTextShader()`.
- Both preview entry points share `PreviewFragment`, so behaviour is identical. Not yet compiled: run `./gradlew assembleDebug testDebugUnitTest lint`.

## Variable fonts
- Detection = real `fvar` table. Library/Favorites badge uses `"fvar" in meta.tables` ("TTF · VR"), so old cache entries work without a rescan. Axes are NOT stored in `FontMeta`; `FontAxes.load(ctx,id,uri)` parses them on demand (`FontParser.parseAxes`, cached in memory). Labels: `FontAxis.label` (known tags → English names, custom → font's own name or tag).
- Preview: axis values live in `PreviewState.axisValues[fontId][tag]`; applied with `etPreview.fontVariationSettings` (re-applied after every `setTypeface` in `applyTypeface`). Bold is hidden when the font has `wght` (or is already bold); Italic is hidden when it has `ital`/`slnt` (or is already italic) — see `boldHidden()/italicHidden()`; no synthetic style is applied when hidden. The **VR** button (`btn_vr`, icon `ic_variable`, leftmost) opens `AxisPopup` with all axes. Popup fades while a slider is dragged. Reset clears the font's axis values.
- Info screen: `section_variable` is filled/shown only for variable fonts.
- Tests: `VariableAxesTest` (synthetic `fvar` via `SyntheticFont.build(axes=…)`) — passes locally with the embedded kotlinc; UI code not compiled yet.

## OpenType features (Info + Glyph screens)
- `utils/OpenTypeFeatures.kt` (pure JVM): reads cmap (formats 4/12), GSUB, GPOS. `FeatureCategory` maps tags → categories (liga/clig/dlig/hlig/rlig, smcp/c2sc/pcap/c2pc, swsh/cswh, salt, ss01–20, cv01–99, figures, sups/subs/frac…, case/hist/titl/nalt/ornm, contextual calt/rclt). Counts are exact for lookup types 1/2/3/4 (extension 7 unwrapped); contextual (5/6/8) only counted as rules, never listed. Feature→lookups ignores script/language. Verified identical to fontTools (counts, combining marks, unencoded glyphs) on Inter, Latin Modern, Open Sans, DejaVu.
- `FontFeaturesLoader` loads on demand (LRU 16), no cache-file change.
- Info: `section_features` rows (combining marks, unencoded glyphs, per-category "total · tag count, …", GSUB/GPOS tag lists), hidden when empty.
- Glyph: after the Unicode pages, `loadFeaturePages()` appends "Combining Marks" + one page per previewable category (`BlockPage.cells`). Cells (`FeatureCell`, `FeatureAdapter`, `item_feature_cell`) draw the *input text* with `fontFeatureSettings="tag=n"` (n = alternate index) so the platform shaper produces the glyph; subtitle = input chars joined with " + ". Entries are only previewable when every input glyph has a cmap character.
- Tests: `OpenTypeFeaturesTest` (synthetic GSUB). UI code not compiled yet.
