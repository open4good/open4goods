#!/usr/bin/env python3
"""Read-only measure of the covers with added text, before and after a change (GOU-5540).

    # Before: random products with offers of each vertical, one CSV line per product.
    python3 scripts/diagnostics/cover_text_report.py --config <cfg> sample --verticals tv,smartphones --size 500 \\
        --out before.csv

    # After the next batch: the same products.
    python3 scripts/diagnostics/cover_text_report.py --config <cfg> sample --gtins before.csv --out after.csv

    # Share of covers with added text per vertical, then the covers that changed, to check by eye.
    python3 scripts/diagnostics/cover_text_report.py compare before.csv after.csv

`compare` only counts the products whose images all had a verdict (`imageInfo.addedText`) in both files: a product partly
analysed says nothing about its cover. `coverImagePath` and `imageInfo` are not indexed, so no aggregation can give
these counts. Credentials: see `stale_offers_report.py`.
"""

from __future__ import annotations

import argparse
import csv
import sys
from collections import Counter
from pathlib import Path

from stale_offers_report import DEFAULT_CONFIG, DEFAULT_INDEX, Es

SOURCE = ["vertical", "coverImagePath"] + [f"resources.{field}" for field in (
    "cacheKey", "evicted", "resourceType", "group", "imageInfo.width", "imageInfo.height", "imageInfo.addedText")]
FIELDS = ["gtin", "vertical", "cover", "cover_text", "short_side", "group", "images", "not_analysed",
          "clean_same_group", "clean_other_group"]
PAGE = 100
CLEAN_SIDE, SHOPPING_SIDE = 300, 500  # smallest short side of a replacement, the second for a cover that has it


def row(gtin: str, source: dict) -> dict:
    """One product: its cover, found by its cache key, and the number of its images without verdict."""
    path = source.get("coverImagePath") or ""
    images = [r for r in source.get("resources") or [] if r.get("resourceType") == "IMAGE" and not r.get("evicted")]
    infos = [r.get("imageInfo") or {} for r in images]
    cover = next((r for r in images if r.get("cacheKey") and path.endswith(f"_{r['cacheKey']}.webp")), {})
    info = cover.get("imageInfo") or {}
    side = min(info.get("width") or 0, info.get("height") or 0)
    floor = SHOPPING_SIDE if side >= SHOPPING_SIDE else CLEAN_SIDE
    clean = [r.get("group") == cover.get("group") for r, i in zip(images, infos)
             if i.get("addedText") is False and min(i.get("width") or 0, i.get("height") or 0) >= floor]
    return {"gtin": gtin, "vertical": source.get("vertical"), "cover": path, "cover_text": info.get("addedText", ""),
            "short_side": side, "group": cover.get("group", ""),
            "images": len(images), "not_analysed": sum(i.get("addedText") is None for i in infos),
            "clean_same_group": sum(clean), "clean_other_group": len(clean) - sum(clean)}


def sample(es: Es, index: str, args: argparse.Namespace) -> None:
    rows = []
    if args.gtins:
        gtins = [r["gtin"] for r in read(args.gtins)]
        for start in range(0, len(gtins), PAGE):
            page = gtins[start:start + PAGE]
            rows += search(es, index, {"ids": {"values": page}}, PAGE)
    else:
        for vertical in args.verticals.split(","):
            query = {"bool": {"filter": [{"term": {"vertical": vertical}}, {"range": {"offersCount": {"gt": 0}}}]}}
            rows += search(es, index, {"function_score": {"query": query, "random_score": {}}}, args.size)
    with args.out.open("w", newline="") as out:
        writer = csv.DictWriter(out, FIELDS)
        writer.writeheader()
        writer.writerows(rows)
    print(f"{len(rows)} products written to {args.out}")


def search(es: Es, index: str, query: dict, size: int) -> list[dict]:
    hits = es.call(f"/{index}/_search", {"size": size, "_source": SOURCE, "query": query})["hits"]["hits"]
    return [row(hit["_id"], hit["_source"]) for hit in hits]


def read(path: Path) -> list[dict]:
    with path.open(newline="") as lines:
        return list(csv.DictReader(lines))


def compare(before: Path, after: Path) -> None:
    analysed = [{r["gtin"]: r for r in read(path) if r["cover_text"] and r["not_analysed"] == "0"}
                for path in (before, after)]
    both = sorted(analysed[0].keys() & analysed[1].keys())
    products, flagged = Counter(), (Counter(), Counter())
    for gtin in both:
        vertical = analysed[0][gtin]["vertical"]
        products[vertical] += 1
        for i in (0, 1):
            flagged[i][vertical] += analysed[i][gtin]["cover_text"] == "True"
    print("| Vertical | Products fully analysed | Covers with text before | after |\n|---|---:|---:|---:|")
    for vertical, count in sorted(products.items()):
        shares = " | ".join(f"{f[vertical]} ({100 * f[vertical] / count:.1f} %)" for f in flagged)
        print(f"| {vertical} | {count} | {shares} |")
    print("\nCovers with text, by where an image without text exists: same group / other group only / none")
    for name, rows in zip(("before", "after"), analysed):
        texts = [rows[gtin] for gtin in both if rows[gtin]["cover_text"] == "True"]
        same = sum(r["clean_same_group"] != "0" for r in texts)
        none = sum(r["clean_same_group"] == r["clean_other_group"] == "0" for r in texts)
        print(f"{name}: {same} / {len(texts) - same - none} / {none}")
    print("\nChanged covers: gtin, then path, text, short side and group before -> after")
    for gtin in both:
        old, new = analysed[0][gtin], analysed[1][gtin]
        if old["cover"] != new["cover"]:
            print(gtin, " -> ".join(f"{r['cover']} {r['cover_text']} {r['short_side']} {r['group']}" for r in (old, new)))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument("--index", default=DEFAULT_INDEX)
    sub = parser.add_subparsers(dest="command", required=True)
    one = sub.add_parser("sample", help="write the cover of each product of a sample")
    chosen = one.add_mutually_exclusive_group(required=True)
    chosen.add_argument("--verticals", help="comma separated, --size random products with offers for each")
    chosen.add_argument("--gtins", type=Path, help="CSV of an earlier sample, to read the same products again")
    one.add_argument("--size", type=int, default=500)
    one.add_argument("--out", type=Path, required=True)
    two = sub.add_parser("compare", help="compare two samples of the same products")
    two.add_argument("before", type=Path)
    two.add_argument("after", type=Path)
    args = parser.parse_args()
    if args.command == "compare":
        compare(args.before, args.after)
    else:
        sample(Es(args.config), args.index, args)
    return 0


if __name__ == "__main__":
    sys.exit(main())
