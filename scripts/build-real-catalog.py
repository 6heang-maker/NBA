#!/usr/bin/env python3
"""Download licensed historical inputs and build a private real-player catalog."""
import argparse
from collections import Counter, defaultdict
import csv
from datetime import date
import json
import math
from pathlib import Path
import re
import shutil
import sys
import unicodedata
from typing import NamedTuple
from urllib.request import urlopen

from catalog_common import OPENING_DATE, POSITIONS, TEAM_CODES, entry_age, load_json, validate_catalog
from real_ratings import ratings_from_history, read_raptor


ASSETS = "https://github.com/sportsdataverse/sportsdataverse-data/releases/download"
RAPTOR = "https://raw.githubusercontent.com/fivethirtyeight/data/4c1ff5e3aef1816ae04af63218015066e186c147/nba-raptor"
YEARS = range(2019, 2023)
TEAM_ALIASES = {"GS": "GSW", "NO": "NOP", "NY": "NYK", "SA": "SAS", "UTAH": "UTA", "WSH": "WAS"}
BOX_KEYS = {"pts": "points", "fgm": "field_goals_made", "fga": "field_goals_attempted",
            "tpm": "three_point_field_goals_made", "tpa": "three_point_field_goals_attempted",
            "ftm": "free_throws_made", "fta": "free_throws_attempted", "ast": "assists",
            "reb": "rebounds", "stl": "steals", "blk": "blocks"}


class Draft(NamedTuple):
    year: int
    round: int | None
    pick: int | None
    name: str
    bio: dict
    basis: str


def cached(cache, name, url):
    path = cache / name
    if not path.exists():
        print(f"Downloading {name}", flush=True)
        partial = path.with_suffix(".part")
        try:
            with urlopen(url, timeout=90) as response, partial.open("wb") as output:
                shutil.copyfileobj(response, output)
            partial.replace(path)
        except OSError as error:
            raise OSError(f"{name}: {error}. Source: {url}") from error
        finally:
            partial.unlink(missing_ok=True)
    return path


def records(cache, tag, name, required):
    path = cached(cache, f"{tag}-{name}.csv", f"{ASSETS}/{tag}/{name}.csv")
    with path.open(encoding="utf-8-sig", newline="") as source:
        rows = csv.DictReader(source)
        if not required <= set(rows.fieldnames or []):
            raise ValueError(f"Unexpected columns in {path.name}")
        yield from rows


def key(name):
    return "".join(ch for ch in unicodedata.normalize("NFKD", name.casefold()) if ch.isascii() and ch.isalnum())


def num(value):
    try:
        value = float(value)
        return value if math.isfinite(value) else 0
    except (TypeError, ValueError):
        return 0


def read_opening(cache, aliases):
    dates = {r["game_id"]: r["game_date"] for r in records(cache, "espn_nba_schedules", "nba_schedule_2019",
             {"game_id", "game_date", "season_type"}) if r["season_type"] == "2"}
    first = {}
    team_ids = set()
    markers = {}
    for row in records(cache, "espn_nba_game_rosters", "game_rosters_2019",
                       {"game_id", "team_id", "team_abbreviation", "athlete_id", "athlete_position"}):
        team = TEAM_ALIASES.get(row["team_abbreviation"], row["team_abbreviation"])
        day = dates.get(row["game_id"], "")
        if team not in TEAM_CODES or not OPENING_DATE <= day <= "2018-10-21":
            continue
        team_ids.add(row["team_id"])
        match = (day, row["game_id"])
        if team not in first or match < first[team]:
            first[team] = match
            markers[team] = {}
        if first[team] == match:
            pid = aliases.get(row["athlete_id"], row["athlete_id"])
            current = markers[team].get(pid)
            if current is None or current.get("did_not_play", "").lower() == "true":
                markers[team][pid] = row
    if set(markers) != set(TEAM_CODES) or len(team_ids) != 30:
        raise ValueError("Missing first-regular-game roster evidence")
    opening = {}
    for team, rows in markers.items():
        if not 10 <= len(rows) <= 15:
            raise ValueError(f"{team} opening game has {len(rows)} players; review the dated inputs")
        for pid, row in rows.items():
            if not pid or pid in opening:
                raise ValueError(f"Opening roster player ID is blank or assigned to two teams: {pid}")
            opening[pid] = (team, first[team][0], row)
    return opening, team_ids


