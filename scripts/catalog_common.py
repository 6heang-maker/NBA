#!/usr/bin/env python3
"""Shared catalog loading and validation for NBA GM data tools."""

from __future__ import annotations

from collections import Counter, defaultdict
from datetime import date
from gzip import GzipFile
import json
from pathlib import Path
from typing import Any


OPENING_DATE = "2018-10-16"
OPENING_CAP = 101_869_000
DRAFT_DATES = {2019: date(2019, 6, 20), 2020: date(2020, 11, 18), 2021: date(2021, 7, 29)}
DEBUT_DATES = {2020: date(2019, 10, 22), 2021: date(2020, 12, 22), 2022: date(2021, 10, 19)}
TEAM_CODES = (
    "ATL", "BOS", "BKN", "CHA", "CHI", "CLE", "DET", "IND", "MIA", "MIL",
    "NYK", "ORL", "PHI", "TOR", "WAS", "DAL", "DEN", "GSW", "HOU", "LAC",
    "LAL", "MEM", "MIN", "NOP", "OKC", "PHX", "POR", "SAC", "SAS", "UTA",
)
POSITIONS = {"PG", "SG", "SF", "PF", "C", "G", "F", "GF", "FG", "FC", "CF"}
RATING_KEYS = (
    "overall", "potential", "inside", "midrange", "threePoint", "freeThrow",
    "passing", "dribbling", "defense", "rebounding", "speed", "offensiveIq",
    "defensiveIq",
)


def load_json(path: str | Path) -> Any:
    source = Path(path)
    with source.open("rb") as raw:
        magic = raw.read(2)
        raw.seek(0)
        if magic == b"\x1f\x8b":
            with GzipFile(fileobj=raw) as compressed:
                return json.load(compressed)
        return json.load(raw)


def entry_age(entry_type, year, birth_year, birth_date):
    if entry_type == "DRAFT":
        reference = DRAFT_DATES[year]
    elif entry_type == "DEBUT":
        reference = DEBUT_DATES[year]
    else:
        reference = date.fromisoformat(OPENING_DATE)
    birthday_ahead = birth_date is not None and (reference.month, reference.day) < (birth_date.month, birth_date.day)
    return reference.year - birth_year - int(birthday_ahead)


