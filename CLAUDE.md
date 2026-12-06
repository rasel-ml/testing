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
- `utils/OpenTypeFeatures.kt` (pure JVM, keep Kotlin-1.9 compatible — no `return` in expression bodies): reads cmap (formats 4/12), GSUB, GPOS. `FeatureCategory` = LIGATURES, CONJUNCTS (Indic akhn/cjct/pres/psts/blws/abvs/vatu/pstf/half/blwf/rphf/haln/pref/rkrf/cfar), ALTERNATES (salt, ss01–20, cv01–99), SWASHES, SMALL_CAPS, CONTEXTUAL (calt/rclt), OTHER (figures, fractions, case, nukt, width forms …). Counts are exact for lookup types 1/2/3/4 (extension unwrapped); contextual (5/6/8) only counted as rules. Feature→lookups ignores script/language. Verified identical to fontTools on 4 fonts; FreeSans yields স্ত, ক্ষ, জ্ঞ, ত্র.
- Conjuncts: Indic fonts build them in steps (C+virama→half form, half+C→ligature), so intermediate glyphs have no character. `readCategories` resolves every glyph to the characters that produce it (closure over the conjunct-tag substitutions) and lists ligatures whose inputs all resolve. Lone signs get a dotted-circle base (U+25CC). Conjunct cells are drawn with natural shaping (`settings = null`).
- `FontFeaturesLoader` loads on demand (LRU 16), no cache-file change.
- Info: `section_features` rows; Glyph: chip row `category_bar` (Unicode | Combining | Ligatures | Conjuncts | Alternate Forms | Swashes | Small Caps | Contextual Alternates | Other Forms; only those the font has). **Unicode** keeps the original script-by-script pages untouched; other categories show `FeatureCell`s in `FeatureAdapter` (input drawn with `fontFeatureSettings="tag=n"`, subtitle = inputs joined by " + "), no pagination. Contextual alternates with only rule-based substitutions show a dimmed chip + explanatory toast.
- Tests: `OpenTypeFeaturesTest` (synthetic GSUB incl. conjunct closure). UI code not compiled yet.