def supplement_opening(cache, opening, links, names, profiles, box, drafts):
    match_ids = {r["game_id"] for _, _, r in opening.values()}
    matches = {r["nba_game_id"]: r["espn_game_id"] for r in records(cache, "nba_crosswalk", "nba_schedule_crosswalk_2019",
               {"nba_game_id", "espn_game_id", "season_type"}) if r["espn_game_id"] in match_ids and r["season_type"] == "Regular Season"}
    first = {(team, r["game_id"]): day for team, day, r in opening.values()}
    candidates = defaultdict(dict)
    excluded = []
    for row in records(cache, "nba_stats_game_rosters", "game_rosters_2019",
                       {"game_id", "team_abbreviation", "player_id", "first_name", "last_name"}):
        team = TEAM_ALIASES.get(row["team_abbreviation"], row["team_abbreviation"])
        day = first.get((team, matches.get(row["game_id"])))
        if not day:
            continue
        name = f"{row['first_name']} {row['last_name']}".strip()
        pid = player_identity(row["player_id"], name, links, names)
        if pid in opening:
            if opening[pid][0] != team:
                excluded.append({"name": name, "team": team, "reason": "CONFLICTING_OPENING_TEAM"})
        elif pid in profiles:
            weeks = sum(t["mp"] for t in box.get(pid, {}).values())
            rookie = pid in drafts and drafts[pid].year == 2018 and drafts[pid].round == 1
            candidates[team][pid] = (weeks, rookie, day, name)
        else:
            excluded.append({"name": name, "team": team, "reason": "UNLINKED_BIO"})
    counts = Counter(team for team, _, _ in opening.values())
    added = 0
    for team, available in sorted(candidates.items()):
        order = sorted(available, key=lambda pid: (-available[pid][0], not available[pid][1], pid))
        for pid in order:
            _, _, day, name = available[pid]
            if pid in opening or counts[team] >= 15:
                excluded.append({"name": name, "team": team, "reason": "CONFLICTING_OPENING_TEAM" if pid in opening else "ROSTER_LIMIT"})
                continue
            opening[pid] = (team, day, {"athlete_display_name": name, "nba_inactive": True})
            counts[team] += 1
            added += 1
    return added, excluded


def read_profiles(cache):
    profiles = defaultdict(dict)
    by_name = defaultdict(set)
    identities = defaultdict(set)
    for year in range(2018, 2023):
        for row in records(cache, "espn_nba_player_core", f"player_core_{year}",
                           {"athlete_id", "full_name", "date_of_birth", "height", "weight", "position_abbreviation"}):
            pid = row["athlete_id"]
            if not pid or not row["full_name"]:
                continue
            profiles[pid][year] = row
            if row["date_of_birth"]:
                identities[(key(row["full_name"]), row["date_of_birth"][:10])].add(pid)
            for name in (row["full_name"], row.get("display_name", "")):
                if name:
                    by_name[key(name)].add(pid)
    aliases = {}
    for ids in identities.values():
        if len(ids) > 1:
            canonical = min(ids, key=int)
            for pid in sorted(ids - {canonical}, key=int):
                aliases[pid] = canonical
                profiles[canonical] = profiles.pop(pid) | profiles[canonical]
    return profiles, {name: {aliases.get(pid, pid) for pid in ids} for name, ids in by_name.items()}, aliases


