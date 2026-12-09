# Vanta Theme Engine

## Product contract

The built-in **Vanta** theme remains the first-run default. Its identity is:

- Background: `#0C0D0F`
- Accent: `#0F6BFF` (Vanta Blue)

Themes are user-owned appearance packages. Selecting or importing one must never change launcher behavior, instance data, accounts, or other settings. Existing explicit appearance preferences remain intact unless the user applies or resets a theme.

## Package format

A `.vantatheme` file is a ZIP containing:

- `theme.json`: versioned declarative manifest.
- `assets/*`: optional images referenced by stable image-slot IDs.

The manifest supports:
- semantic palette tokens (accent, surfaces, text and status colors);
- per-component style overrides keyed by stable Vanta-owned IDs;
- text replacements keyed by stable text IDs;
- image replacements keyed by stable image-slot IDs.

Themes must not contain Java, JavaScript, CSS, FXML, executable content, external URLs, arbitrary selectors, or filesystem paths. The package reader validates paths, format version, metadata, color values, component IDs, image references, archive entry count, compressed/expanded size, image type and dimensions before accepting a package. Assets are read into memory and are not extracted using archive-provided paths.

## Component integration contract

A component must opt into customization with a stable ID owned by Vanta. IDs are part of the theme compatibility contract and must not be derived from translated labels, list positions, or runtime-generated object hashes.

The engine should expose a small set of safe properties per component (text, visibility, foreground, background, border and bounded corner radius). It must not expose arbitrary CSS or arbitrary node construction. Image slots are explicit image-bearing locations, not arbitrary filesystem paths.

When a component ID is renamed or removed, keep a compatibility alias or ignore the stale override safely. Unknown IDs are harmless and must not prevent a theme from loading.

## User experience

The theme workflow should make the safe path obvious:

1. Choose a built-in or imported theme.
2. Preview it before applying.
3. Edit global palette tokens and supported component overrides.
4. Save a copy or export a shareable `.vantatheme` package.
5. Import a package with a clear validation error if it is unsupported.

The Vanta theme is always available as a reset target. Importing a package must not silently activate it or overwrite an existing theme.

## Implementation stages

1. **Foundation:** package model, strict validation, safe archive reader/writer, and restore Vanta Blue as the built-in default.
2. **Runtime:** load installed packages, apply palette tokens consistently to every themed root, and add stable component/text/image slot registration.
3. **Editor:** searchable component catalogue, live preview, accessible property controls, and per-component reset.
4. **Sharing:** import/export UI, duplicate handling, package preview, and compatibility diagnostics.
5. **Alya winter preset:** a no-image preset using icy blues, cool silver/white highlights, dark navy surfaces and restrained winter styling. Artwork remains absent until explicitly requested.

## Compatibility and safety

- Unknown manifest fields and stale component IDs must be ignored or reported without crashing the launcher.
- Invalid packages are rejected before any installed theme or user setting is changed.
- Applying a theme must update open launcher roots and popup/dialog roots consistently.
- Theme loading must remain local and offline.
- Theme application must not perform network requests or execute package content.
