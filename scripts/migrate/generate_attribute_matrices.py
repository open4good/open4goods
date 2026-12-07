#!/usr/bin/env python3
"""One-shot migration of ADR 0024 (GOU-3833): attributesConfig -> matrices/<id>.yml.

Run from the repository root, on a tree where the vertical YAMLs still declare ``attributesConfig``:

    python3 scripts/migrate/generate_attribute_matrices.py

1. Writes ``verticals/src/main/resources/matrices/<id>.yml`` (``status: legacy``) for every vertical YAML and for
   ``_default`` (the products without vertical). The attributes of a matrix are complete on their own: those of
   ``_default.yml`` come first, then those of the vertical, as the former loader merged them. The featured values and
   exclusions of ``_default.yml`` move, comments included, to ``matrices/_default.yml``, which the loader still
   merges before those of each vertical.
   Sources keep the former election order: ``preferredSources`` of the catalogue entry, else the default order
   (``eprel``, then ``icecat.biz``, ``SourcableAttribute``), then ``ANY``. The Icecat features of
   ``referentials.icecat`` go on the ``ICECAT`` sources.
2. Removes ``attributesConfig`` and ``icecatTaxonomyId`` (with the comment lines just above them) from the vertical
   YAMLs, and ``preferredSources`` and ``referentials.icecat`` from ``attributes/*.yml``.
3. A vertical entry that is not a bare key (air-conditioner CLASSE_ENERGY) must equal its catalogue entry except for
   ``numericMapping``: its scale moves to ``numericMappingByVertical.<vertical>`` of the catalogue entry.

The script stops before writing anything when an input does not match these assumptions.
"""

import json
import re
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]
RESOURCES = ROOT / "verticals/src/main/resources"
VERTICALS = RESOURCES / "verticals"
ATTRIBUTES = RESOURCES / "attributes"
MATRICES = RESOURCES / "matrices"
DEFAULT_ID = "_default"

# Former election order when preferredSources is not set (SourcableAttribute.DEFAULT_TRUSTED_SOURCE_PRIORITY)
DEFAULT_PRIORITY = ["eprel", "icecat.biz"]
SOURCE_CLASS_BY_DATASOURCE = {
    "eprel": "EPREL",
    "icecat.biz": "ICECAT",
    "fr-indice-reparabilite": "REGISTRY:fr-indice-reparabilite",
    "fr-indice-durabilite": "REGISTRY:fr-indice-durabilite",
}


class Yaml12Loader(yaml.SafeLoader):
    """SafeLoader reading booleans as YAML 1.2 (and Jackson) do: YES, Y, ON stay strings."""


Yaml12Loader.yaml_implicit_resolvers = {
    first: [(tag, regexp) for tag, regexp in resolvers if tag != "tag:yaml.org,2002:bool"]
    for first, resolvers in yaml.SafeLoader.yaml_implicit_resolvers.items()
}
Yaml12Loader.add_implicit_resolver(
    "tag:yaml.org,2002:bool", re.compile(r"^(?:true|True|TRUE|false|False|FALSE)$"), list("tTfF"))


def load(path):
    with open(path, encoding="utf-8") as handle:
        return yaml.load(handle, Loader=Yaml12Loader)


def fail(message):
    sys.exit("generate_attribute_matrices: " + message)


def as_string(value):
    """A featured value or an exclusion, as Jackson reads it into a Set<String>."""
    if isinstance(value, bool):
        return "true" if value else "false"
    return str(value)


def merged(*lists):
    """Concatenation without duplicates, first occurrence kept (the former LinkedHashMap / LinkedHashSet merge)."""
    result = []
    for values in lists:
        for value in values or []:
            if value not in result:
                result.append(value)
    return result


def quoted(value):
    return json.dumps(value, ensure_ascii=False)


def sources_of(key, catalog_entry):
    preferred = catalog_entry.get("preferredSources") or DEFAULT_PRIORITY
    icecat = (catalog_entry.get("referentials") or {}).get("icecat") or []
    if icecat and "icecat.biz" not in preferred:
        fail(f"{key}: Icecat features but icecat.biz is not ranked, no legacy order keeps that")
    sources = []
    for datasource in preferred:
        source_class = SOURCE_CLASS_BY_DATASOURCE.get(datasource)
        if source_class is None:
            fail(f"{key}: no source class for preferred datasource {datasource}")
        if source_class == "ICECAT" and icecat:
            for feature in icecat:
                entry = {"source": "ICECAT", "icecatFeatureId": feature["featureId"]}
                if feature.get("name"):
                    entry["icecatFeatureName"] = feature["name"]
                if feature.get("unit"):
                    entry["icecatFeatureUnit"] = feature["unit"]
                sources.append(entry)
        else:
            sources.append({"source": source_class})
    sources.append({"source": "ANY"})
    return sources