def read_boxscores(cache, team_ids, aliases):
    appearances = defaultdict(dict)
    stats = defaultdict(dict)
    for year in range(2017, 2023):
        game_players = set()
        for row in records(cache, "espn_nba_player_boxscores", f"player_box_{year}",
                           {"game_id", "season_type", "game_date", "athlete_id", "team_id", "minutes", "did_not_play", *BOX_KEYS.values()}):
            if row["season_type"] != "2" or row["team_id"] not in team_ids or row["did_not_play"].lower() == "true" or not row["minutes"]:
                continue
            pid = aliases.get(row["athlete_id"], row["athlete_id"])
            game_player = (row["game_id"], pid)
            if not pid or game_player in game_players:
                continue
            game_players.add(game_player)
            seen = appearances[pid]
            if year not in seen or row["game_date"] < seen[year]:
                seen[year] = row["game_date"]
            if year <= 2018:
                total = stats[pid].setdefault(year, Counter())
                total["mp"] += num(row["minutes"])
                for k, field in BOX_KEYS.items():
                    total[k] += num(row[field])
    return appearances, stats


def unique(items):
    return next(iter(items)) if len(items) == 1 else None


def read_links(cache, aliases):
    links = defaultdict(set)
    for year in YEARS:
        for row in records(cache, "nba_crosswalk", f"nba_player_crosswalk_{year}",
                           {"nba_player_id", "espn_athlete_id", "match_confidence"}):
            if row["nba_player_id"] and row["espn_athlete_id"] and num(row["match_confidence"]) >= .95:
                links[row["nba_player_id"]].add(aliases.get(row["espn_athlete_id"], row["espn_athlete_id"]))
    return links


def player_identity(nba_id, name, links, by_name):
    espn = links.get(nba_id, set())
    named = by_name.get(key(name), set())
    return unique(espn & named) or unique(espn) or unique(named) or f"nba-{nba_id}"


def read_drafts(cache, by_name, links):
    drafts = {}
    for year in range(2018, 2022):
        listed = list(records(cache, "nba_stats_draft", f"draft_{year + 1}",
                              {"season", "person_id", "player_name", "round_number", "overall_pick"}))
        rows = [row for row in listed if row["season"] == str(year + 1) and row.get("draft_type") == "Draft"]
        if {int(row["overall_pick"]) for row in rows} != set(range(1, 61)) or len(rows) != 60:
            raise ValueError(f"Expected 60 actual picks for {year}; review the NBA Stats draft file")
        espn_bios = {key(r["athlete_full_name"]): r for r in records(cache, "espn_nba_draft", f"draft_{year}",
                     {"athlete_full_name", "athlete_height", "athlete_weight", "athlete_position_abbreviation"})}
        for row in rows:
            name = row["player_name"]
            pid = player_identity(row["person_id"], name, links, by_name)
            if pid in drafts:
                raise ValueError(f"Conflicting draft records for {pid}")
            drafts[pid] = Draft(year, int(row["round_number"]), int(row["overall_pick"]), name,
                                espn_bios.get(key(name), {}), "NBA_DRAFTED")
    return drafts


