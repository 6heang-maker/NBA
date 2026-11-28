#!/usr/bin/env python3
"""Play every season against a running MariaDB instance, then verify the final save."""
import argparse
from collections import Counter
from hashlib import sha256
import json
from pathlib import Path
import runpy

helpers = runpy.run_path(str(Path(__file__).with_name("test-market.py")))
Client = helpers["Client"]
advance = helpers["advance"]
assert_legal_finances = helpers["assert_legal_finances"]


def get(client, suffix, method="GET", body=None, status=200):
    return client.request(client.path + suffix, method, body, status)


def season_archive(client, year):
    endpoints = ("schedule", "standings", "playoffs", "player-stats", "player-stats?type=PLAYOFF")
    parts = [get(client, f"/season/{path}{'&' if '?' in path else '?'}year={year}") for path in endpoints]
    return sha256(json.dumps(parts, sort_keys=True).encode()).hexdigest()


def play(client):
    catalog = client.request("/api/players")
    source_ids = [row["id"] for row in catalog]
    assert len(set(source_ids)) == len(catalog) and all(0 <= row["ratings"]["overall"] <= 100 for row in catalog)
    by_year = Counter(row["entryYear"] for row in catalog if row["entryType"] == "DRAFT")
    assert all(by_year[year] >= 60 for year in (2019, 2020, 2021)), by_year
    save = client.new_save()
    get(client, "/season/final-results", status=409)
    seen = set()
    champions, digests, all_game_ids = {}, {}, set()
    for year in range(2019, 2023):
        assert_legal_finances(client.market("/finances"))
        assert get(client, "/season")["seasonEndYear"] == year
        finished = get(client, "/season/playoffs/skip", "POST")
        assert finished["regularGamesCompleted"] == 645 and len(finished["playoffs"]) == 15
        assert finished["phase"] == "COMPLETE" and finished["champion"]
        games = get(client, f"/season/schedule?year={year}")
        ids = {game["id"] for game in games}
        assert len(games) == len(ids) == 645 and all(game["completed"] for game in games)
        assert not (all_game_ids & ids)
        all_game_ids.update(ids)
        wins = sum(row["wins"] for side in finished["standings"].values() for row in side)
        losses = sum(row["losses"] for side in finished["standings"].values() for row in side)
        assert wins == losses == 645
        champions[str(year)] = finished["champion"]
        digests[str(year)] = season_archive(client, year)
        average_points = sum(game["homeScore"] + game["awayScore"] for game in games) / 1290
        print(f"PASS {year - 1}–{str(year)[-2:]}: 645 games, champion {finished['champion']}, {average_points:.2f} points per team-game", flush=True)
        if year == 2022:
            continue
        get(client, "/offseason", "POST")
        lottery = get(client, "/offseason/lottery", "POST")
        assert len(lottery["prospects"]) == by_year[year]
        assert sorted(pick["number"] for pick in lottery["order"]) == list(range(1, 61))
        board = get(client, "/offseason/draft/advance", "POST", {"mode": "ALL"})
        assert len(board["results"]) == 60 and all(pick["used"] for pick in board["order"])
        assert get(client, "/offseason/draft/advance", "POST", {"mode": "ALL"}) == board
        entrants = get(client, f"/offseason/entrants?year={year}")
        assert len(entrants["undrafted"]) == by_year[year] - 60
        arrivals = [row for group in entrants.values() for row in group]
        arrivals.extend(row["player"] for row in board["results"])
        sources = {player["sourcePlayerId"] for player in arrivals}
        assert len(sources) == len(arrivals) and not (seen & sources)
        seen.update(sources)
        for _ in range(4):
            prep = get(client, "/offseason/prepare?includeUser=true", "POST")
            if prep["canStart"]:
                break
        assert prep["canStart"], [(club["teamCode"], club["issues"]) for club in prep["clubs"] if not club["ready"]]
        opened = get(client, "/offseason/start-next", "POST")
        assert opened["stage"] == "IN_SEASON" and opened["seasonEndYear"] == year + 1, opened
        assert len(get(client, f"/season/schedule?year={year + 1}")) == 645
        assert not get(client, "/season/player-stats")
        print(f"PASS {year} draft: {by_year[year]} candidates, 60 picks, {len(entrants['debut'])} debuts, next opener {opened['gameDate']}", flush=True)
    assert len(all_game_ids) == 2580
    return {"key": client.key, "path": client.path, "team": save["teamCode"], "champions": champions,
            "archives": digests, "finished": finished}


def verify(client, state):
    finished = state["finished"]
    assert get(client, "/season") == finished
    assert advance(client, "ONE_MONTH") == finished
    get(client, "/offseason", "POST", status=409)
    get(client, "/offseason/start-next", "POST", status=409)
    get(client, "/season/schedule?year=2023", status=404)
    get(client, "/offseason/draft?year=2022", status=404)
    summary = get(client, "/season/final-results")
    assert summary["wins"] + summary["losses"] == 172
    assert summary["winPercentage"] == summary["wins"] / 172
    assert summary["teamCode"] == state["team"] and summary["endDate"] == finished["gameDate"]
    assert {str(row["year"]): row["champion"] for row in summary["seasons"]} == state["champions"]
    assert summary["playoffAppearances"] == sum(row["madePlayoffs"] for row in summary["seasons"])
    assert summary["titles"] == sum(row["champion"] == state["team"] for row in summary["seasons"])
    assert all(1 <= len(row["leaders"]) <= 5 for row in summary["seasons"])
    assert [len(row["picks"]) for row in summary["drafts"]] == [60, 60, 60]
    assert 10 <= len(summary["roster"]) <= 15 and summary["trades"] and summary["signings"] and summary["retired"]
    get(client, f"/market/roster/{summary['roster'][0]['id']}/release", "POST", status=409)
    assert not client.market("/free-agents")["acceptingOffers"]
    assert not client.market("/finances")["teams"][0]["budget"]["reservedSlots"]
    for year, digest in state["archives"].items():
        assert season_archive(client, year) == digest, year
    print("PASS: 2,580 regular games, 4 champions, 3 complete drafts, final report, frozen save and past records", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", nargs="?", default="http://127.0.0.1:8080")
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--checkpoint", type=Path)
    group.add_argument("--resume", type=Path)
    arguments = parser.parse_args()
    if arguments.resume:
        state = json.loads(arguments.resume.read_text(encoding="utf-8"))
        client = Client(arguments.base, state["key"])
        client.path = state["path"]
    else:
        client = Client(arguments.base)
        state = play(client)
        if arguments.checkpoint:
            arguments.checkpoint.write_text(json.dumps(state), encoding="utf-8")
    verify(client, state)