## Empty glyph detection (Glyph Map + Info)
- `utils/EmptyGlyphs.kt` (pure JVM, Kotlin-1.9 safe) is called from `OpenTypeFeatures.parseUnsafe` and exposed as `FontFeatures.empty` (`EmptyGlyphInfo(count, codepoints)`). One result feeds both the Info row "Empty glyph" and the Glyph Map filter, so they always agree.
- Emptiness = no outline data: TrueType `loca` length 0 or header-only (≤14 B, 0 contours; composites are non-empty); CFF/CFF2 charstring with no path operator, subr call, hintmask or seac. gid 0 (.notdef) is never counted. Counts all glyphs, mapped or not; `codepoints` = mapped characters only.
- Never "empty": whitespace/format/default-ignorable characters (`isIntentionallyBlank`: Zs/Zl/Zp/Cc/Cf, U+2800, ignorable ranges) and glyphs GSUB single/alternate-substitutes from them (e.g. `space.tf`). COLR base glyphs count as drawn. Fonts with CBDT/CBLC/sbix/EBDT/EBLC/SVG report 0 (bitmap/colour glyphs can't be judged from outlines).
- Setting `AppSettings.glyphShowEmpty` (default off; Settings section "GLYPH MAP"). `GlyphUiHelper.setup` loads features first and builds adapter/pages/badge from `coverage.without(empty.codepoints)`; falls back to full coverage if parsing fails.
- Tests: `EmptyGlyphsTest` (synthetic glyf/loca via `SyntheticFont.build(extraTables=…)`). Not compiled: UI changes (run `./gradlew assembleDebug testDebugUnitTest lint`).
- **Whitespace glyphs**: `EmptyGlyphInfo.whitespaceCount/whitespaceCodepoints` = glyphs mapped from `isIntentionallyBlank` characters (outline or not) plus GSUB single/alternate variants; computed even for bitmap/colour fonts. Setting `glyphShowWhitespace` (default off) hides those code points from the Glyph Map; Info shows "Whitespace glyph: N". Glyph Map hides `empty.codepoints` unless `glyphShowEmpty`, and `whitespaceCodepoints` unless `glyphShowWhitespace`.

## Library / Favorites round (list screens)
- Both screens are `FontListFragment`; sort choice is shared via `ui/list/ListSort` (in-memory), Sort + Theme buttons exist on both. Sort UI = `PopupWindow` (`popup_sort.xml`) under the Sort button: Sort by (Name/Date/Folder) + Order (Ascending/Descending); picking any option dismisses. Folder has one fixed order, so the Order group is dimmed/disabled for it.
- `fab_add` is hidden while the Library is empty (`UiState.total == 0`); `fab_top` (scroll-to-top, shown after ~600dp of scrolling) sits above it, or in the corner on Favorites. Long lists: jump to row 20, then smooth-scroll.
- Selection star: filled = every selected font is a favorite (always on Favorites) → action unfavorites; otherwise outline → favorites.
- `AppSettings.hideFavoritesFromLibrary` (Settings → LIBRARY): `FontListViewModel.baseFonts` drops favorites in Library mode; `refreshSettings()` runs in `onResume`; unfavoriting updates immediately via the favorites flow. Files untouched.
- `ui/Marquee.kt`: `Marquee.apply(tv)` makes a single-line name scroll (marquee) instead of ending in "…"; the platform marquee only moves when the text overflows. Used for card name, folder header, preview title, drawer folder, delete dialog. Needs a bounded width. (First attempt gated it on font scale >= 1.15 and never triggered for the user; now always on.)
- Suggestion dropdown shows 5 rows (44dp each) and scrolls; no-match state shows `ic_sad_face` (not clickable) in the Library empty view.
- Search: `utils/SearchQuery.kt` (pure, tested in `SearchQueryTest`). Commands joined by `&&` (AND): `sc:` script (meta.scriptCodes = threshold at parse time), `la:` language (name/ISO; script passes + all `requiredChars` present), `ty:` subfamily (word-based, so `ty:Bold` ≠ SemiBold), `:var:` (real `fvar` table), `:ttf:`/`:otf:` (glyf vs CFF/CFF2 tables), `:ttc:` (file extension; meta stores only the first font). Unfinished/unknown commands are ignored. `FontFilter` adapts FontItem → `FontFacts`. Autocomplete: `ListPopupWindow` under the search box, values from fonts on the current screen, replaces only the command being typed.
- Not compiled: all UI above (run `./gradlew assembleDebug testDebugUnitTest lint`).

## Glyph screen / titles round
- Glyph grid: combining marks (Mn/Me/Mc) are shown on a dotted circle U+25CC (NBSP if the font has no circle) in `GlyphAdapter.displayText`. Cause of "empty/too low/too high" cells: marks have zero advance, so a wrap_content TextView had width 0 and clipped them. Non-mark glyphs are untouched (no forced alignment). Tap copies the bare character, long-press copies "U+XXXX".
- Search box in the glyph toolbar is 112dp (hint + Aa/UN toggle).
- `Marquee.installForTitles(activity)` (called in both activities) gives every toolbar title and `tv_title` the marquee via FragmentLifecycleCallbacks.

## Preview screen layout round
- Top menu bar: Info · Metadata · Glyph map · Sample text · Favorite · Delete/Close. Title toolbar holds the font name (marquee) and, at the right, "+ Add". Bottom panel row 1: VR · Bold · Italic · size − slider +; row 2: font colour · background · alignment · reset · capture. Hidden controls are GONE so the rest reflows.
- Ownership rules (`PreviewFragment.renderOwnership`): library font → Favorite + Delete(dialog). Outside font with real write access (`utils/UriAccess.canWrite`: persisted write permission, VIEW-intent write grant, or writable file://) → Add + Delete (permanent-delete confirm) and Metadata Edit visible. Read-only outside font → Delete becomes Close (`ic_close`, just `leave()`), no Add, no Edit (`MetaFragment` uses the same check).
- Sample text button (`btn_sample`, icon `ic_sample_text` — a placeholder glyph; the user's SVG was not attached) opens `PopupSampleBinding` under it: Script field (scripts from `orderedScriptCodesForFont`, auto-selected when only one) and Language field (`supportedLanguages` ∩ visible ISOs that have a sample); choosing a language replaces the preview text.
- Gradient colour chips: `GridLayout` subclass recomputes `columnCount` from the measured width (50dp per chip) and is centred.
- Gradient chips use a custom `ChipGrid` ViewGroup (StyleDialog.kt) instead of `GridLayout`: changing `GridLayout.columnCount` during measure crashed the gradient tab. Bottom row 1 buttons are 40dp like row 2, with `divider_group` between [VR · Bold · Italic] and [size − slider +] (hidden when that first group is empty).
- Bottom panel row 1 = `group_style` (weight 35: VR/Bold/Italic, each weight 1) | `divider_group` | `group_size` (weight 65: − slider +); both rows use 16dp side padding. The "32sp" label is gone: the slider thumb is `SizeThumbDrawable` (34dp circle with the number), and while dragging `DropView` (`drop_size`, a waterdrop overlay in the root layout) follows the thumb (`positionDrop()`). Seekbar side padding = thumb radius (17dp) so the thumb is not clipped.

## Icons (SVG → VectorDrawable)
- UI icons come from the supplied SVG set, converted to VectorDrawables in `res/drawable` (viewBox → viewport, stroke attrs kept, all colours opaque black).
- Colour is NEVER baked in: every icon is an `ImageView` tinted via `app:tint="?attr/…"` (textMuted / textSecondary / accentColor) or `imageTintList` in code (`ThemeManager.activePalette`), so light/dark/theme changes apply automatically.
- Names: ic_arrow_up, ic_add, ic_hamburger, ic_select_all/ic_unselect_all (toggle in list selection bar via `vm.toggleSelectAll()`), ic_folder, ic_refresh, ic_close, ic_back, ic_add_to_library, ic_meta, ic_glyph, ic_sample_text, ic_bold, ic_italic, ic_minus, ic_font_color, ic_background, ic_format_align (toolbar button, tinted accent when non-default), ic_align_right, ic_reset (preview reset + sample-script restore), ic_add_image (texture dialog), ic_edit, ic_letter_aa / ic_unicode (glyph search mode), ic_arrow_left/right (glyph pagination).
- Buttons that used to be TextViews (hamburger, select-all, bold, italic, size ±, add-to-library, edit, glyph search toggle, pagination, drawer row icons) are now ImageViews; don't use `.text`/`setTextColor` on them.
- Icon drawables are normalised so the glyph fills ~78% of a square viewport (wrapped in a translate `<group>`), so equal view padding gives equal visual size. Path data must use space-separated arc flags (Android's parser breaks on compact flags like `0051`; this crashed the glyph search-mode toggle).
- Toolbar back arrow uses `ic_back_nav` (tint `?attr/textMuted` baked in) because `app:navigationIconTint` is ignored by `androidx.appcompat.widget.Toolbar`.

## Preview slider / toolbar split, Metadata file name & copy
- Size slider thumb is 26dp; `SizeThumbDrawable.showText=false` while dragging (number only in the DropView), true again on release.
- Preview first row: style group vs size group weights are set in `updateGroupDivider()` by visible style-button count (3→50/50, 2→36/64, 1→20/80, 0→size group 100%).
- Metadata: first row "File Name" (base name, no extension) from `FontFileRenamer.fileName`; editable in MetaEditFragment. Saving renames the real file (`DocumentsContract.renameDocument` for content URIs, `File.renameTo` for file URIs), keeps the extension, then `FontRepository.updateFontUri` (id/favourites unchanged) and invalidates the typeface cache. Name validation lives in pure `FileNames` (unit-tested in `FileNamesTest`).
- Tapping a metadata label copies the tag name, tapping the value copies the value (toast "Copied: …"); neither triggers editing.
- Font Info ends with a MISCELLANEOUS section (`section_misc`): font file size (`FontFileRenamer.fileSize`) and font path (`displayPath`: real path for external-storage documents/file URIs, else folder label + file name, else decoded URI).

## Settings round (order, backup, sample text)
- Settings sections order: Appearance, Folder Scanning, Library, Language Detection, Sample Text, Glyph Map, Backup & Restore, About.
- `langCoverageThreshold` default is now 60 (only fresh installs / missing field; stored values are never overridden).
- Backup & Restore: `utils/BackupXml.kt` (pure, unit-tested in `BackupXmlTest`) writes/validates an XML (`<fontlens-backup version="1">` with `<settings>` and `<favorites>`). SettingsFragment uses SAF `CreateDocument`/`OpenDocument`. Restore validates the whole file first (size cap 2 MB, DOCTYPE rejected, enum/range checks), applies settings, then ADDS only favorites whose font id is in the library (no duplicates, missing fonts skipped; existing favorites are kept), then recreates the activity.
- Sample text: "Use Embedded Sample Text" (renamed). New `dedicatedExternalSample` + `dedicatedExternalSampleText` settings; `FontRepository.getSampleText` returns the dedicated text for fonts NOT in the library when enabled and non-blank, else the usual hierarchy. Text box is shown only when the switch is on; saved on every edit.
