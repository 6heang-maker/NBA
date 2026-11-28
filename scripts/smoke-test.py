#!/usr/bin/env python3
"""Exercise the REST API of an instance running the fictional demo catalog."""
import json
import secrets
import sys
from urllib.error import HTTPError
from urllib.request import Request, urlopen

base_url = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8080"
owner, visitor = secrets.token_hex(32), secrets.token_hex(32)


def request(path, code=200, method="GET", key=None, body=None):
    headers = {"X-Save-Key": key} if key else {}
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    try:
        with urlopen(Request(base_url + path, headers=headers, method=method, data=data), timeout=180) as response:
            assert response.status == code, (path, response.status, code)
            return response.read()
    except HTTPError as error:
        assert error.code == code, (path, error.code, code, error.read())


def get_json(*args, **kwargs):
    return json.loads(request(*args, **kwargs))


assert b"NBA GM" in request("/")
teams = get_json("/api/teams")
assert len(teams) == 30
assert len({team["code"] for team in teams}) == 30
assert sum(team["conference"] == "EAST" for team in teams) == 15
assert sum(team["conference"] == "WEST" for team in teams) == 15
assert get_json("/api/catalog")["ready"]
assert len(get_json("/api/players")) == 776
atl = get_json("/api/players?team=ATL&position=PG")
assert len(atl) == 3 and all(p["teamCode"] == "ATL" and p["position"] == "PG" for p in atl)
assert get_json("/api/players/fictional-ATL-01")["name"].startswith("가상 ")
request("/api/players/missing", 404)
request("/api/saves", 401)

first = get_json("/api/saves", 201, "POST", owner)
second = get_json("/api/saves", 201, "POST", owner)
assert first["id"] != second["id"]
assert first["teamCode"] in {team["code"] for team in teams}
assert first["gameDate"] == "2018-10-16" and first["seasonEndYear"] == 2019
assert {save["id"] for save in get_json("/api/saves", key=owner)} == {first["id"], second["id"]}
assert get_json("/api/saves", key=visitor) == []
for save in (first, second):
    path = "/api/saves/" + save["id"]
    game = get_json(path, key=owner)
    assert game["save"] == save
    assert len(game["roster"]) == 15
    assert all(p["teamCode"] == save["teamCode"] for p in game["roster"])
    assert len({p["ratings"]["overall"] for p in game["roster"]}) > 5
    assert sum(p["starter"] for p in game["roster"]) == 5
    assert sum(p["rotationMinutes"] for p in game["roster"]) == 240
    assert game["payroll"] == sum(p["salary"] for p in game["roster"]) <= game["salaryCap"] == 101_869_000
    request(path, 404, key=visitor)
assert get_json("/api/players/fictional-ATL-01")["name"].startswith("가상 ")

save_id = first["id"]
opponent = next(team["code"] for team in teams if team["code"] != first["teamCode"])
matchup = get_json(f"/api/saves/{save_id}/matchup?opponent={opponent}", key=owner)
assert matchup["homeTeamCode"] == first["teamCode"] and matchup["awayTeamCode"] == opponent
assert len(matchup["homeRoster"]) == len(matchup["awayRoster"]) == 15
rotation = [{"playerId": p["id"], "starter": p["starter"], "minutes": p["rotationMinutes"]}
            for p in matchup["homeRoster"]]
updated = get_json(f"/api/saves/{save_id}/lineup", method="PUT", key=owner,
                   body={"opponentTeamCode": opponent, "rotation": rotation})
assert sum(p["rotationMinutes"] for p in updated["homeRoster"]) == 240
featured = max(matchup["homeRoster"], key=lambda p: p["ratings"]["overall"])["id"]
tactic = get_json(f"/api/saves/{save_id}/tactic", method="PUT", key=owner, body={
    "offenseStyle": "FEATURED", "defenseStyle": "PRESS", "paceStyle": "FAST",
    "featuredPlayerId": featured,
})
assert tactic["offenseStyle"] == "FEATURED" and tactic["featuredPlayerId"] == featured

body = {"opponentTeamCode": opponent}
match = get_json(f"/api/saves/{save_id}/matches", method="POST", key=owner, body=body)
summary = match["match"]
assert summary["homeScore"] != summary["awayScore"]
assert sum(match["homePeriodScores"]) == summary["homeScore"]
assert sum(match["awayPeriodScores"]) == summary["awayScore"]
assert len(match["homePeriodScores"]) == 4 + summary["overtimeCount"]
home_stats = [stat for stat in match["boxScore"] if stat["teamCode"] == summary["homeTeamCode"]]
away_stats = [stat for stat in match["boxScore"] if stat["teamCode"] == summary["awayTeamCode"]]
expected_seconds = 14_400 + summary["overtimeCount"] * 1_500
assert len(home_stats) == len(away_stats) == 15
assert sum(stat["secondsPlayed"] for stat in home_stats) == expected_seconds
assert sum(stat["secondsPlayed"] for stat in away_stats) == expected_seconds
assert sum(stat["points"] for stat in home_stats) == summary["homeScore"]
assert sum(stat["points"] for stat in away_stats) == summary["awayScore"]
assert all(stat["points"] == (stat["fieldGoalsMade"] - stat["threePointersMade"]) * 2
           + stat["threePointersMade"] * 3 + stat["freeThrowsMade"] for stat in match["boxScore"])

