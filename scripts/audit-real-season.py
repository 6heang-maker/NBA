#!/usr/bin/env python3
"""Measure rating, game, and market balance on fresh saves in a disposable real-data database."""
import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
import runpy
from statistics import mean, median
import unicodedata

helpers = runpy.run_path(str(Path(__file__).with_name("test-market.py")))
Client = helpers["Client"]
selection = helpers["selection"]
trade_package = helpers["package"]
assert_legal_finances = helpers["assert_legal_finances"]
EXAMPLES = ("LeBron James", "Stephen Curry", "Kevin Durant", "James Harden", "Russell Westbrook",
            "Kawhi Leonard", "Anthony Davis", "Giannis Antetokounmpo", "Nikola Jokic", "Joel Embiid", "Luka Doncic")
RATING_FIELDS = ("overall", "potential", "inside", "threePoint", "freeThrow", "passing", "rebounding", "defense")
SHOTS = ("fieldGoals", "threePointers", "freeThrows")
LEADERS = ("points", "rebounds", "assists", "steals", "blocks", "minutes")


def name_key(name):
    return "".join(char for char in unicodedata.normalize("NFKD", name.lower()) if char.isascii() and char.isalnum())


def percentiles(values):
    return [min(values), round(median(values), 2), max(values)]


def rating_summary(players):
    return {field: percentiles([p["ratings"][field] for p in players]) for field in RATING_FIELDS}


def rank(players, field, count):
    return sorted(players, key=lambda p: (-p["ratings"][field], -p["ratings"]["overall"], p["name"]))[:count]


def opening_review(client, catalog, teams):
    roster = []
    strength = {}
    for team in teams:
        view = client.request(client.path + "/roster?team=" + team)
        players = view["roster"]
        assert sum(p["starter"] for p in players) == 5 and len(players) == 15
        assert sum(p["rotationMinutes"] for p in players) == 240
        strength[team] = round(sum(p["ratings"]["overall"] * p["rotationMinutes"] for p in players) / 240, 2)
        roster.extend(players)
    assert len({p["sourcePlayerId"] for p in roster}) == len(roster) == 450
    names = {name_key(p["name"]): p for p in roster}
    opening_players = [p for p in catalog if p["entryType"] == "ROSTER"]
    bio_by_id = {p["id"]: p["historical"] for p in opening_players}

    def report_player(p):
        return {"name": p["name"], "team": p["teamCode"], "age": p["age"], "position": p["position"],
                "rotationMinutes": p["rotationMinutes"], "starter": p["starter"],
                "ratings": {field: p["ratings"][field] for field in RATING_FIELDS},
                "ratingsBasis": bio_by_id[p["sourcePlayerId"]]["ratingsSource"]}

    return {"strength": strength, "examples": [report_player(names[name_key(name)]) for name in EXAMPLES],
            "overallTop30": [report_player(p) for p in rank(roster, "overall", 30)],
            "potentialTop30": [report_player(p) for p in rank(roster, "potential", 30)],
            "positionRatings": {position: rating_summary([p for p in roster if p["position"] == position])
                                for position in sorted({p["position"] for p in roster})},
            "starters": rating_summary([p for p in roster if p["starter"]]),
            "bench": rating_summary([p for p in roster if not p["starter"]])}


def market_review(client, controlled, teams):
    finances = client.market("/finances")
    assert_legal_finances(finances)
    assert finances["ownedPicks"]
    options = [client.market("/trade-options?partner=" + team) for team in teams if team != controlled]
    # Propose the cheapest controlled player for the most valuable rival.
    rival = max(options, key=lambda o: max(p["partnerValue"] for p in o["partner"]["players"]))
    low = min(rival["controlled"]["players"], key=lambda p: p["ownerValue"])
    star = max(rival["partner"]["players"], key=lambda p: p["partnerValue"])
    preview = client.market("/trades/preview", "POST",
                            trade_package(rival["partner"]["teamCode"], selection([low]), selection([star])))
    assert not preview["acceptable"] and "INSUFFICIENT_VALUE" in [p["code"] for p in preview["issues"]]

    clubs = [options[0]["controlled"], *(o["partner"] for o in options)]
    rights = [p for club in clubs for p in club["picks"]]
    assert len({(p["draftYear"], p["draftRound"], p["originalTeam"]) for p in rights}) == len(rights) == 180
    player_values = [p for club in clubs for p in club["players"]]
    first = [p["ownerValue"] for p in rights if p["draftRound"] == 1]
    second = [p["ownerValue"] for p in rights if p["draftRound"] == 2]
    demands = client.market("/free-agents")["players"]
    return {"rejectedStarTrade": {"target": star["player"]["name"], "offered": low["player"]["name"],
                                  "issues": [p["code"] for p in preview["issues"]]},
            "firstRoundValues": percentiles(first), "secondRoundValues": percentiles(second),
            "youngHighPotentialValue": percentiles([p["ownerValue"] for p in player_values
                                                    if p["player"]["age"] <= 23 and p["player"]["ratings"]["potential"] >= 65]),
            "highestSalary": [{"name": p["player"]["name"], "salary": p["player"]["salary"], "value": p["ownerValue"]}
                              for p in sorted(player_values, key=lambda p: -p["player"]["salary"])[:10]],
            "freeAgentDemands": percentiles([p["minimumSalary"] for p in demands]),
            "openingPayroll": percentiles([p["budget"]["payroll"] for p in finances["teams"]])}


