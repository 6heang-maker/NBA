#!/usr/bin/env python3
"""Verify the first season transition on a separate demo database."""
import argparse
import itertools
import json
import os
import runpy
from datetime import date, timedelta
from pathlib import Path

helpers = runpy.run_path(str(Path(__file__).with_name("test-market.py")))
Client = helpers["Client"]
advance = helpers["advance"]
contract = helpers["contract"]
controlled_budget = helpers["controlled_budget"]
assert_legal_finances = helpers["assert_legal_finances"]


def offseason(client, suffix="", method="GET", body=None, status=200):
    return client.request(client.path + "/offseason" + suffix, method, body, status)


def pick_exchange(client, owner):
    for other in client.request("/api/teams"):
        code = other["code"]
        if code == owner:
            continue
        view = client.market("/trade-options?partner=" + code)
        assert view["open"] and view["offseason"]
        first = [p for p in view["controlled"]["picks"] if p["draftYear"] == 2019 and p["draftRound"] == 2]
        second = [p for p in view["partner"]["picks"] if p["draftYear"] == 2019 and p["draftRound"] == 2]
        for a, b in itertools.product(first, second):
            if a["partnerValue"] < .88 * b["ownerValue"] or b["partnerValue"] < .88 * a["ownerValue"]:
                continue
            body = {"partnerTeam": code, "outgoing": {"pickIds": [a["id"]]}, "incoming": {"pickIds": [b["id"]]}}
            result = client.market("/trades", "POST", body)
            if result["trade"]:
                return b
    raise AssertionError("No valid 2019 pick swap")


def draft_stage(client, save):
    if save["seasonPhase"] != "COMPLETE":
        assert offseason(client, method="POST", status=409)["message"]
        finished = client.request(client.path + "/season/playoffs/skip", "POST")
    else:
        finished = client.request(client.path + "/season")
    assert finished["phase"] == "COMPLETE" and finished["champion"]
    assert finished["regularGamesCompleted"] == 645 and len(finished["playoffs"]) == 15
    regular = client.request(client.path + "/season/player-stats?year=2019")
    assert regular
    finance = client.market("/finances")
    expiring = next(row for row in finance["roster"] if row["remainingYears"] == 1 and row["player"]["age"] < 29)
    veteran = expiring["player"]
    renewal_path = f"/roster/{veteran['id']}/renew"
    assert "샐러리캡" in client.market(renewal_path, "POST", contract(109_140_001, 2), 409)["message"]
    client.market(renewal_path, "POST", contract(expiring["minimumRenewalSalary"], 2))
    old = next(row["player"] for row in client.market("/finances")["roster"] if row["player"]["id"] == veteran["id"])
    assert old["salary"] == veteran["salary"] and old["contractEndYear"] == 2019

    dashboard = offseason(client, method="POST")
    assert dashboard["stage"] == "PRE_DRAFT" and dashboard["active"]["championTeam"] == finished["champion"]
    assert all(team["budget"]["salaryCap"] == 109_140_000 for team in dashboard["clubs"])
    assert offseason(client, method="POST") == dashboard
    development = offseason(client, "/development?year=2019")
    assert len({item["playerId"] for item in development}) == len(development) >= 470
    assert any(item["contractExpired"] for item in development) and any(item["retired"] for item in development)
    assert all(item["age"] == 1 + item["oldAge"] for item in development)
    for item in development:
        for rating, value in item["newRatings"].items():
            assert 0 <= value <= 100
            assert abs(value - item["oldRatings"][rating]) <= (6 if rating == "overall" else 5)
    report = next(item for item in development if item["playerId"] == veteran["id"])
    assert report["extensionApplied"] and report["newContractEndYear"] == 2021
    assert report["newSalary"] == expiring["minimumRenewalSalary"]
    market = client.market("/free-agents")
    offered = market["players"][0]
    assert not market["acceptingOffers"]
    assert "드래프트" in client.market(f"/free-agents/{offered['player']['id']}/offer", "PUT",
                                       contract(offered["minimumSalary"], 1), 409)["message"]
    retired = {item["playerId"] for item in development if item["retired"]}
    assert not retired.intersection(item["player"]["id"] for item in market["players"])

    acquired = pick_exchange(client, save["teamCode"])
    draw = offseason(client, "/lottery", "POST")
    assert draw["lotteryOn"] == "2019-06-20" and len(draw["prospects"]) == 90
    assert [pick["number"] for pick in draw["order"]] == list(range(1, 61))
    rows = [row for rows in finished["standings"].values() for row in rows]
    nonplayoff = {row["teamCode"] for row in rows if row["rank"] > 8}
    assert {pick["originalTeam"] for pick in draw["order"][:14]} == nonplayoff
    assert len({pick["originalTeam"] for pick in draw["order"][:4]}) == 4
    worst_first = sorted(rows, key=lambda row: (
        row["winPercentage"], row["pointDifferential"], row["pointsFor"], -row["lotteryOrder"]))
    assert [pick["originalTeam"] for pick in draw["order"][30:]] == [row["teamCode"] for row in worst_first]
    traded = next(row for row in draw["order"] if row["id"] == acquired["id"])
    assert traded["originalTeam"] == acquired["originalTeam"] and traded["ownerTeam"] == save["teamCode"]
    assert offseason(client, "/lottery", "POST") == draw

    board = offseason(client, "/draft/advance", "POST", {"mode": "TO_USER"})
    assert board["nextPick"]["ownerTeam"] == save["teamCode"]
    prospect = board["prospects"][0]["player"]["id"]
    pick = {"pickId": board["nextPick"]["id"], "sourcePlayerId": prospect, "autoContinue": True}
    board = offseason(client, "/draft/pick", "POST", pick)
    choice = next(row for row in board["results"] if row["player"]["sourcePlayerId"] == prospect)
    assert choice["team"] == save["teamCode"] and not choice["automatic"] and choice["status"] == "UNSIGNED"
    assert choice["player"]["teamCode"] is None
    offseason(client, "/draft/pick", "POST", pick, 409)
    if board["nextPick"]:
        offseason(client, "/draft/pick", "POST", {**pick, "pickId": board["nextPick"]["id"]}, 409)
    else:
        assert board["draftEndedOn"] and len(board["results"]) == 60
    print(f"PASS: historical final, extension/expiry, growth of {len(development)} players, {len(retired)} retirements, "
          "weighted lottery, traded pick, manual selection and CPU stop", flush=True)
    return {"key": client.key, "path": client.path, "save": save, "board": board, "oldStats": regular,
            "oldStandings": finished["standings"], "oldPlayoffs": finished["playoffs"], "choice": choice}


