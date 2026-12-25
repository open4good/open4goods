# Page Headers Documentation

This document provides a comprehensive overview of how page headers are handling across the application, mapping routes to header components and detailing the configuration of the generic `PageHeader` component.

## Header Component Mapping

Multiple header implementations exist to suit different page designs. The Generic `PageHeader` is the standard for content-heavy pages, while specialized heroes are used for Marketing/Landing pages.

| Page Route      | Component Used      | Description                                                           |
| :-------------- | :------------------ | :-------------------------------------------------------------------- |
| `/partners`     | `PageHeader`        | Generic header with title/subtitle.                                   |
| `/team`         | `PageHeader`        | Generic header with title/subtitle.                                   |
| `/impact-score` | `PageHeader`        | Generic header with title/subtitle.                                   |
| `/opensource`   | `PageHeader`        | Generic header with title/subtitle.                                   |
| `/contact`      | `ContactHero`       | Specialized hero with highlights and contact channels.                |
| `/releases`     | `OpendataHero`      | Specialized hero with "latest release" badge and education card.      |
| `/opendata/*`   | `OpendataHero`      | Shared hero logic for open data pages (presumed).                     |
| `/blog`         | `TheArticles.vue`   | Embedded custom hero section (HTML/CSS in component).                 |
| `/` (Home)      | `HomeBannerSection` | Slogan, search and illustrated categories, one render at every width. |

## internal: PageHeader Component

The `PageHeader` (`app/components/shared/header/PageHeader.vue`) is the unified component for standard pages. It renders the common page banner of the DA v1, `components/shared/hero/PageBanner.vue` (`docs/design/bandeau-en-tete.md`): breadcrumb, title, one intro, one action, white with a rule. It draws no background, eyebrow, parallax or image, and resolves no theme asset (GOU-4551, GOU-4552).

### Usage Example

```vue
<PageHeader
  title="My Page Title"
  subtitle="A descriptive subtitle"
  container="semi-fluid"
/>
```

### Configuration Options

| Prop          | Type                                      | Default | Description                                                        |
| :------------ | :---------------------------------------- | :------ | :----------------------------------------------------------------- |
| `title`       | `string`                                  | -       | Main heading (H1).                                                 |
| `subtitle`    | `string`                                  | -       | Intro of the banner.                                               |
| `meta`        | `string`                                  | -       | One meta line under the title.                                     |
| `breadcrumbs` | `{ label: string, href?: string }[]`      | `[]`    | Breadcrumb; `Accueil › title` when empty.                          |
| `primaryCta`  | object                                    | -       | The action of the banner, unless the page gives an `actions` slot. |
| `container`   | `'fluid' \| 'semi-fluid' \| 'lg' \| 'xl'` | `'lg'`  | Container width.                                                   |

`eyebrow`, `background`, `backgroundImageAssetKey`, `variant` and the other props of the former header are still declared in `PageHeaderProps` (`types.ts`), so that the pages passing them do not leak HTML attributes, but they are not drawn.