def completed_review(client, league, strength):
    stats = client.request(client.path + "/season/player-stats?year=2019")
    schedule = client.request(client.path + "/season/schedule?year=2019")
    assert league["regularGamesCompleted"] == len(schedule) == 645
    point_totals = Counter()
    for game in schedule:
        point_totals[game["homeTeamCode"]] += game["homeScore"]
        point_totals[game["awayTeamCode"]] += game["awayScore"]
    assert sum(p["totalPoints"] for p in stats) == sum(point_totals.values())
    excess_seconds = sum(p["totalSeconds"] for p in stats) - 645 * 2 * 240 * 60
    extra_period_seconds = 2 * 5 * 5 * 60
    assert excess_seconds >= 0 and excess_seconds % extra_period_seconds == 0
    overtimes = excess_seconds // extra_period_seconds
    shots = {kind: [sum(p[kind + suffix] for p in stats) for suffix in ("Made", "Attempted")]
             for kind in SHOTS}
    percentages = {kind: round(100 * made / attempted, 2) for kind, (made, attempted) in shots.items()}
    eligible = [p for p in stats if p["games"] >= 12]
    leaders = {field: [{"name": p["name"], "games": p["games"], "average": round(p[field + "PerGame"], 2),
                        "minutes": round(p["minutesPerGame"], 2)}
                       for p in sorted(eligible, key=lambda p: -p[field + "PerGame"])[:5]] for field in LEADERS}
    standings = {p["teamCode"]: p for side in league["standings"].values() for p in side}
    seeded = sorted(strength, key=strength.get, reverse=True)
    assert all(p["wins"] + p["losses"] == 43 for p in standings.values())
    def win_rate(codes):
        return round(sum(standings[team]["wins"] for team in codes) / (43 * len(codes)), 3)

    trades = client.market("/trades")
    ratios = [t[side + "ReceivedValue"] / t[side + "SentValue"] for t in trades for side in ("first", "second")]
    assert all(t["automatic"] for t in trades) and all(ratio >= .92 - .000001 for ratio in ratios), ratios
    assert_legal_finances(client.market("/finances"))
    per_team = {stat.lower(): round(sum(p["total" + stat] for p in stats) / (645 * 2), 2)
                for stat in ("Rebounds", "Assists", "Steals", "Blocks")}
    return {"champion": league["champion"], "scoring": round(sum(point_totals.values()) / (645 * 2), 2),
            "percentages": percentages, "shotTotals": shots, "overtimePeriods": overtimes,
            "leaders": leaders, "perTeam": per_team,
            "topEightWinRate": win_rate(seeded[:8]), "bottomEightWinRate": win_rate(seeded[-8:]),
            "teamResults": [{"team": team, "strength": strength[team], "wins": standings[team]["wins"],
                             "points": round(point_totals[team] / 43, 2)} for team in seeded],
            "automaticTrades": len(trades), "automaticTradeRatio": round(min(ratios), 3) if ratios else None}


def development_review(client):
    client.request(client.path + "/offseason", "POST")
    rows = client.request(client.path + "/offseason/development?year=2019")
    groups = defaultdict(list)
    examples = []
    example_names = {name_key(name) for name in EXAMPLES}
    for row in rows:
        old, new = row["oldRatings"]["overall"], row["newRatings"]["overall"]
        age = row["oldAge"]
        assert row["age"] == age + 1
        if name_key(row["name"]) in example_names:
            examples.append({"name": row["name"], "oldAge": age, "oldOverall": old, "newOverall": new,
                             "minutes": round(row["regularSeconds"] / 60, 1), "retired": row["retired"],
                             "retirementChance": row["retirementChance"]})
        if row["retired"] or not row["regularSeconds"]:
            continue
        group = "age22AndUnder" if age <= 22 else "age34AndOver" if age >= 34 else "age23To33"
        groups[group].append(new - old)
    return {"examples": examples, "ageBands": {group: {"players": len(values), "averageChange": round(mean(values), 2),
                                                       "changeRange": percentiles(values)} for group, values in groups.items()}}


def trial(base, teams, catalog, review_opening):
    client = Client(base)
    controlled = client.new_save()["teamCode"]
    initial = opening_review(client, catalog, teams)
    market = market_review(client, controlled, teams) if review_opening else None
    completed = client.request(client.path + "/season/playoffs/skip", "POST")
    season = completed_review(client, completed, initial["strength"])
    season["development"] = development_review(client)
    print(f"PASS {season['scoring']} PPG, shooting {season['percentages']}, {season['overtimePeriods']} OT periods, "
          f"{season['automaticTrades']} CPU trades", flush=True)
    return initial if review_opening else None, market, season


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", nargs="?", default="http://localhost:8080")
    parser.add_argument("--trials", choices=range(1, 5), default=2, type=int)
    parser.add_argument("--output", type=Path, default=Path("data/private/balance-report.json"))
    args = parser.parse_args()
    client = Client(args.base)
    status = client.request("/api/catalog")
    if not status["ready"] or status["dataKind"] != "REAL":
        parser.error("start a disposable database with the real-player catalog")
    catalog = client.request("/api/players")
    teams = [team["code"] for team in client.request("/api/teams")]
    results = [trial(args.base, teams, catalog, index == 0) for index in range(args.trials)]
    opening, market, _ = results[0]
    report = {"opening": opening, "market": market, "seasons": [season for _, _, season in results]}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Private balance report: {args.output}")


if __name__ == "__main__":
    main()