def read_combine(cache, drafts, links, names, appearances, confirmed_before_opening):
    import duckdb

    later_draft = set()
    for season in range(2023, 2027):
        for row in records(cache, "nba_stats_draft", f"draft_{season}", {"person_id", "player_name", "draft_type"}):
            if row["draft_type"] == "Draft" and row["person_id"] and row["player_name"]:
                later_draft.add(player_identity(row["person_id"], row["player_name"], links, names))
    participants = {}
    with duckdb.connect() as con:
        for year in range(2019, 2022):
            filename = f"draftcombineplayeranthro_{year + 1}.parquet"
            path = cached(cache, filename, f"{ASSETS}/nba_stats_draft_combine/{filename}")
            rows = con.read_parquet(str(path)).select("player_id, player_name, position, height_wo_shoes, weight").fetchall()
            if not rows or not any(player_identity(str(i), n, links, names) in drafts for i, n, *rest in rows if i and n):
                raise ValueError(f"Draft combine {year} does not align with known draftees")
            for nba_id, name, position, height, weight in rows:
                if not nba_id or not name:
                    continue
                pid = player_identity(str(nba_id), name, links, names)
                debut = min(appearances.get(pid) or {9999: None})
                if pid in drafts or pid in later_draft or pid in confirmed_before_opening or debut <= year:
                    continue
                basis = "COMBINE_AND_DEBUT" if debut == year + 1 else "COMBINE_ENTRY_UNCONFIRMED"
                old = participants.get(pid)
                if old and old.basis == "COMBINE_AND_DEBUT":
                    continue
                bio = {"athlete_position_abbreviation": (position or "").replace("-", ""),
                       "combineHeight": round(num(height)), "athlete_weight": str(weight or "")}
                participants[pid] = Draft(year, None, None, name, bio, basis)
    return participants


def draft_height(value):
    sizes = [int(part) for part in re.findall(r"\d+", value)]
    return 12 * sizes[0] + sizes[1] if len(sizes) == 2 else 0


def profile(pid, season, profiles, draft, opening_row):
    bios = profiles.get(pid, {})
    ordered = sorted(bios, key=lambda year: (year > season, abs(year - season)))
    rows = [bios[year] for year in ordered]
    # Roster game positions are dated; measurements and birth dates can also come from player core or draft bio.
    measured_height = next((round(num(row["height"])) for row in rows if num(row["height"]) > 0), 0)
    measured_weight = next((round(num(row["weight"])) for row in rows if num(row["weight"]) > 0), 0)
    bio = draft.bio if draft else {}
    name = next((row["full_name"] for row in rows), draft.name if draft else opening_row.get("athlete_display_name"))
    if not name:
        raise ValueError(f"Missing player name for {pid}")
    birth_text = next((row["date_of_birth"][:10] for row in rows if row["date_of_birth"]), "")
    birth = date.fromisoformat(birth_text) if birth_text else None
    position = next((p for p in [opening_row.get("athlete_position"), *(r["position_abbreviation"] for r in rows),
                                  bio.get("athlete_position_abbreviation")] if p in POSITIONS), None)
    height = measured_height or bio.get("combineHeight") or draft_height(bio.get("athlete_height", ""))
    weight_text = re.search(r"\d+(?:\.\d+)?", bio.get("athlete_weight", ""))
    weight = measured_weight or (round(num(weight_text[0])) if weight_text else 0)
    estimated = [label for label, value in (("height", height), ("weight", weight), ("position", position)) if not value]
    if not position:
        position = "G" if height and height <= 77 else "C" if height >= 82 else "F"
    height = height or {"G": 76, "PG": 75, "SG": 77, "C": 83}.get(position, 80)
    weight = weight or max(175, 200 + (height - 77) * 7)
    birth_year = birth.year if birth else season - (20 if draft else 26)
    return name, birth, birth_year, position, height, weight, estimated


def clamp(value):
    return max(0, min(100, round(value)))