def shared_lists_block(text):
    """The featuredValues and exclusions of the attributesConfig of _default.yml, comments included, dedented to the
    top level of a matrix."""
    lines = text.split("\n")
    start = next(i for i, line in enumerate(lines) if line == "  exclusions:")
    while lines[start - 1].startswith("  #"):
        start -= 1
    end = next(i for i, line in enumerate(lines) if line == "  configs:")
    while lines[end - 1].strip() == "" or lines[end - 1].startswith("  #"):
        end -= 1
    block = []
    for line in lines[start:end]:
        if line.strip() and not line.startswith("  "):
            fail(f"_default.yml: unexpected line in attributesConfig: {line}")
        block.append(line[2:] if line.strip() else "")
    # YES reads as a string in Jackson but as a boolean in yamllint (truthy): quoted, same value
    return re.sub(r"^(\s*)- (YES|NO|ON|OFF)$", r'\1- "\2"', "\n".join(block), flags=re.M)


def render_matrix(vertical_id, icecat_category_id, featured, exclusions, keys, catalog, shared_block=None):
    lines = [
        f"# Attribute matrix of {vertical_id} (ADR 0024). Generated by scripts/migrate/generate_attribute_matrices.py",
        "# (GOU-3833) from attributesConfig, verticals/_default.yml, and preferredSources and referentials.icecat of",
        "# attributes/*.yml. legacy: each attribute keeps its former election order (preferredSources, else eprel",
        "# then icecat.biz), then ANY. The featuredValues and exclusions of matrices/_default.yml apply before the",
        "# ones of this file. Increment matrixVersion on every change of this file.",
        f"vertical: {quoted(vertical_id)}",
        "matrixVersion: 1",
        "status: legacy",
    ]
    if icecat_category_id is not None:
        lines.append(f"icecatCategoryId: {icecat_category_id}")
    if shared_block:
        lines.append(shared_block)
    for name, values in (("featuredValues", featured), ("exclusions", exclusions)):
        if values:
            lines.append(f"{name}:")
            lines.extend(f"  - {quoted(value)}" for value in values)
    lines.append("attributes:")
    for key in keys:
        lines.append(f"  - key: {quoted(key)}")
        lines.append("    sources:")
        for source in sources_of(key, catalog[key]):
            lines.append(f"      - source: {quoted(source['source'])}")
            for field in ("icecatFeatureId", "icecatFeatureName", "icecatFeatureUnit"):
                if field in source:
                    value = source[field]
                    lines.append(f"        {field}: {value if isinstance(value, int) else quoted(value)}")
    return "\n".join(lines) + "\n"


def remove_top_level_block(text, field, path):
    """Removes ``field:`` and its block, with the comment lines just above it. The column-0 comment lines and blank
    lines right before the next top-level key stay: they introduce that key."""
    lines = text.split("\n")
    starts = [i for i, line in enumerate(lines) if re.match(rf"^{field}\s*:", line)]
    if len(starts) != 1:
        fail(f"{path}: expected one top-level {field}, found {len(starts)}")
    start = starts[0]
    end = next((i for i in range(start + 1, len(lines)) if re.match(r"^[A-Za-z_]", lines[i])), len(lines))
    while end > start + 1 and (lines[end - 1].strip() == "" or lines[end - 1].startswith("#")):
        end -= 1
    first = start
    while first > 0 and lines[first - 1].startswith("#"):
        first -= 1
    # The banner of _default.yml and of the generated verticals sits one blank line above
    if first == start and first > 1 and lines[first - 1].strip() == "" and lines[first - 2].startswith("#"):
        banner = first - 1
        while banner > 0 and lines[banner - 1].startswith("#"):
            banner -= 1
        if any("ATTRIBUTES CONFIGURATION" in line for line in lines[banner:first]):
            first = banner
    del lines[first:end]
    # No double blank line left where the block was
    if 0 < first < len(lines) and lines[first].strip() == "" and lines[first - 1].strip() == "":
        del lines[first]
    return "\n".join(lines)


def remove_catalog_fields(text, path):
    lines = text.split("\n")
    out = []
    i = 0
    while i < len(lines):
        line = lines[i]
        if re.match(r"^preferredSources\s*:", line):
            i += 1
            while i < len(lines) and re.match(r"^\s+-", lines[i]):
                i += 1
            continue
        if re.match(r"^  icecat\s*:", line):
            i += 1
            while i < len(lines) and (lines[i].startswith("   ") or lines[i].strip() == ""):
                if lines[i].strip() == "" and (i + 1 >= len(lines) or not lines[i + 1].startswith("   ")):
                    break
                i += 1
            continue
        out.append(line)
        i += 1
    # An emptied referentials block goes too
    result = []
    for index, line in enumerate(out):
        if re.match(r"^referentials\s*:\s*$", line):
            following = out[index + 1] if index + 1 < len(out) else ""
            if not following.startswith("  "):
                if result and result[-1].strip() == "" and following.strip() == "":
                    result.pop()
                continue
        result.append(line)
    text = "\n".join(result)
    data = yaml.load(text, Loader=Yaml12Loader)
    if "preferredSources" in data or (data.get("referentials") or {}).get("icecat"):
        fail(f"{path}: preferredSources or referentials.icecat left after the edit")
    return text


