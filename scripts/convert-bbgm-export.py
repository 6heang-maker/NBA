#!/usr/bin/env python3
"""Convert a user-exported Basketball GM real-player league to NBA_CATALOG_FILE."""

from __future__ import annotations

import argparse
from collections import Counter
import csv
from datetime import date
from decimal import Decimal, InvalidOperation
import hashlib
import json
from pathlib import Path
import sys
from typing import Any

from catalog_common import DEBUT_DATES, DRAFT_DATES, OPENING_DATE, TEAM_CODES, entry_age, load_json, validate_catalog
from real_ratings import ratings_from_history, read_raptor


BBGM_TEAM_CODES = {
    "BRK": "BKN", "CHO": "CHA", "GS": "GSW", "GSW": "GSW", "NOL": "NOP", "NOP": "NOP",
    "NYC": "NYK", "NYK": "NYK", "PHO": "PHX", "PHX": "PHX", "SA": "SAS",
    "SAS": "SAS",
}
RATING_MAP = {
    "overall": "ovr",
    "potential": "pot",
    "inside": "ins",
    "midrange": "fg",
    "threePoint": "tp",
    "freeThrow": "ft",
    "passing": "pss",
    "dribbling": "drb",
    "defense": "diq",
    "rebounding": "reb",
    "speed": "spd",
    "offensiveIq": "oiq",
    "defensiveIq": "diq",
}


def game_attribute(source: dict[str, Any], key: str) -> Any:
    attributes = source.get("gameAttributes", {})
    if isinstance(attributes, dict):
        return attributes.get(key)
    if isinstance(attributes, list):
        for row in attributes:
            if isinstance(row, dict) and row.get("key") == key:
                return row.get("value")
    return None