def game_ratings(pid, name, age, position, height, weight, draft, history, reference, box):
    base, source = ratings_from_history(history, unique(reference[key(name)]), age, position, height, weight)
    box_years = []
    total = Counter()
    for year, stats in sorted(box.get(pid, {}).items(), reverse=True):
        minutes = stats["mp"]
        if minutes <= 0:
            continue
        share = min(900 - total["mp"], minutes) / minutes
        for metric, value in stats.items():
            total[metric] += value * share
        box_years.append(year)
        if total["mp"] >= 899.999:
            break
    if box_years:
        minutes = total["mp"]
        per36 = lambda metric: total[metric] * 36 / (minutes + 220)
        two = (total["fgm"] - total["tpm"] + 30) / (max(0, total["fga"] - total["tpa"]) + 60)
        three = (total["tpm"] + 13.6) / (total["tpa"] + 40)
        free = (total["ftm"] + 15) / (total["fta"] + 20)
        shooting = {"inside": 59 + 72 * (two - .5) + .6 * per36("pts"),
                    "midrange": 53 + 55 * (two - .5) + .55 * per36("pts"),
                    "threePoint": 54 + 100 * (three - .34) + 1.7 * per36("tpa"),
                    "freeThrow": 60 + 90 * (free - .70), "passing": 48 + 4.2 * per36("ast"),
                    "rebounding": 48 + 3.5 * per36("reb"),
                    "defense": base["defense"] - 5 + 4 * (per36("stl") + per36("blk"))}
        for k, value in shooting.items():
            base[k] = clamp(.4 * base[k] + .6 * value)
        source = "BOX_RS_" + "_".join(str(y) for y in box_years) + "+" + source
    elif draft and draft.pick is not None:
        # A modest scouting prior from the actual draft position, with zero future NBA statistics.
        bump = max(0, 8 - draft.pick / 8)
        for stat in ("inside", "midrange", "passing", "defense", "offensiveIq", "defensiveIq"):
            base[stat] = clamp(base[stat] + bump)
        source += "_DRAFT_SCOUTING"
    doubled = {"inside", "threePoint", "passing", "defense"}
    base["overall"] = clamp(sum(v * (2 if k in doubled else 1) for k, v in base.items()
                                if k not in {"overall", "potential"}) / 15)
    base["potential"] = clamp(base["overall"] + max(0, 27 - age) * 1.65)
    return base, source


def official_contracts(path):
    if path is None:
        return {}
    result = {}
    with path.open(encoding="utf-8-sig", newline="") as stream:
        rows = csv.DictReader(stream)
        if not {"playerId", "asOf", "source", "salary", "endYear"} <= set(rows.fieldnames or []):
            raise ValueError("Contract CSV needs playerId,asOf,source,salary,endYear")
        for row in rows:
            if row["asOf"] != OPENING_DATE or not row["source"].strip() or row["playerId"] in result:
                raise ValueError("Contracts must be unique with 2018-10-16 source evidence")
            salary = int(row["salary"]) if row["salary"] else None
            end = int(row["endYear"]) if row["endYear"] else None
            if (salary is not None and not 0 < salary <= 2_147_483_647) or (end is not None and not 2019 <= end <= 2024):
                raise ValueError(f"Invalid opening contract for {row['playerId']}")
            result[row["playerId"]] = (salary, end, row["source"])
    return result


def signed_terms(kind, age, ratings, draft, evidence):
    if kind != "ROSTER":
        return 0, 0, None, None
    salary, end, _ = evidence
    if draft and draft.year == 2018:
        estimated_salary = max(900_000, 6_000_000 - (draft.pick - 1) * 160_000) if draft.round == 1 else 950_000
        estimated_end = 2021 if draft.round == 1 else 2020
    else:
        impact = max(0, (ratings["overall"] - 48) / 33)
        estimated_salary = min(32_000_000, round((1_250_000 + 25_000_000 * impact ** 2) / 1000) * 1000)
        estimated_end = 2019 + (2 if age < 31 and ratings["overall"] >= 69 else 1 if age < 33 and ratings["overall"] >= 61 else 0)
    return (salary or estimated_salary, end or estimated_end, "VERIFIED" if salary else "GAME_ESTIMATE",
            "VERIFIED" if end else "GAME_ESTIMATE")


def verified_picks(path):
    if path is None:
        return [], None
    data = load_json(path)
    if (not isinstance(data, dict) or data.get("asOf") != OPENING_DATE or not data.get("source")
            or not isinstance(data.get("pickTransfers"), list)):
        raise ValueError("Pick snapshot needs asOf, source and pickTransfers")
    transfers = []
    for transfer in data["pickTransfers"]:
        if not isinstance(transfer, dict) or not {"year", "round", "originalTeam", "ownerTeam"} <= transfer.keys():
            raise ValueError("Pick transfers need year, round, originalTeam and ownerTeam")
        if transfer.get("tradedOn") and date.fromisoformat(transfer["tradedOn"]) >= date.fromisoformat(OPENING_DATE):
            raise ValueError("Pick transfers with dated evidence must precede 2018-10-16")
        transfers.append({field: transfer[field] for field in ("year", "round", "originalTeam", "ownerTeam")})
    return transfers, data["source"]