def main():
    catalog_files = {}
    catalog = {}
    for path in sorted(ATTRIBUTES.glob("*.yml")):
        entry = load(path)
        catalog[entry["key"]] = entry
        catalog_files[entry["key"]] = path

    default = load(VERTICALS / "_default.yml")
    default_attributes = default.get("attributesConfig") or {}
    default_keys = [config["key"] for config in default_attributes.get("configs") or []]
    default_featured = [as_string(v) for v in default_attributes.get("featuredValues") or []]
    default_exclusions = [as_string(v) for v in default_attributes.get("exclusions") or []]
    if not default_keys:
        fail("_default.yml has no attributesConfig: already migrated?")

    default_text = (VERTICALS / "_default.yml").read_text(encoding="utf-8")
    shared_block = shared_lists_block(default_text)
    shared = yaml.load(shared_block, Loader=Yaml12Loader)
    if [as_string(v) for v in shared["exclusions"]] != default_exclusions \
            or [as_string(v) for v in shared["featuredValues"]] != default_featured:
        fail("_default.yml: the copied featuredValues and exclusions differ from the parsed ones")
    matrices = {DEFAULT_ID: (None, [], [], merged(default_keys))}
    vertical_scales = {}
    vertical_paths = sorted(p for p in VERTICALS.glob("*.yml") if p.name != "_default.yml")
    for path in vertical_paths:
        vertical = load(path)
        vertical_id = vertical["id"]
        if path.stem != vertical_id:
            fail(f"{path.name}: id {vertical_id} differs from the file name")
        attributes = vertical.get("attributesConfig")
        if not attributes:
            fail(f"{path.name} has no attributesConfig: already migrated?")
        keys = []
        for config in attributes.get("configs") or []:
            key = config["key"]
            if key not in catalog:
                fail(f"{path.name}: {key} is not in attributes/*.yml")
            if set(config) != {"key"}:
                inline = {k: v for k, v in config.items() if k != "numericMapping"}
                reference = {k: v for k, v in catalog[key].items() if k != "numericMapping"}
                if inline != reference:
                    fail(f"{path.name}: {key} differs from its catalogue entry beyond numericMapping")
                vertical_scales.setdefault(key, {})[vertical_id] = config["numericMapping"]
            keys.append(key)
        matrices[vertical_id] = (
            vertical.get("icecatTaxonomyId"),
            merged([as_string(v) for v in attributes.get("featuredValues") or []]),
            merged([as_string(v) for v in attributes.get("exclusions") or []]),
            merged(default_keys, keys),
        )

    # Every input is checked: write
    MATRICES.mkdir(exist_ok=True)
    for vertical_id, (icecat_category_id, featured, exclusions, keys) in matrices.items():
        (MATRICES / f"{vertical_id}.yml").write_text(
            render_matrix(vertical_id, icecat_category_id, featured, exclusions, keys, catalog,
                          shared_block if vertical_id == DEFAULT_ID else None), encoding="utf-8")

    for path in [VERTICALS / "_default.yml", *vertical_paths]:
        text = path.read_text(encoding="utf-8")
        text = remove_top_level_block(text, "attributesConfig", path.name)
        if re.search(r"^icecatTaxonomyId\s*:", text, re.M):
            text = remove_top_level_block(text, "icecatTaxonomyId", path.name)
        path.write_text(text, encoding="utf-8")

    for key, path in catalog_files.items():
        entry = catalog[key]
        if "preferredSources" not in entry and not (entry.get("referentials") or {}).get("icecat") \
                and key not in vertical_scales:
            continue
        text = remove_catalog_fields(path.read_text(encoding="utf-8"), path.name)
        for scale_key, scales in vertical_scales.items():
            if scale_key != key:
                continue
            block = ["", "# Scale of the verticals that rate the same quantity on another scale, applied by the matrix",
                     "# compilation (ADR 0024). Air conditioners keep the A+++ to D scale of Delegated Regulation (EU)",
                     "# 626/2011: A+++ is their best class, D their worst (GOU-2137).", "numericMappingByVertical:"]
            for vertical_id, scale in scales.items():
                block.append(f"  {quoted(vertical_id)}:")
                block.extend(f"    {quoted(label)}: {value}" for label, value in scale.items())
            text = text.rstrip("\n") + "\n" + "\n".join(block) + "\n"
        path.write_text(text, encoding="utf-8")

    print(f"{len(matrices)} matrices written to {MATRICES.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
