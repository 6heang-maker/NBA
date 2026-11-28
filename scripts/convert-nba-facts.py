#!/usr/bin/env python3
"""Build a private game catalog from licensed roster/contract facts and FiveThirtyEight RAPTOR."""
import argparse
import csv
from datetime import date
import json
from pathlib import Path
import sys

from catalog_common import OPENING_DATE, entry_age, load_json, validate_catalog
from real_ratings import ratings_from_history, read_raptor


REQUIRED = {"id", "name", "birthYear", "position", "heightInches", "weightPounds",
            "entryType", "entryYear", "teamCode", "salary", "contractEndYear"}


def player(row, raptor):
    birth = date.fromisoformat(row["birthDate"]) if row.get("birthDate") else None
    birth_year = int(row["birthYear"])
    if birth and birth.year != birth_year:
        raise ValueError("birthDate and birthYear disagree")
    kind, year = row["entryType"].strip(), int(row["entryYear"])
    age = entry_age(kind, year, birth_year, birth)
    position, height, weight = row["position"].strip(), int(row["heightInches"]), int(row["weightPounds"])
    ref_id = row.get("raptorId") or row["id"]
    ratings, basis = ratings_from_history(raptor, ref_id.strip(), age, position, height, weight)
    historical = {key: int(row[key]) if row.get(key) else None for key in (
        "nbaDebutSeasonEndYear", "historicalDraftYear", "historicalDraftRound", "historicalDraftPick")}
    historical.update({"birthDate": birth.isoformat() if birth else None, "birthYear": birth_year,
                       "openingTwoWayTeam": row.get("openingTwoWayTeam") or None,
                       "ageBasis": "BIRTH_DATE" if birth else "BIRTH_YEAR_ESTIMATE", "ratingsSource": basis})
    return {"id": row["id"].strip(), "name": row["name"].strip(), "age": age, "position": position,
            "heightInches": height, "weightPounds": weight, "entryType": kind, "entryYear": year,
            "teamCode": row["teamCode"].strip() or None, "salary": int(row["salary"]), "contractEndYear": int(row["contractEndYear"]),
            "ratings": ratings, "historical": historical}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("facts", help="UTF-8 CSV with dated opening roster, contracts and draft/debut eligibility")
    parser.add_argument("--ratings-raptor", required=True, help="FiveThirtyEight modern_RAPTOR_by_team.csv")
    parser.add_argument("--source", required=True, help="source and as-of date for the supplied facts")
    parser.add_argument("--reuse-basis", required=True, help="reuse basis for the supplied facts")
    parser.add_argument("--draft-picks", help="verified asOf / pickTransfers JSON")
    parser.add_argument("--output", required=True)
    parser.add_argument("--report", required=True)
    args = parser.parse_args()
    raptor = read_raptor(args.ratings_raptor)
    players = []
    with open(args.facts, encoding="utf-8-sig", newline="") as stream:
        rows = csv.DictReader(stream)
        if not REQUIRED.issubset(rows.fieldnames or []):
            raise ValueError("Facts CSV lacks columns: " + ", ".join(sorted(REQUIRED - set(rows.fieldnames or []))))
        for number, row in enumerate(rows, start=2):
            try:
                players.append(player(row, raptor))
            except (AttributeError, KeyError, TypeError, ValueError) as error:
                raise ValueError(f"Facts CSV row {number}: {error}") from error
    picks = []
    if args.draft_picks:
        source = load_json(args.draft_picks)
        if not isinstance(source, dict) or source.get("asOf") != OPENING_DATE or not isinstance(source.get("pickTransfers"), list):
            raise ValueError(f"Pick transfers must declare asOf={OPENING_DATE} and a pickTransfers array")
        picks = source["pickTransfers"]
    catalog = {"source": args.source, "reuseBasis": args.reuse_basis, "dataKind": "REAL",
               "ratingsBasis": "Estimated using FiveThirtyEight modern RAPTOR (CC BY 4.0), regular season through 2017–18; "
                               "otherwise estimated from age, position and size. See docs/local-data.md.",
               "entryYearBasis": "SEASON_END_YEAR", "openingDate": OPENING_DATE,
               "players": sorted(players, key=lambda row: row["id"]), "pickTransfers": picks}
    result = validate_catalog(catalog, require_playable=True)
    Path(args.report).write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if result["valid"]:
        Path(args.output).write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"Wrote {len(players)} players. See {args.report}.")
        return 0
    print("; ".join(result["errors"][:12]), file=sys.stderr)
    return 1


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        raise SystemExit(2) from None
