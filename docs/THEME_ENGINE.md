# Vanta Theme Engine

## Identity and defaults

The built-in **Vanta** theme is the first-run and reset default:

- Vanta Blue accent: `#0F6BFF`
- Window background: `#0C0D0F`
- Dark charcoal surfaces and readable neutral text.

Existing installations that inherited the previous accidental gold default are migrated once to Vanta Blue. Users can still select gold manually as an accent.

**Winter Alya** is an optional built-in, image-free preset. It retains Vanta Blue as its accent and uses deep navy surfaces, icy blue/white text, cool silver-muted tones, and restrained contrast. No character artwork or remote assets are bundled.

## User-facing manager

The Appearance page provides:
- Built-in and installed theme selection.
- Save current appearance as a named custom theme.
- Import and export of `.vantatheme` packages.
- Safe deletion of installed themes, with automatic fallback before deleting the active theme.
- A component editor for stable component IDs and shared roles.
- Text override authoring by stable text ID.
- Existing palette controls for window, surfaces, borders, text and status colors.

Custom themes are stored locally under the Vanta data directory in `themes/`. Theme selection and edits persist across restarts. Imported themes do not silently activate.

## Package format

A `.vantatheme` file is a ZIP containing:
- `theme.json`: versioned declarative manifest.
- `assets/*`: optional images referenced by stable image-slot IDs.

The manifest supports semantic palette tokens, component style overrides, text replacements and image slots. Component IDs are stable Vanta-owned identifiers, not CSS selectors.

Theme packages cannot contain Java, JavaScript, CSS, FXML, scripts, external URLs, arbitrary selectors or arbitrary filesystem paths. The package reader validates paths, format version, metadata, color values, component IDs, image references, archive entry count, compressed/expanded size, image type and image dimensions. Assets are read into memory and never extracted using archive-provided paths.

## Component contract

Components can opt in through `ThemeManager.registerComponent(node, stableId)`. Nodes with explicit JavaFX IDs are also addressable as `component.<id>`. Shared style roles map to stable theme IDs:
- `button.primary`
- `button.secondary`
- `button.danger`
- `button.swatch`
- `style.<style-class>`

Text overrides are keyed as `text.<javafx-node-id>`. Image slots are resolved through `ThemeManager.image(slotId)`. IDs must not be derived from translated labels, list positions or runtime object hashes.

When a component ID is renamed or removed, stale overrides are ignored safely. Unknown IDs do not prevent a theme from loading. Vanta should preserve aliases when changing IDs that have shipped in a release.

## Compatibility and safety

- Invalid packages are rejected before installed themes or user settings are changed.
- Built-in themes cannot be overwritten or deleted.
- A damaged package does not prevent Vanta from starting or loading other themes.
- Package content is local and offline. Theme loading never executes package content or performs network requests.
- Image bytes remain inside the package and are only exposed through declared image slots.
- Theme application must not alter accounts, instances, launch configuration or other non-appearance settings.

## Winter Alya artwork resources

The Appearance page has a dedicated Winter Alya artwork composition. Keep theme artwork in the classpath resource directory:

- `src/main/resources/images/themes/winter-alya-portrait.png` — transparent character portrait used in the Appearance feature panel.
- `src/main/resources/images/themes/winter-alya-banner.png` — optional wide image with its own background; rendered as a subtle backing layer behind the portrait.

The runtime looks up these exact resource names through `WinterAlyaArtwork`. If the optional banner is absent, the portrait is still rendered on the theme's navy surface. Artwork is bundled locally; no remote image requests are made.