def normalize_team_code(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    value = value.upper()
    return BBGM_TEAM_CODES.get(value, value if value in TEAM_CODES else None)


def team_codes_by_tid(source: dict[str, Any]) -> dict[int, str]:
    mapping: dict[int, str] = {}
    for team in source.get("teams", []):
        if not isinstance(team, dict) or not isinstance(team.get("tid"), int):
            continue
        code = normalize_team_code(team.get("srID")) or normalize_team_code(team.get("abbrev"))
        if code is None:
            raise ValueError(f"Cannot map Basketball GM team {team!r} to an NBA code")
        if code in mapping.values():
            raise ValueError(f"Duplicate NBA team code in Basketball GM export: {code}")
        mapping[team["tid"]] = code
    missing = sorted(set(TEAM_CODES) - set(mapping.values()))
    if missing or len(mapping) != 30:
        raise ValueError(f"Expected 30 NBA teams; missing={missing}, mapped={len(mapping)}")
    return mapping


def player_name(player: dict[str, Any]) -> str:
    if isinstance(player.get("name"), str) and player["name"].strip():
        return player["name"].strip()
    parts = [player.get("firstName"), player.get("lastName")]
    name = " ".join(part.strip() for part in parts if isinstance(part, str) and part.strip())
    if not name:
        raise ValueError("Basketball GM player has no name")
    return name


def player_id(player: dict[str, Any]) -> str:
    if isinstance(player.get("srID"), str) and player["srID"].strip():
        return player["srID"].strip()
    if isinstance(player.get("pid"), int):
        return f"bbgm-pid-{player['pid']}"
    identity = {
        "name": player_name(player),
        "born": player.get("born"),
        "hgt": player.get("hgt"),
        "pos": player.get("pos"),
    }
    digest = hashlib.sha256(json.dumps(identity, sort_keys=True).encode()).hexdigest()[:20]
    return f"bbgm-derived-{digest}"


def ratings_row(player: dict[str, Any], latest_season: int) -> dict[str, Any]:
    rows = player.get("ratings")
    if not isinstance(rows, list) or not rows or not all(isinstance(row, dict) for row in rows):
        raise ValueError(f"{player_id(player)} has no Basketball GM ratings row")
    dated = [row for row in rows if isinstance(row.get("season"), int)]
    eligible = [row for row in dated if row["season"] <= latest_season]
    if eligible:
        return max(reversed(eligible), key=lambda row: row["season"])
    if not dated and len(rows) == 1:
        return rows[0]
    raise ValueError(f"{player_id(player)} has no ratings on or before Season {latest_season}")


def current_ratings(player: dict[str, Any], row: dict[str, Any]) -> dict[str, int]:
    missing = [source_key for source_key in RATING_MAP.values() if source_key not in row]
    if missing:
        missing_text = ", ".join(sorted(set(missing)))
        raise ValueError(
            f"{player_id(player)} ratings lack {missing_text}. Create the league first, then export it "
            "from Tools > Export League so Basketball GM includes calculated ovr/pot."
        )
    ratings: dict[str, int] = {}
    for target, source_key in RATING_MAP.items():
        value = row[source_key]
        if not isinstance(value, int) or isinstance(value, bool):
            raise ValueError(f"{player_id(player)} rating {source_key} is not an integer")
        ratings[target] = value
    return ratings


def contract(player: dict[str, Any]) -> tuple[int, int]:
    history = player.get("contracts")
    if isinstance(history, list):
        for row in history:
            if not isinstance(row, dict):
                continue
            start = row.get("start")
            amounts = row.get("amounts")
            if not isinstance(start, int) or not isinstance(amounts, list):
                continue
            expiration = start + len(amounts) - 1
            if start <= 2019 <= expiration:
                amount = amounts[2019 - start]
                dollars = salary_dollars(amount)
                if dollars:
                    return dollars, expiration
    current = player.get("contract")
    if isinstance(current, dict):
        amount = current.get("amount")
        expiration = current.get("exp")
        dollars = salary_dollars(amount)
        if dollars and type(expiration) is int and expiration >= 2019:
            return dollars, expiration
    raise ValueError(f"{player_id(player)} has no current Basketball GM contract")


def salary_dollars(amount):
    if type(amount) not in {int, float}:
        return None
    try:
        dollars = Decimal(str(amount)) * 1000
        if dollars.is_finite() and dollars > 0:
            return round(dollars)
    except InvalidOperation:
        pass
    return None


def load_roster_map(path: str | None) -> tuple[dict[str, str], dict[str, str], set[str], str | None]:
    if path is None:
        return {}, {}, set(), None
    data = roster_csv(path) if Path(path).suffix.lower() == ".csv" else load_json(path)
    if not isinstance(data, dict) or data.get("openingDate") != OPENING_DATE:
        raise ValueError(f"Opening roster map must declare openingDate={OPENING_DATE}")
    teams = data.get("teams")
    if not isinstance(teams, dict) or set(teams) != set(TEAM_CODES):
        raise ValueError("Opening roster map must contain exactly the 30 NBA team codes")
    assignments: dict[str, str] = {}
    two_way: dict[str, str] = {}
    for team_code, row in teams.items():
        if not isinstance(row, dict):
            raise ValueError(f"Opening roster map team {team_code} must be an object")
        roster = row.get("roster")
        two_way_players = row.get("twoWay", [])
        if not isinstance(roster, list) or not 10 <= len(roster) <= 15:
            raise ValueError(f"{team_code} roster map must contain 10-15 player IDs")
        if not isinstance(two_way_players, list):
            raise ValueError(f"{team_code} twoWay must be an array")
        for value in roster:
            if not isinstance(value, str) or value in assignments or value in two_way:
                raise ValueError(f"Duplicate or invalid opening roster player ID: {value!r}")
            assignments[value] = team_code
        for value in two_way_players:
            if not isinstance(value, str) or value in assignments or value in two_way:
                raise ValueError(f"Duplicate or invalid two-way player ID: {value!r}")
            two_way[value] = team_code
    values = data.get("freeAgents", [])
    if not isinstance(values, list) or any(not isinstance(value, str) for value in values):
        raise ValueError("freeAgents must be an array of player IDs")
    free_agents = set(values)
    if len(values) != len(free_agents) or free_agents.intersection(assignments.keys() | two_way.keys()):
        raise ValueError("Duplicate IDs in opening-roster or free-agent lists")
    source = data.get("source")
    if not isinstance(source, str) or not source.strip():
        raise ValueError("Opening roster map needs a source describing the as-of evidence")
    return assignments, two_way, free_agents, source


def roster_csv(path):
    teams = {code: {"roster": [], "twoWay": []} for code in TEAM_CODES}
    free_agents, sources = [], set()
    with open(path, encoding="utf-8-sig", newline="") as stream:
        rows = csv.DictReader(stream)
        if not {"openingDate", "source", "teamCode", "playerId", "status"}.issubset(rows.fieldnames or []):
            raise ValueError("Roster CSV needs openingDate, source, teamCode, playerId, status")
        for row in rows:
            if row["openingDate"] != OPENING_DATE or not row["source"] or not row["playerId"]:
                raise ValueError("Every roster CSV row needs a source, ID and 2018-10-16 snapshot date")
            sources.add(row["source"])
            status = row["status"]
            if status == "FA" and not row["teamCode"]:
                free_agents.append(row["playerId"])
            elif status in {"STANDARD", "TWO_WAY"} and (team := normalize_team_code(row["teamCode"])):
                teams[team]["roster" if status == "STANDARD" else "twoWay"].append(row["playerId"])
            else:
                raise ValueError(f"Invalid teamCode/status for {row['playerId']}")
    return {"openingDate": OPENING_DATE, "source": "; ".join(sorted(sources)), "teams": teams, "freeAgents": free_agents}


def make_player(
    source_player: dict[str, Any], entry_type: str, entry_year: int, team_code: str | None,
    evidence: dict[str, Any], two_way_team: str | None, raptor: dict | None,
) -> dict[str, Any]:
    identifier = player_id(source_player)
    born = source_player.get("born") if isinstance(source_player.get("born"), dict) else {}
    date_text = evidence.get("birthDate")
    birth = date.fromisoformat(date_text) if date_text else None
    born_year = birth.year if birth else born.get("year")
    if type(born_year) is not int:
        raise ValueError(f"{identifier} has no birth year")
    height = evidence.get("heightInches", source_player.get("hgt"))
    weight = evidence.get("weightPounds", source_player.get("weight"))
    position = evidence.get("position", source_player.get("pos"))
    if not isinstance(height, int) or not isinstance(weight, int) or not isinstance(position, str):
        raise ValueError(f"{identifier} has incomplete position/height/weight data")
    age = entry_age(entry_type, entry_year, born_year, birth)
    original = evidence.get("openingContract")
    salary, expiration = (0, 0)
    if entry_type == "ROSTER":
        salary, expiration = (original["salary"], original["endYear"]) if original else contract(source_player)
    if raptor is None:
        row = ratings_row(source_player, entry_year)
        rating_data = current_ratings(source_player, row)
        strength = row.get("stre")
        basis = "BBGM_GAME_RATING"
    else:
        rating_data, basis = ratings_from_history(raptor, identifier, age, position, height, weight)
        strength = None
    draft = source_player.get("draft") if isinstance(source_player.get("draft"), dict) else {}
    # Future draft numbers from the newly generated game are not historical results.
    completed_draft = draft if type(draft.get("year")) is int and draft["year"] <= 2018 else {}
    historical = {
        "birthDate": birth.isoformat() if birth else None, "birthYear": born_year,
        "nbaDebutSeasonEndYear": evidence.get("nbaDebutSeasonEndYear"),
        "historicalDraftYear": evidence.get("historicalDraftYear", completed_draft.get("year")),
        "historicalDraftRound": evidence.get("historicalDraftRound", completed_draft.get("round") or None),
        "historicalDraftPick": evidence.get("historicalDraftPick", completed_draft.get("pick") or None),
        "openingTwoWayTeam": two_way_team, "strengthRating": strength, "ratingsSource": basis,
        "ageBasis": "BIRTH_DATE" if birth else "BIRTH_YEAR_ESTIMATE",
    }
    return {
        "id": identifier,
        "name": player_name(source_player),
        "age": age,
        "position": position,
        "heightInches": height,
        "weightPounds": weight,
        "ratings": rating_data,
        "salary": salary,
        "contractEndYear": expiration,
        "teamCode": team_code,
        "entryType": entry_type,
        "entryYear": entry_year,
        "historical": historical,
    }


def pick_transfers(source: dict[str, Any]) -> list[dict[str, Any]]:
    if "pickTransfers" in source:
        if source.get("asOf") != OPENING_DATE or not isinstance(source["pickTransfers"], list):
            raise ValueError(f"Verified pick transfers must declare asOf={OPENING_DATE} and a pickTransfers array")
        return source["pickTransfers"]
    tids = team_codes_by_tid(source)
    transfers: dict[tuple[int, int, str], dict[str, Any]] = {}
    for pick in source.get("draftPicks", []):
        if not isinstance(pick, dict):
            continue
        year = pick.get("season", pick.get("year"))
        round_number = pick.get("round")
        if year not in {2019, 2020, 2021} or round_number not in {1, 2}:
            continue
        owner = tids.get(pick.get("tid"))
        original = tids.get(pick.get("originalTid"))
        if owner is None or original is None:
            raise ValueError(f"Draft pick has an unknown owner: {pick!r}")
        if owner != original:
            key = (year, round_number, original)
            if key in transfers:
                raise ValueError(f"Duplicate draft pick ownership row: {key}")
            transfers[key] = {
                "year": year,
                "round": round_number,
                "originalTeam": original,
                "ownerTeam": owner,
            }
    return [transfers[key] for key in sorted(transfers)]


def preseason(path, year):
    source = load_json(path)
    if not isinstance(source, dict):
        raise ValueError("Basketball GM export must be a JSON object")
    starting_season = source.get("startingSeason")
    game_season = game_attribute(source, "season")
    if year not in {starting_season, game_season}:
        raise ValueError(f"Basketball GM export must start in Season {year} (the {year - 1}–{str(year)[-2:]} season)")
    if starting_season not in {None, year} or game_season not in {None, year}:
        raise ValueError("Basketball GM export has conflicting season metadata")
    phase = game_attribute(source, "phase")
    if phase not in {None, 0}:
        raise ValueError("Basketball GM export must be created at the Preseason phase")
    return source


def real_players(source):
    if not isinstance(source.get("players"), list):
        raise ValueError("Basketball GM export has no players array")
    result = {}
    for player in source["players"]:
        if isinstance(player, dict) and player.get("real") is True:
            identifier = player_id(player)
            if identifier in result:
                raise ValueError(f"Duplicate Basketball GM player ID: {identifier}")
            result[identifier] = player
    return result


def supplemental(path):
    if not path:
        return {}, None
    data = load_json(path)
    if (not isinstance(data, dict) or not isinstance(data.get("source"), str) or not data["source"].strip()
            or not isinstance(data.get("players"), dict) or any(not isinstance(row, dict) for row in data["players"].values())):
        raise ValueError("Supplement must contain a source and a players object keyed by source ID")
    return data["players"], data["source"]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("export", help="Basketball GM league export (.json or .json.gz)")
    parser.add_argument("--output", required=True, help="NBA_CATALOG_FILE to write")
    parser.add_argument("--source", required=True, help="provenance of the user-supplied export")
    parser.add_argument("--reuse-basis", required=True, help="confirmed data reuse basis")
    parser.add_argument("--opening-rosters", help="2018-10-16 roster and confirmed free-agent map JSON or CSV")
    parser.add_argument("--supplement", help="verified birth dates, draft positions, debut years and opening contracts")
    parser.add_argument("--debut-export", action="append", default=[], metavar="YEAR=FILE",
                        help="optional Preseason league export for confirmed debuts for season end year 2020–2022")
    parser.add_argument("--draft-picks", help="optional file with opening pick ownership")
    parser.add_argument("--ratings-raptor", help="use CC BY 4.0 modern_RAPTOR_by_team.csv instead of BBGM ratings")
    parser.add_argument("--require-playable", action="store_true", help="require at least 60 candidates in every draft year")
    parser.add_argument("--report", help="write a validation report to this path, even when validation fails")
    args = parser.parse_args()

    source = preseason(args.export, 2019)
    tids = team_codes_by_tid(source)
    original = real_players(source)
    roster_map, two_way, free_agents, roster_source = load_roster_map(args.opening_rosters)
    evidence, evidence_source = supplemental(args.supplement)
    missing_ids = sorted((roster_map.keys() | two_way.keys() | free_agents) - original.keys())
    if missing_ids:
        raise ValueError(f"Opening roster map references players absent from the export: {missing_ids[:10]}")
    later = {}
    for argument in args.debut_export:
        year_text, separator, filename = argument.partition("=")
        if not separator or year_text not in {"2020", "2021", "2022"} or int(year_text) in later:
            raise ValueError("--debut-export needs a unique season-end YEAR=FILE (2020–2022)")
        later[int(year_text)] = real_players(preseason(filename, int(year_text)))
    raptor = read_raptor(args.ratings_raptor) if args.ratings_raptor else None

    def convert(player, kind, year, team=None):
        pid = player_id(player)
        return make_player(player, kind, year, team, evidence.get(pid, {}), two_way.get(pid), raptor)

    converted = {}
    skipped = Counter(generatedOrMalformed=len(source["players"]) - len(original))
    differences = []
    for identifier, player in original.items():
        tid = player.get("tid")
        draft = player.get("draft") if isinstance(player.get("draft"), dict) else {}
        draft_year = draft.get("year")
        debut = evidence.get(identifier, {}).get("nbaDebutSeasonEndYear")
        source_team = tids.get(tid)
        if identifier in roster_map or (not roster_map and source_team and debut not in DEBUT_DATES):
            converted[identifier] = convert(player, "ROSTER", 2019, roster_map.get(identifier, source_team))
        elif identifier in two_way or identifier in free_agents:
            converted[identifier] = convert(player, "FA", 2019)
        elif tid == -2 and draft_year in DRAFT_DATES:
            converted[identifier] = convert(player, "DRAFT", draft_year)
        elif debut in DEBUT_DATES:
            profile = later.get(debut, {}).get(identifier, player)
            converted[identifier] = convert(profile, "DEBUT", debut)
        elif tid == -1:
            converted[identifier] = convert(player, "FA", 2019)
            skipped["openingFaFromExportUnverified"] += 1
        else:
            skipped["outsideOpeningPool"] += 1
        if roster_map:
            result = converted.get(identifier)
            opening_team = result["teamCode"] if result else None
            if source_team != opening_team and (source_team or opening_team):
                differences.append({"id": identifier, "name": player_name(player), "exportTeam": source_team,
                                    "openingTeam": opening_team, "twoWayTeam": two_way.get(identifier),
                                    "classification": result["entryType"] if result else "UNCONFIRMED"})
    missing_debuts = []
    for identifier, record in evidence.items():
        year = record.get("nbaDebutSeasonEndYear")
        if year in DEBUT_DATES and identifier not in converted:
            profile = later.get(year, {}).get(identifier)
            if profile is not None:
                converted[identifier] = convert(profile, "DEBUT", year)
            else:
                missing_debuts.append(identifier)

    picks_source = load_json(args.draft_picks) if args.draft_picks else source
    if not isinstance(picks_source, dict):
        raise ValueError("Draft pick source must be a Basketball GM JSON object")
    transfers = pick_transfers(picks_source)

    sources = [args.source, *filter(None, (roster_source, evidence_source))]
    ratings_basis = ("Game estimates using FiveThirtyEight modern RAPTOR, CC BY 4.0; regular season through 2017–18. "
                     "Profiles without samples use position, age and size. See docs/local-data.md." if raptor is not None else
                     "Basketball GM game ratings at or before the target year of the exported preseason. "
                     "Defense and defensive IQ both use diq. These are game ratings.")
    catalog = {
        "source": "; ".join(sources),
        "reuseBasis": args.reuse_basis,
        "ratingsBasis": ratings_basis,
        "dataKind": "REAL",
        "entryYearBasis": "SEASON_END_YEAR",
        "openingDate": OPENING_DATE,
        "players": [converted[key] for key in sorted(converted)],
        "pickTransfers": transfers,
    }
    report = validate_catalog(catalog, require_playable=args.require_playable)
    report["skippedSourcePlayers"] = dict(sorted(skipped.items()))
    report["draftPickOwnershipSourcePresent"] = bool(args.draft_picks)
    report["openingRosterSource"] = roster_source or "UNVERIFIED_EXPORT_ASSIGNMENTS"
    report["openingDifferences"] = differences
    report["missingDebutProfiles"] = missing_debuts
    rendered_report = json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True)
    if args.report:
        Path(args.report).write_text(rendered_report + "\n", encoding="utf-8")
    if not report["valid"]:
        print(rendered_report, file=sys.stderr)
        return 1

    output_path = Path(args.output)
    output_path.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(rendered_report)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, json.JSONDecodeError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        raise SystemExit(2) from None
