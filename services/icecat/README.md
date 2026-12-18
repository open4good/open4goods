# Icecat Service

Loads Icecat XML data (features, categories, languages) and exposes helper
methods for product enrichment.

## Features

- Downloads and caches Icecat XML files through `RemoteFileCachingService`.
- Parses languages, brands, feature groups and categories.
- Provides utilities to resolve Icecat feature names.

## Configuration

```yaml
icecat:
  featuresListFileUri: "https://.../features_list.xml.gz"
  categoryFeatureListFileUri: "https://.../category_features.xml.gz"
  languageListFileUri: "https://.../language_list.xml.gz"
  brandsListFileUri: "https://.../brands_list.xml.gz"
  categoriesListFileUri: "https://.../categories_list.xml.gz"
  featureGroupsFileUri: "https://.../feature_groups.xml.gz"
  user: "myuser"
  password: "secret"
```

### Live API language

The live API (`icecat-completion-config` of `api`) is called in the language of a market (ADR 0025): the
language code of `market` in `languages`. A market without a language is an error, never a French default.

```yaml
icecat-completion-config:
  market: FR
  languages:
    FR: fr
    AT: de
```

An Icecat attribute keeps the name and the language that Icecat states for it (`DE` for a German fiche). Its
attribute config is found by its feature id, in any language (GOU-4401).

## Build & Test

```bash
mvn clean install
mvn test
```

## Project Links

See the [main open4goods project](../../README.md) for details.
This module is licensed under the [AGPL v3](../../LICENSE).