duplicate = get_json(f"/api/saves/{save_id}/matches", method="POST", key=owner, body=body)
assert duplicate["match"]["id"] == summary["id"]
assert len(get_json(f"/api/saves/{save_id}/matches", key=owner)) == 1
request(f"/api/saves/{save_id}/matches", 404, key=visitor)

schedule = get_json(f"/api/saves/{save_id}/season/schedule", key=owner)
assert len(schedule) == 645
team_dates = set()
home_counts = {team["code"]: 0 for team in teams}
game_counts = {team["code"]: 0 for team in teams}
for game in schedule:
    assert game["matchType"] == "REGULAR_SEASON"
    for code in (game["homeTeamCode"], game["awayTeamCode"]):
        assert (game["gameDate"], code) not in team_dates
        team_dates.add((game["gameDate"], code))
        game_counts[code] += 1
    home_counts[game["homeTeamCode"]] += 1
assert set(game_counts.values()) == {43}
assert set(home_counts.values()) == {21, 22}
dashboard = get_json(f"/api/saves/{save_id}/season", key=owner)
assert dashboard["regularGamesTotal"] == 645 and dashboard["phase"] == "REGULAR_SEASON"
initial_order = [[row["teamCode"] for row in dashboard["standings"][conference]] for conference in ("EAST", "WEST")]
refreshed_order = [[row["teamCode"] for row in get_json(f"/api/saves/{save_id}/season", key=owner)["standings"][conference]]
                   for conference in ("EAST", "WEST")]
assert refreshed_order == initial_order

dashboard = get_json(f"/api/saves/{save_id}/season/advance", method="POST", key=owner,
                     body={"action": "REGULAR_SEASON_END"})
assert dashboard["regularGamesCompleted"] == 645 and dashboard["phase"] == "PLAYOFFS"
standings = dashboard["standings"]
assert len(standings["EAST"]) == len(standings["WEST"]) == 15
all_standings = standings["EAST"] + standings["WEST"]
assert all(row["wins"] + row["losses"] == 43 for row in all_standings)
assert sum(row["wins"] for row in all_standings) == sum(row["losses"] for row in all_standings) == 645
assert len(dashboard["playoffs"]) == 8
regular_stats = get_json(f"/api/saves/{save_id}/season/player-stats?type=REGULAR_SEASON&sort=POINTS", key=owner)
assert regular_stats and regular_stats[0]["rank"] == 1
assert all(0 <= p["fieldGoalPercentage"] <= 1 for p in regular_stats)

complete = get_json(f"/api/saves/{save_id}/season/playoffs/skip", method="POST", key=owner)
assert complete["phase"] == "COMPLETE" and complete["champion"]
assert len(complete["playoffs"]) == 15
round_counts = {}
first_round_teams = set()
for series in complete["playoffs"]:
    round_counts[series["round"]] = round_counts.get(series["round"], 0) + 1
    assert series["complete"] and series["winnerTeam"]
    winner_wins = series["higherSeedWins"] if series["winnerTeam"] == series["higherSeedTeam"] else series["lowerSeedWins"]
    assert winner_wins == series["winsRequired"]
    if series["round"] == "FIRST_ROUND":
        first_round_teams.update((series["higherSeedTeam"], series["lowerSeedTeam"]))
assert round_counts == {"FIRST_ROUND": 8, "SECOND_ROUND": 4, "CONFERENCE_FINAL": 2, "NBA_FINAL": 1}
assert len(first_round_teams) == 16
playoff_stats = get_json(f"/api/saves/{save_id}/season/player-stats?type=PLAYOFF&sort=POINTS", key=owner)
assert playoff_stats
match_types = {}
for item in get_json(f"/api/saves/{save_id}/matches", key=owner):
    match_types[item["matchType"]] = match_types.get(item["matchType"], 0) + 1
assert match_types["PRACTICE"] == 1 and match_types["REGULAR_SEASON"] == 645 and match_types["PLAYOFF"] >= 30
restored = get_json(f"/api/saves/{save_id}/season", key=owner)
assert restored["phase"] == "COMPLETE" and restored["champion"] == complete["champion"]
print("PASS: stages 1-3, 645-game season, standings/stats, playoffs, persistence and idempotency")
