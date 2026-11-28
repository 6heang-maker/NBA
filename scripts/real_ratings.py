"""Game ratings from FiveThirtyEight RAPTOR. Input rows are regular season through 2017–18."""
from collections import defaultdict
import csv
from math import isfinite


def read_raptor(path):
    required = {"player_id", "season", "season_type", "mp", "raptor_box_offense", "raptor_box_defense"}
    by_player = defaultdict(lambda: defaultdict(list))
    with open(path, encoding="utf-8-sig", newline="") as stream:
        records = csv.DictReader(stream)
        if not required.issubset(records.fieldnames or []):
            raise ValueError("Use FiveThirtyEight modern_RAPTOR_by_team.csv")
        for row in records:
            year = int(row["season"])
            if row["season_type"] != "RS" or not 2014 <= year <= 2018 or not row["player_id"]:
                continue
            try:
                minutes, offense, defense = (float(row[key]) for key in ("mp", "raptor_box_offense", "raptor_box_defense"))
            except ValueError:
                continue
            if minutes > 0 and all(map(isfinite, (minutes, offense, defense))):
                by_player[row["player_id"]][year].append((minutes, offense, defense))
    if not by_player:
        raise ValueError("RAPTOR file has no pre-opening regular-season rows")
    return by_player


def ratings_from_history(by_player, reference_id, age, position, height, weight):
    # Use 2017–18 first, then earlier seasons up to 900 minutes. Shrink small samples toward the position model.
    minutes = offense = defense = 0
    years = []
    for year, rows in sorted(by_player.get(reference_id, {}).items(), reverse=True):
        season_minutes = sum(row[0] for row in rows)
        take = min(season_minutes, 900 - minutes)
        offense += take * sum(row[0] * row[1] for row in rows) / season_minutes
        defense += take * sum(row[0] * row[2] for row in rows) / season_minutes
        minutes += take
        years.append(year)
        if minutes >= 900:
            break
    offense = offense / (minutes + 300)
    defense = defense / (minutes + 300)
    guard = position in {"PG", "SG", "G", "GF", "FG"}
    big = position in {"C", "F-C", "FC", "CF", "PF"}
    size = max(-4, min(6, (height - 78) * 0.9 + (weight - 220) * 0.025))
    maturity = max(-5, min(0, age - 24)) - max(0, age - 31) * 0.4
    attack = 56 + maturity + 3.2 * offense
    defend = 55 + maturity + 4.2 * defense
    ratings = {
        "inside": attack + (7 if big else -1) + size, "midrange": attack + (3 if guard else 0),
        "threePoint": attack + (5 if guard else -5 if big else 0), "freeThrow": attack + (8 if guard else 2),
        "passing": attack + (8 if guard else -3), "dribbling": attack + (10 if guard else -4),
        "defense": defend + 0.4 * size, "rebounding": defend + (9 if big else -5 if guard else 2) + size,
        "speed": 65 + (7 if guard else -4 if big else 0) - 0.7 * size - max(0, age - 29) * 0.8,
        "offensiveIq": attack + 3, "defensiveIq": defend + 3,
    }
    weighted = {"inside", "threePoint", "passing", "defense"}
    overall = sum(value * (2 if key in weighted else 1) for key, value in ratings.items()) / 15
    ratings["overall"] = overall
    ratings["potential"] = overall + max(0, 27 - age) * 1.65
    basis = "RAPTOR_RS_" + "_".join(str(year) for year in years) if years else "POSITION_AGE_SIZE_ESTIMATE"
    return {key: max(0, min(100, round(value))) for key, value in ratings.items()}, basis
