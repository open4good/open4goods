"""Category sheet of the Extended EPREL collect (POC GOU-3274): loading, prompt and output schema.

A sheet is a YAML file of categories/ (one per pilot), taken from section 2 of the `qualification-<id>` documents of
GOU-3273. The prompt is collect-prompt.md rendered with the sheet and the product; the output schema is
schema/collect-output.schema.json with one required property per parameter key.
"""

from __future__ import annotations

import copy
import hashlib
import json
import re
import unicodedata
from dataclasses import dataclass
from decimal import Decimal
from pathlib import Path

import yaml

HERE = Path(__file__).resolve().parent
PROMPT_FILE = HERE / "collect-prompt.md"
SCHEMA_FILE = HERE / "schema" / "collect-output.schema.json"
LEVELS = {"G", "D", "I"}
TYPES = {"number", "text", "boolean"}
SCOPES = {"SKU", "FAMILY"}
SCOPE_LABELS = {"SKU": "SKU", "FAMILY": "famille"}
# Only these sample fields reach the agent: the blind test forbids any reference value (repairability index...).
PRODUCT_FIELDS = ("gtin", "brand", "model", "offerNames")
MAX_OFFER_NAMES = 10


@dataclass(frozen=True)
class Parameter:
    key: str
    level: str
    type: str
    definition: str
    sources: tuple[str, ...]
    scopes: tuple[str, ...]
    unit: str | None = None
    units: dict[str, Decimal] | None = None
    notes: str | None = None

    @property
    def scored(self) -> bool:
        """G and D parameters count in the score; I parameters only serve identity and estimation."""
        return self.level in {"G", "D"}


@dataclass(frozen=True)
class Sheet:
    id: str
    name: str
    source: str
    parameters: tuple[Parameter, ...]
    ignored: tuple[str, ...]
    derived: tuple[dict, ...]
    sha256: str

    def parameter(self, key: str) -> Parameter:
        return next(p for p in self.parameters if p.key == key)


def normalize_unit(unit: str) -> str:
    """Comparable form of a unit as written on a page: no accent, case, space, dot, dash, underscore or bracket
    except the ones of dB(A)."""
    text = strip_accents(unit).casefold().replace("₂", "2").replace("²", "2")
    text = re.sub(r"[\s._\-  ]", "", text)
    return text


def strip_accents(text: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFKD", text) if not unicodedata.combining(c))


def parse_factor(text: str) -> Decimal:
    """Factor of a unit, written as a decimal or a fraction ("1/12")."""
    numerator, _, denominator = str(text).partition("/")
    return Decimal(numerator) / Decimal(denominator) if denominator else Decimal(numerator)


def load_sheet(path: Path) -> Sheet:
    raw_bytes = Path(path).read_bytes()
    data = yaml.safe_load(raw_bytes)
    parameters = []
    seen = set()
    for item in data["parameters"]:
        key = item["key"]
        if key in seen:
            raise ValueError(f"{path}: duplicate parameter {key}")
        seen.add(key)
        if item["level"] not in LEVELS or item["type"] not in TYPES:
            raise ValueError(f"{path}: {key}: level must be one of {sorted(LEVELS)}, type one of {sorted(TYPES)}")
        scopes = tuple(item["scopes"])
        if not scopes or not set(scopes) <= SCOPES:
            raise ValueError(f"{path}: {key}: scopes must be a non-empty subset of {sorted(SCOPES)}")
        units = None
        if item["type"] == "number":
            if not item.get("units") or not item.get("unit"):
                raise ValueError(f"{path}: {key}: a number parameter needs `unit` and `units`")
            units = {normalize_unit(name): parse_factor(factor) for name, factor in item["units"].items()}
        parameters.append(Parameter(key=key, level=item["level"], type=item["type"], definition=item["definition"],
                                    sources=tuple(item["sources"]), scopes=scopes, unit=item.get("unit"),
                                    units=units, notes=item.get("notes")))
    for rule in data.get("derived", []):
        if not set(rule["inputs"]) | {rule["key"]} <= seen:
            raise ValueError(f"{path}: derived {rule['key']}: unknown parameter")
    return Sheet(id=data["id"], name=data["name"], source=data["source"], parameters=tuple(parameters),
                 ignored=tuple(data.get("ignored", [])), derived=tuple(data.get("derived", [])),
                 sha256=hashlib.sha256(raw_bytes).hexdigest())


def build_schema(sheet: Sheet) -> dict:
    """Output schema of the sheet, self-contained (no $ref): every parameter key is required, no other key."""
    base = json.loads(SCHEMA_FILE.read_text(encoding="utf-8"))
    definitions = base.pop("$defs")
    parameter = copy.deepcopy(definitions["parameter"])
    parameter["properties"]["values"]["items"] = copy.deepcopy(definitions["value"])
    base["properties"]["parameters"] = {
        "type": "object",
        "additionalProperties": False,
        "required": [p.key for p in sheet.parameters],
        "properties": {p.key: copy.deepcopy(parameter) for p in sheet.parameters},
    }
    # The CLI validator does not load the 2020-12 meta-schema: the keywords used here are the same in draft-07.
    base.pop("$id", None)
    base.pop("$schema", None)
    return base


def product_input(sample: dict) -> dict:
    """The product fields given to the agent: GTIN, brand, model and offer titles, nothing else."""
    gtin = str(sample.get("gtin", "")).strip()
    if not re.fullmatch(r"[0-9]{8,14}", gtin):
        raise ValueError(f"invalid GTIN in sample: {gtin!r}")
    names = [str(n).strip() for n in sample.get("offerNames") or [] if str(n).strip()]
    return {
        "gtin": gtin,
        "brand": str(sample.get("brand") or "").strip(),
        "model": str(sample.get("model") or "").strip(),
        "offerNames": list(dict.fromkeys(names))[:MAX_OFFER_NAMES],
    }


def _cell(text: str) -> str:
    return text.replace("|", "/").replace("\n", " ")


def render_parameters(sheet: Sheet) -> str:
    lines = ["| Clé | Niveau | Type | Unité attendue | Définition | Sources admises (ordre) | Portée admise |",
             "|---|---|---|---|---|---|---|"]
    for p in sheet.parameters:
        definition = p.definition + (f" ({p.notes})" if p.notes else "")
        lines.append("| " + " | ".join(_cell(c) for c in [
            f"`{p.key}`", p.level, p.type, p.unit or "", definition, " ; ".join(p.sources),
            ", ".join(SCOPE_LABELS[s] for s in p.scopes)]) + " |")
    return "\n".join(lines)


def render_prompt(sheet: Sheet, sample: dict, today: str) -> str:
    product = product_input(sample)
    lines = [f"- GTIN : `{product['gtin']}`", f"- Marque : {product['brand'] or '(inconnue)'}",
             f"- Modèle (catalogue, peu fiable) : {product['model'] or '(inconnu)'}", "- Titres d'offres :"]
    lines += [f"  - {name}" for name in product["offerNames"]] or ["  - (aucun)"]
    template = PROMPT_FILE.read_text(encoding="utf-8")
    replacements = {
        "{{CATEGORY_NAME}}": sheet.name,
        "{{TODAY}}": today,
        "{{PRODUCT}}": "\n".join(lines),
        "{{PARAMETERS}}": render_parameters(sheet),
        "{{IGNORED}}": "\n".join(f"- {item}" for item in sheet.ignored) or "- (rien)",
    }
    for placeholder, value in replacements.items():
        template = template.replace(placeholder, value)
    if "{{" in template:
        raise ValueError("unrendered placeholder in collect-prompt.md")
    return template
