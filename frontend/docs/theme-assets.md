# Theme assets

This page summarises how themed assets are resolved and how to preview asset changes during development.

## Asset keys and fallbacks

- Supported asset keys are declared in `config/theme/assets.ts` (`THEME_ASSET_KEYS`).
- Resolution order for any asset key checks:
  1. The theme-specific asset under `app/assets/themes/<theme>/<file>`.
  2. The shared `common/` asset.
  3. The fallback theme configured by `THEME_ASSETS_FALLBACK` (light by default).
- Use the composables `useThemeAsset` or `useThemedAsset` instead of importing files directly so this cascade remains consistent.
- These composables load the file after the first render: the server HTML has an empty URL. The logos (`useLogoAsset`, `useFooterLogoAsset`) are the exception: `app/composables/useThemedAsset.ts` imports both files statically (`logoIndex`), so that the server HTML carries the header logo (GOU-4894). A new logo file changes `config/theme/assets.ts` and `logoIndex` together; `useThemedAsset.spec.ts` fails otherwise.
- `config/theme/assets.dom.spec.ts` walks every `light` and `dark` entry through this cascade and fails when one points to no file of `app/assets/themes/` or to `common/placeholders/asset-missing.svg` (GOU-3963).
- The asset theme is the visitor's preference, `light` or `dark`, which renders the Vuetify theme `nudger-v1` or `dark-v1` (GOU-4552).
- The dark theme logo is the brand gradient `dark/logo-brand-gradient.svg` (`docs/design/mode-sombre.md`, choice 3); the coral logos were removed (GOU-4203).

### Conventions

- **Filenames**: Use `kebab-case` for all asset filenames (e.g., `hero-background.svg`).
- **Logos**: `logo`, `footerLogo`, and `favicon` are considered **Application Identity** assets.
  - They should be defined in `config/theme/assets.ts` for `light` and `dark` themes.
  - They should not be overridden by locale files unless a complete rebrand is intended.

> [!NOTE]
> A default theme kit should include standard page backgrounds plus the **5 parallax layers** used on the homepage (essentials, features, blog, objections, cta).
