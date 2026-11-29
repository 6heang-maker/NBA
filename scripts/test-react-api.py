#!/usr/bin/env python3
"""Exercise the team selector, rotation editor and paginated history against a test database."""
import argparse
from pathlib import Path
import runpy


Client = runpy.run_path(str(Path(__file__).with_name("test-market.py")))["Client"]


def main(base):
    client = Client(base)
    client.request("/api/saves", "POST", {"teamCode": "INVALID"}, status=400)
    assert client.request("/api/saves") == []
    save = client.request("/api/saves", "POST", {"teamCode": "LAL"}, status=201)
    assert save["teamCode"] == "LAL"
    client.path = f"/api/saves/{save['id']}"

    def api(path, method="GET", body=None, status=200):
        return client.request(client.path + path, method, body, status)

    matchup = api("/matchup?opponent=BOS")
    rotation = [{"playerId": player["id"], "starter": player["starter"], "minutes": player["rotationMinutes"]}
                for player in matchup["homeRoster"]]
    starter = next(player for player in rotation if player["starter"])
    bench = next(player for player in rotation if not player["starter"] and player["minutes"] >= 8)
    change = 41 - starter["minutes"]
    starter["minutes"], bench["minutes"] = 41, bench["minutes"] - change
    api("/lineup", "PUT", {"opponentTeamCode": "BOS", "rotation": rotation}, status=400)
    starter["minutes"], bench["minutes"] = 40, bench["minutes"] + 1
    api("/lineup", "PUT", {"opponentTeamCode": "BOS", "rotation": rotation})

    unused = next(player for player in rotation if player["minutes"] == 0)
    tactic = {"offenseStyle": "FEATURED", "defenseStyle": "NORMAL", "paceStyle": "NORMAL"}
    api("/tactic", "PUT", {**tactic, "featuredPlayerId": unused["playerId"]}, status=400)
    for player in (starter, next(p for p in rotation if p["starter"] and p != starter)):
        api("/tactic", "PUT", {**tactic, "featuredPlayerId": player["playerId"]})
        assert api("/matchup?opponent=BOS")["homeTactic"]["featuredPlayerId"] == player["playerId"]

    practice = api("/matches", "POST", {"opponentTeamCode": "BOS"})
    assert all(player["secondsPlayed"] <= 2400 for player in practice["boxScore"] if player["starter"])
    api("/market/roster/" + str(unused["playerId"]) + "/release", "POST")
    free_agents = api("/market/free-agents")
    candidate = min((item for item in free_agents["players"] if item["player"]["id"] != unused["playerId"]),
                    key=lambda item: item["minimumSalary"])
    salary = free_agents["budget"]["capRoom"]
    assert salary >= candidate["minimumSalary"]
    contest = api(f"/market/free-agents/{candidate['player']['id']}/offer", "PUT", {"annualSalary": salary, "years": 1})
    api("/season/advance", "POST", {"action": "ONE_WEEK"})
    outcome = next(item for item in api("/market/free-agents")["results"] if item["id"] == contest["id"])
    assert outcome["winnerTeam"] == "LAL"
    retained = {player["id"]: player["rotationMinutes"] for player in api("")["roster"]}
    assert all(retained[player["playerId"]] == player["minutes"] for player in rotation if player != unused)
    assert retained[candidate["player"]["id"]] == 0

    path = "/matches/history?year=2019&team=LAL&size=1"
    first = api(path)
    second = api(path + "&page=1")
    earliest = api(path + "&sort=asc")
    assert first["total"] >= 2 and first["total"] == second["total"] == earliest["total"]
    assert first["latest"] == second["latest"] == earliest["latest"]
    assert first["items"][0]["id"] != second["items"][0]["id"]
    assert earliest["items"][0]["id"] == practice["match"]["id"]
    assert api("/matches/history?year=2019&type=PRACTICE")["total"] == 1
    assert api("/matches/" + first["items"][0]["id"])["boxScore"]
    Client(base).request(client.path + "/matches/history", status=404)
    print("PASS: selected team, featured player updates, minute limit, signing preserves rotation, match filters and pagination")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", nargs="?", default="http://127.0.0.1:8080")
    main(parser.parse_args().base)