def validate_catalog(catalog: dict[str, Any], require_playable: bool = False) -> dict[str, Any]:
    errors: list[str] = []
    warnings: list[str] = []

    for field in ("source", "reuseBasis", "ratingsBasis"):
        if not isinstance(catalog.get(field), str) or not catalog[field].strip():
            errors.append(f"{field} must be a non-empty string")
    if catalog.get("entryYearBasis") != "SEASON_END_YEAR":
        errors.append("entryYearBasis must be SEASON_END_YEAR")
    if catalog.get("openingDate") != OPENING_DATE:
        errors.append(f"openingDate must be {OPENING_DATE}")
    if catalog.get("dataKind") not in (None, "REAL", "FICTIONAL"):
        errors.append("dataKind must be REAL or FICTIONAL when supplied")

    players = catalog.get("players")
    pick_transfers = catalog.get("pickTransfers")
    if not isinstance(players, list):
        errors.append("players must be an array")
        players = []
    if not isinstance(pick_transfers, list):
        errors.append("pickTransfers must be an array")
        pick_transfers = []

    ids: set[str] = set()
    names: defaultdict[str, list[str]] = defaultdict(list)
    roster_counts: Counter[str] = Counter()
    payrolls: Counter[str] = Counter()
    entry_types: Counter[str] = Counter()
    draft_candidates: Counter[int] = Counter()
    debut_counts: Counter[int] = Counter()
    rating_sources: Counter[str] = Counter()
    contract_ends: Counter[int] = Counter()
    rating_mins = {key: 101 for key in RATING_KEYS}
    rating_maxes = {key: -1 for key in RATING_KEYS}

    for index, player in enumerate(players):
        label = f"players[{index}]"
        if not isinstance(player, dict):
            errors.append(f"{label} must be an object")
            continue
        player_id = player.get("id")
        if not isinstance(player_id, str) or not player_id:
            errors.append(f"{label}.id must be a non-empty string")
            continue
        if player_id in ids:
            errors.append(f"duplicate player id: {player_id}")
        ids.add(player_id)

        name = player.get("name")
        if not isinstance(name, str) or not name.strip():
            errors.append(f"{player_id}: name is required")
        else:
            names[name.casefold()].append(player_id)
        if player.get("position") not in POSITIONS:
            errors.append(f"{player_id}: invalid position {player.get('position')!r}")
        for field, minimum, maximum in (
            ("age", 14, 60), ("heightInches", 1, 120), ("weightPounds", 1, 600)
        ):
            value = player.get(field)
            if not isinstance(value, int) or isinstance(value, bool) or not minimum <= value <= maximum:
                errors.append(f"{player_id}: {field} must be an integer from {minimum} to {maximum}")

        ratings = player.get("ratings")
        if not isinstance(ratings, dict):
            errors.append(f"{player_id}: ratings must be an object")
        else:
            for key in RATING_KEYS:
                value = ratings.get(key)
                if not isinstance(value, int) or isinstance(value, bool) or not 0 <= value <= 100:
                    errors.append(f"{player_id}: ratings.{key} must be an integer from 0 to 100")
                else:
                    rating_mins[key] = min(rating_mins[key], value)
                    rating_maxes[key] = max(rating_maxes[key], value)

        entry_type = player.get("entryType")
        entry_types[str(entry_type)] += 1
        team_code = player.get("teamCode")
        salary = player.get("salary")
        contract_end = player.get("contractEndYear")
        entry_year = player.get("entryYear")
        historical = player.get("historical")
        if historical is not None:
            if not isinstance(historical, dict):
                errors.append(f"{player_id}: historical must be an object")
            else:
                rating_sources[str(historical.get("ratingsSource", "UNSPECIFIED"))] += 1
        if entry_type == "ROSTER":
            if team_code not in TEAM_CODES:
                errors.append(f"{player_id}: invalid roster team {team_code!r}")
            if not isinstance(salary, int) or isinstance(salary, bool) or salary <= 0:
                errors.append(f"{player_id}: roster salary must be a positive integer")
            if not isinstance(contract_end, int) or contract_end < 2019:
                errors.append(f"{player_id}: roster contractEndYear must be 2019 or later")
            if entry_year != 2019:
                errors.append(f"{player_id}: opening roster entryYear must be 2019")
            if team_code in TEAM_CODES:
                roster_counts[team_code] += 1
                if isinstance(salary, int):
                    payrolls[team_code] += salary
            if isinstance(contract_end, int):
                contract_ends[contract_end] += 1
        elif entry_type in {"FA", "DRAFT", "DEBUT"}:
            if team_code is not None or salary != 0 or contract_end != 0:
                errors.append(f"{player_id}: unassigned players require null team and zero contract")
            valid_year = (
                (entry_type == "FA" and entry_year == 2019)
                or (entry_type == "DRAFT" and entry_year in {2019, 2020, 2021})
                or (entry_type == "DEBUT" and entry_year in {2020, 2021, 2022})
            )
            if not valid_year:
                errors.append(f"{player_id}: invalid {entry_type} entryYear {entry_year!r}")
            elif entry_type == "DRAFT":
                draft_candidates[entry_year] += 1
            elif entry_type == "DEBUT":
                debut_counts[entry_year] += 1
        else:
            errors.append(f"{player_id}: invalid entryType {entry_type!r}")

    for team_code in TEAM_CODES:
        count = roster_counts[team_code]
        if not 10 <= count <= 15:
            errors.append(f"{team_code}: opening roster has {count} players, expected 10-15")
    if require_playable:
        for year in (2019, 2020, 2021):
            if draft_candidates[year] < 60:
                errors.append(f"{year}: {draft_candidates[year]} eligible draft candidates; 60 are required to play")

    pick_keys: set[tuple[int, int, str]] = set()
    pick_counts: Counter[int] = Counter({2019: 60, 2020: 60, 2021: 60})
    for index, transfer in enumerate(pick_transfers):
        label = f"pickTransfers[{index}]"
        if not isinstance(transfer, dict):
            errors.append(f"{label} must be an object")
            continue
        year = transfer.get("year")
        round_number = transfer.get("round")
        original = transfer.get("originalTeam")
        owner = transfer.get("ownerTeam")
        key = (year, round_number, original)
        if year not in {2019, 2020, 2021} or round_number not in {1, 2}:
            errors.append(f"{label}: year/round must identify a 2019-2021 first- or second-round pick")
        if original not in TEAM_CODES or owner not in TEAM_CODES:
            errors.append(f"{label}: originalTeam and ownerTeam must be NBA team codes")
        if key in pick_keys:
            errors.append(f"duplicate pick transfer: {key}")
        pick_keys.add(key)
        if original == owner:
            warnings.append(f"{label}: unchanged ownership can be omitted")

    duplicate_names = {
        name: player_ids for name, player_ids in names.items() if len(player_ids) > 1
    }
    if duplicate_names:
        warnings.append("duplicate display names found; IDs remain distinct")

    ratings_range = {
        key: {"min": rating_mins[key], "max": rating_maxes[key]}
        for key in RATING_KEYS
        if rating_maxes[key] >= 0
    }
    game_payrolls: Counter[str] = Counter()
    salary_adjustments = []
    for player in players:
        if not isinstance(player, dict) or player.get("teamCode") not in TEAM_CODES or type(player.get("salary")) is not int:
            continue
        team = player["teamCode"]
        original = player["salary"]
        adjusted = max(1, original * (OPENING_CAP - 15) // payrolls[team]) if payrolls[team] > OPENING_CAP else original
        game_payrolls[team] += adjusted
        if adjusted != original:
            salary_adjustments.append({"id": player.get("id"), "team": team, "sourceSalary": original, "gameSalary": adjusted})
    return {
        "valid": not errors,
        "errors": errors,
        "warnings": warnings,
        "players": len(players),
        "entryTypes": dict(sorted(entry_types.items())),
        "rosterCounts": {code: roster_counts[code] for code in TEAM_CODES},
        "payrolls": {code: payrolls[code] for code in TEAM_CODES},
        "gameOpeningPayrolls": {code: game_payrolls[code] for code in TEAM_CODES},
        "salaryAdjustments": salary_adjustments,
        "duplicateIds": len(players) - len(ids),
        "duplicateNames": duplicate_names,
        "ratingsRange": ratings_range,
        "contractEndYears": dict(sorted(contract_ends.items())),
        "pickTransfers": len(pick_transfers),
        "draftCandidates": {year: draft_candidates[year] for year in (2019, 2020, 2021)},
        "debutPlayers": {year: debut_counts[year] for year in (2020, 2021, 2022)},
        "ratingsSources": dict(sorted(rating_sources.items())),
        "impliedDraftPicks": dict(sorted(pick_counts.items())),
    }