def known_first_season(history, name, birth_year):
    seasons = [year for year in history.get(key(name), {}).values() if year >= birth_year + 16]
    return seasons[0] if len(seasons) == 1 else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, default=Path("data/private/source-cache"))
    parser.add_argument("--output", type=Path, default=Path("data/private/real-catalog.json"))
    parser.add_argument("--report", type=Path, default=Path("data/private/import-report.json"))
    parser.add_argument("--contracts", type=Path, help="optional documented 2018-10-16 salary/end-year CSV")
    parser.add_argument("--draft-picks", type=Path, help="optional documented 2018-10-16 pick-ownership JSON")
    parser.add_argument("--no-combine", action="store_true", help="omit optional parquet combine data")
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    profiles, names, aliases = read_profiles(args.cache)
    opening, team_ids = read_opening(args.cache, aliases)
    appearances, box = read_boxscores(args.cache, team_ids, aliases)
    links = read_links(args.cache, aliases)
    drafts = read_drafts(args.cache, names, links)
    added_inactive, excluded_inactive = supplement_opening(args.cache, opening, links, names, profiles, box, drafts)
    if not args.no_combine:
        drafts.update(read_combine(args.cache, drafts, links, names, appearances, opening))
    modern = cached(args.cache, "modern_raptor.csv", f"{RAPTOR}/modern_RAPTOR_by_team.csv")
    historical = cached(args.cache, "historical_raptor.csv", f"{RAPTOR}/historical_RAPTOR_by_player.csv")
    history = read_raptor(modern)
    reference, first_nba = defaultdict(set), defaultdict(dict)
    with historical.open(encoding="utf-8-sig", newline="") as stream:
        for row in csv.DictReader(stream):
            year = int(row["season"])
            identity = key(row["player_name"])
            if year <= 2018:
                reference[identity].add(row["player_id"])
            if year <= 2022 and num(row["mp"]) > 0:
                player_seasons = first_nba[identity]
                player_seasons[row["player_id"]] = min(year, player_seasons.get(row["player_id"], year))
    contracts = official_contracts(args.contracts)
    roster_ids = {f"espn-{pid}" for pid in opening}
    if set(contracts) - roster_ids:
        raise ValueError(f"Contracts contain unknown opening roster IDs: {sorted(set(contracts) - roster_ids)[:6]}")
    entries = {pid: ("ROSTER", 2019) for pid in opening}
    # Real 2018–19 names seen in a later game enter the simulated FA pool as a game assumption.
    entries.update({pid: ("FA", 2019) for pid, years in appearances.items() if 2019 in years and pid not in entries})
    for pid, draft in drafts.items():
        if draft.year >= 2019:
            if pid in entries:
                raise ValueError(f"Future draftee also appears in 2018–19: {pid}")
            entries[pid] = ("DRAFT", draft.year)
    for pid, years in appearances.items():
        if pid in entries or min(years) < 2020 or pid not in profiles:
            continue
        first = min(years)
        bio = profiles[pid].get(first) or next(iter(profiles[pid].values()))
        birth = bio["date_of_birth"][:4]
        prior = known_first_season(first_nba, bio["full_name"], int(birth) if birth else first - 40)
        if prior is None or prior >= first:
            entries[pid] = ("DEBUT", first)
    players = []
    shortages = Counter()
    for pid, (kind, year) in sorted(entries.items()):
        draft = drafts.get(pid)
        team, day, opening_row = opening.get(pid, (None, None, {}))
        name, birth, birth_year, position, height, weight, estimated = profile(pid, year, profiles, draft, opening_row)
        age = entry_age(kind, year, birth_year, birth)
        ratings, basis = game_ratings(pid, name, age, position, height, weight, draft, history, reference, box)
        identity = pid if pid.startswith("nba-") else f"espn-{pid}"
        salary, end, salary_basis, end_basis = signed_terms(kind, age, ratings, draft, contracts.get(identity, (None, None, None)))
        prior = min(known_first_season(first_nba, name, birth_year) or 9999, min(appearances.get(pid, {9999: None})))
        info = {"birthDate": birth.isoformat() if birth else None, "birthYear": birth_year,
                "ageBasis": "BIRTH_DATE" if birth else "GAME_AGE_ESTIMATE", "nbaDebutSeasonEndYear": prior if prior < 9999 else None,
                "historicalDraftYear": draft.year if draft and draft.pick else None, "historicalDraftRound": draft.round if draft else None,
                "historicalDraftPick": draft.pick if draft else None, "draftBasis": draft.basis if draft else None, "ratingsSource": basis,
                "rosterBasis": (f"FIRST_GAME_INACTIVE_{day}" if opening_row.get("nba_inactive") else f"FIRST_REGULAR_GAME_{day}")
                if day else "GAME_FA" if kind == "FA" else None,
                "measurementsBasis": ",".join(estimated) or None, "salaryBasis": salary_basis, "contractEndBasis": end_basis}
        shortages.update(estimated + ([] if birth else ["birthDate"]))
        players.append({"id": identity, "name": name, "age": age, "position": position,
                        "heightInches": height, "weightPounds": weight, "ratings": ratings,
                        "salary": salary, "contractEndYear": end, "teamCode": team, "entryType": kind,
                        "entryYear": year, "historical": info})
    transfers, pick_source = verified_picks(args.draft_picks)
    catalog = {"source": "SportsDataverse hoopR NBA ESPN and NBA Stats release CSVs; FiveThirtyEight NBA RAPTOR",
               "reuseBasis": "CC BY 4.0, transformed for private play; attribution in docs/real-catalog.md",
               "ratingsBasis": "Game estimates from 2016–17 and 2017–18 regular season box scores and pre-2018–19 RAPTOR; "
                               "otherwise age, position, size and a draft scouting prior. No 2018–19 or later performance used.",
               "entryYearBasis": "SEASON_END_YEAR", "openingDate": OPENING_DATE, "dataKind": "REAL",
               "players": players, "pickTransfers": transfers}
    report = validate_catalog(catalog, require_playable=True)
    report.update({"openingGameInactiveAdded": added_inactive, "openingInactiveNeedsReview": excluded_inactive,
        "draftEvidence": {str(y): dict(Counter(p["historical"]["draftBasis"] for p in players if p["entryType"] == "DRAFT"
                                               and p["entryYear"] == y)) for y in range(2019, 2022)},
        "mergedSourceAliases": len(aliases), "profileEstimates": dict(shortages), "salaryBasis": dict(Counter(
        p["historical"]["salaryBasis"] for p in players if p["entryType"] == "ROSTER")),
        "contractEndBasis": dict(Counter(p["historical"]["contractEndBasis"] for p in players if p["entryType"] == "ROSTER")),
        "openingGameDates": {team: day for team, day, _ in opening.values()},
        "supplementalContractSources": sorted({row[2] for row in contracts.values()}), "pickOwnershipSource": pick_source})
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if not report["valid"]:
        raise ValueError("; ".join(report["errors"][:10]))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    staged = args.output.with_suffix(".part")
    try:
        staged.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        staged.replace(args.output)
    finally:
        staged.unlink(missing_ok=True)
    print(f"{len(players)} real players; {len(opening)} opening rosters; see {args.report}.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, ImportError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        raise SystemExit(1) from None