def finish_stage(client, state):
    team = state["save"]["teamCode"]
    assert offseason(client, "/draft") == state["board"]
    assert offseason(client)["stage"] == ("MARKET" if state["board"]["draftEndedOn"] else "DRAFT")
    board = offseason(client, "/draft/advance", "POST", {"mode": "ALL"})
    assert len(board["results"]) == 60 and all(pick["used"] for pick in board["order"])
    assert len({choice["player"]["sourcePlayerId"] for choice in board["results"]}) == 60
    assert 0 < sum(choice["automatic"] for choice in board["results"]) < 60
    assert offseason(client, "/draft/advance", "POST", {"mode": "ALL"}) == board
    entrants = offseason(client, "/entrants?year=2019")
    assert len(entrants["undrafted"]) == 30 and len(entrants["debut"]) == 12
    assert len({player["id"] for group in entrants.values() for player in group}) == 42
    market_players = client.market("/free-agents")["players"]
    pool = {entry["player"]["id"] for entry in market_players}
    assert pool.issuperset(player["id"] for group in entrants.values() for player in group)
    assert pool.isdisjoint(choice["player"]["id"] for choice in board["results"])

    rookie = state["choice"]
    path = f"/rights/{rookie['id']}/sign"
    # Hold the last dollars with an FA offer, then prove the right survives a failed signing.
    for _ in range(5):
        budget = controlled_budget(client)
        if budget["openSlots"] >= 1 and budget["capRoom"] >= rookie["annualSalary"] + 3_000_000:
            break
        release = max(client.market("/finances")["roster"], key=lambda row: row["player"]["salary"])["player"]
        client.market(f"/roster/{release['id']}/release", "POST")
    agent = min(client.market("/free-agents")["players"], key=lambda item: item["minimumSalary"])
    offer_path = f"/free-agents/{agent['player']['id']}/offer"
    hold = controlled_budget(client)["capRoom"] - rookie["annualSalary"] + 1
    client.market(offer_path, "PUT", contract(hold, 1))
    assert "샐러리캡" in offseason(client, path, "POST", status=409)["message"]
    assert next(item for item in offseason(client, "/draft")["results"] if item["id"] == rookie["id"])["status"] == "UNSIGNED"
    client.market(offer_path, "DELETE")
    signed = offseason(client, path, "POST")
    assert signed["status"] == "SIGNED" and signed["player"]["teamCode"] == team
    assert signed["player"]["salary"] == rookie["annualSalary"] and signed["player"]["contractEndYear"] == 2019 + rookie["years"]
    offseason(client, path, "POST", status=409)
    if controlled_budget(client)["openSlots"] == 0:
        release = min(client.market("/finances")["roster"], key=lambda row: row["player"]["salary"])["player"]
        client.market(f"/roster/{release['id']}/release", "POST")
    win = client.market(offer_path, "PUT", contract(agent["minimumSalary"], 1))
    advance(client, "ONE_WEEK")
    resolved = next(item for item in client.market("/free-agents")["results"] if item["id"] == win["id"])
    assert resolved["resolvedOn"] == resolved["closesOn"] and resolved["winnerTeam"]
    assert sum(offer["status"] == "WON" for offer in resolved["offers"]) == 1
    assert any(trade["automatic"] and trade["offseason"] for trade in client.market("/trades"))

    for _ in range(3):
        prep = offseason(client, "/prepare?includeUser=true", "POST")
        if prep["canStart"]:
            break
    assert prep["canStart"], [(club["teamCode"], club["issues"]) for club in prep["clubs"] if not club["ready"]]
    opening = offseason(client, "/start-next", "POST")
    assert opening["stage"] == "IN_SEASON" and opening["seasonEndYear"] == 2020, opening
    assert opening["gameDate"] == "2019-10-22"
    assert_legal_finances(client.market("/finances"))
    for club in client.market("/finances")["teams"]:
        assert club["budget"]["salaryCap"] == 109_140_000
        assert all(year["capRoom"] >= 0 for year in club["future"])
    season = client.request(client.path + "/season")
    assert season["regularGamesCompleted"] == 0 and not season["playoffs"]
    assert season["tradeDeadline"] == "2020-02-06"
    assert not client.request(client.path + "/season/player-stats?year=2020")
    new_schedule = client.request(client.path + "/season/schedule")
    assert len(new_schedule) == 645 and all(not game["completed"] for game in new_schedule)
    assert min(game["gameDate"] for game in new_schedule) == "2019-10-22"
    assert len(client.request(client.path + "/season/schedule?year=2019")) == 645
    assert client.request(client.path + "/season/standings?year=2019") == state["oldStandings"]
    assert client.request(client.path + "/season/playoffs?year=2019") == state["oldPlayoffs"]
    assert client.request(client.path + "/season/player-stats?year=2019") == state["oldStats"]
    first = season["nextTeamGame"]["id"]
    result = client.request(client.path + f"/season/games/{first}/simulate", "POST")
    assert result["regularGamesCompleted"] == 1
    assert client.request(client.path + f"/season/games/{first}/simulate", "POST") == result
    assert client.request(client.path + "/season/player-stats?year=2020")
    assert offseason(client, "/draft?year=2019")["draftEndedOn"] == board["draftEndedOn"]
    offseason(client, "/start-next", "POST", status=409)
    print("PASS: all 60 picks, 42 entries, cap-aware rookie signing, dated summer market, 30 ready rosters, "
          "opening day and 645 new games, saved 2018–19 statistics and first 2019–20 result", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", nargs="?", default="http://127.0.0.1:8080")
    parser.add_argument("--draft-checkpoint", type=Path)
    parser.add_argument("--resume", type=Path)
    args = parser.parse_args()
    if args.resume:
        state = json.loads(args.resume.read_text())
        client = Client(args.base, state["key"])
        client.path = state["path"]
        finish_stage(client, state)
        return
    existing_key = os.environ.get("NBA_TEST_EXISTING_KEY")
    client = Client(args.base, existing_key)
    if existing_key:
        saved = client.request("/api/saves")
        assert len(saved) == 1
        save = saved[0]
        client.path = "/api/saves/" + save["id"]
    else:
        save = client.new_save()
    state = draft_stage(client, save)
    if args.draft_checkpoint:
        args.draft_checkpoint.write_text(json.dumps(state), encoding="utf-8")
    else:
        finish_stage(client, state)


if __name__ == "__main__":
    main()
