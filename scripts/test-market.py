#!/usr/bin/env python3
"""Exercise the front-office API against a disposable MariaDB with the demo catalog."""
import itertools
import json
import secrets
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen


class Client:
    def __init__(self, base, key=None):
        self.base = base
        self.key = key or secrets.token_hex(32)
        self.path = None

    def request(self, path, method="GET", body=None, status=200):
        expected = (status,) if isinstance(status, int) else status
        headers = {"X-Save-Key": self.key}
        data = None
        if body is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(body).encode()
        try:
            with urlopen(Request(self.base + path, headers=headers, method=method, data=data), timeout=180) as response:
                assert response.status in expected, (path, response.status, expected)
                return json.load(response)
        except HTTPError as error:
            message = error.read().decode()
            assert error.code in expected, (path, error.code, expected, message)
            return json.loads(message)

    def new_save(self):
        save = self.request("/api/saves", "POST", status=201)
        self.path = "/api/saves/" + save["id"]
        return save

    def market(self, path, method="GET", body=None, status=200):
        return self.request(self.path + "/market" + path, method, body, status)


def selection(players=(), picks=()):
    return {"playerIds": [p["player"]["id"] for p in players], "pickIds": [p["id"] for p in picks]}


def package(partner, outgoing=None, incoming=None):
    return {"partnerTeam": partner, "outgoing": outgoing or selection(), "incoming": incoming or selection()}


def trade_is_balanced(first, second, outgoing, incoming):
    first_players, first_picks = outgoing
    second_players, second_picks = incoming
    salary_change = sum(p["player"]["salary"] for p in second_players) - sum(p["player"]["salary"] for p in first_players)
    count_change = len(second_players) - len(first_players)
    first_budget, second_budget = first["budget"], second["budget"]
    if not -second_budget["capRoom"] <= salary_change <= first_budget["capRoom"]:
        return False
    if (first_budget["rosterSize"] + count_change < 10 or count_change > first_budget["openSlots"]
            or second_budget["rosterSize"] - count_change < 10 or -count_change > second_budget["openSlots"]):
        return False
    sent = [*first_players, *first_picks]
    received = [*second_players, *second_picks]
    return (sum(asset["partnerValue"] for asset in received) >= .88 * sum(asset["ownerValue"] for asset in sent)
            and sum(asset["partnerValue"] for asset in sent) >= .88 * sum(asset["ownerValue"] for asset in received))


def find_swap(client, partners, mixed=False):
    for opponent in partners:
        options = client.market("/trade-options?partner=" + opponent)
        first, second = options["controlled"], options["partner"]
        first_players = [p for p in first["players"] if p["player"]["starter"]] if not mixed else first["players"]
        pick_pairs = list(itertools.product([p for p in first["picks"] if p["draftRound"] == 2],
                                           [p for p in second["picks"] if p["draftRound"] == 2])) if mixed else [(None, None)]
        for out, incoming in itertools.product(first_players, second["players"]):
            for first_pick, second_pick in pick_pairs:
                out_picks, in_picks = ([first_pick], [second_pick]) if mixed else ([], [])
                if trade_is_balanced(first, second, ([out], out_picks), ([incoming], in_picks)):
                    body = package(opponent, selection([out], out_picks), selection([incoming], in_picks))
                    return body, out["player"], incoming["player"]
    raise AssertionError("No eligible player swap found")


def assert_legal_finances(finances):
    assert len(finances["teams"]) == 30
    for team in finances["teams"]:
        budget = team["budget"]
        assert 10 <= budget["rosterSize"] <= 15 and budget["openSlots"] >= 0, team
        assert budget["capRoom"] == budget["salaryCap"] - budget["payroll"] - budget["reservedSalary"] >= 0, team


def manual_trades(client, save, partners):
    team = save["teamCode"]
    options = [client.market("/trade-options?partner=" + code) for code in partners]
    assert all(option["tradeDeadline"] == "2019-02-07" and option["open"] for option in options)
    base = options[0]
    first, second = base["controlled"], base["partner"]
    first_pick = first["picks"][0]
    second_pick = second["picks"][0]
    cheapest_pick = min(second["picks"], key=lambda p: p["partnerValue"])
    expensive = max(first["players"], key=lambda p: p["ownerValue"])

    def reject(body, issue):
        preview = client.market("/trades/preview", "POST", body)
        assert not preview["acceptable"] and issue in {item["code"] for item in preview["issues"]}, preview
        result = client.market("/trades", "POST", body)
        assert result["trade"] is None and result["preview"] == preview

    reject(package(team, selection(picks=[first_pick]), selection(picks=[second_pick])), "INVALID_PARTNER")
    reject(package(partners[0], selection(picks=[first_pick, first_pick]), selection(picks=[second_pick])),
           "DUPLICATE_ASSET")
    reject(package(partners[0], selection(picks=[second_pick]), selection(picks=[first_pick])), "PICK_OWNERSHIP")
    reject(package(partners[0], selection(second["players"][:1]), selection(first["players"][:1])), "PLAYER_OWNERSHIP")
    reject(package(partners[0], selection([expensive]), selection(picks=[cheapest_pick])), "ROSTER_MAXIMUM")
    reject(package(partners[0], selection(first["players"][:6]), selection(picks=[cheapest_pick])), "ROSTER_MINIMUM")
    best_firsts = sorted((p for p in first["picks"] if p["draftRound"] == 1), key=lambda p: -p["ownerValue"])
    reject(package(partners[0], selection(picks=best_firsts), selection(picks=[cheapest_pick])), "INSUFFICIENT_VALUE")
    for option in options:
        a, b = option["controlled"], option["partner"]
        pairs = itertools.product(a["players"], b["players"])
        cap_pair = next(((out, incoming) for out, incoming in pairs
                         if (incoming["player"]["salary"] - out["player"]["salary"] > a["budget"]["capRoom"]
                             or out["player"]["salary"] - incoming["player"]["salary"] > b["budget"]["capRoom"])), None)
        if cap_pair:
            reject(package(b["teamCode"], selection(cap_pair[:1]), selection(cap_pair[1:])), "HARD_CAP")
            break
    else:
        raise AssertionError("No over-cap trade fixture")
    assert client.market("/trades") == []
    assert client.market("/trade-options?partner=" + partners[0]) == base

    body, left, right = find_swap(client, partners)
    partner = body["partnerTeam"]
    client.request(client.path + "/tactic", "PUT", {
        "offenseStyle": "FEATURED", "defenseStyle": "PRESS", "paceStyle": "SLOW", "featuredPlayerId": left["id"]
    })
    assert client.market("/trades/preview", "POST", body)["acceptable"]
    result = client.market("/trades", "POST", body)
    assert result["trade"] and not result["trade"]["automatic"], result
    assert client.market("/trades", "POST", body)["trade"] is None
    matchup = client.request(client.path + "/matchup?opponent=" + partner)
    for key, promoted, removed in (("homeRoster", right, left), ("awayRoster", left, right)):
        roster = matchup[key]
        player = next(p for p in roster if p["id"] == promoted["id"])
        assert all(p["id"] != removed["id"] for p in roster)
        assert player["salary"] == promoted["salary"] and player["contractEndYear"] == promoted["contractEndYear"]
        assert player["originalSalary"] == promoted["originalSalary"]
        assert sum(p["starter"] for p in roster) == 5
        assert sum(p["rotationMinutes"] for p in roster) == 240
    assert matchup["homeTactic"] == {"offenseStyle": "BALANCED", "defenseStyle": "PRESS", "paceStyle": "SLOW",
                                    "featuredPlayerId": None}
    match = client.request(client.path + "/matches", "POST", {"opponentTeamCode": partner})
    assert any(s["playerId"] == right["id"] and s["teamCode"] == team for s in match["boxScore"])
    assert any(s["playerId"] == left["id"] and s["teamCode"] == partner for s in match["boxScore"])

    body, _, _ = find_swap(client, partners, mixed=True)
    assert client.market("/trades/preview", "POST", body)["acceptable"]
    mixed = client.market("/trades", "POST", body)["trade"]
    assert {asset["assetKind"] for asset in mixed["assets"]} == {"PLAYER", "PICK"}

    for opponent in partners:
        current = client.market("/trade-options?partner=" + opponent)
        first, second = current["controlled"], current["partner"]
        match = next(((a, b) for a, b in itertools.product(first["picks"], second["picks"])
                      if trade_is_balanced(first, second, ([], [a]), ([], [b]))), None)
        if match:
            a, b = match
            trade = client.market("/trades", "POST", package(opponent, selection(picks=[a]), selection(picks=[b])))
            assert trade["trade"] and [x["assetKind"] for x in trade["trade"]["assets"]] == ["PICK", "PICK"]
            current = client.market("/trade-options?partner=" + opponent)
            acquired = next(p for p in current["controlled"]["picks"] if p["id"] == b["id"])
            assert acquired["ownerTeam"] == team and acquired["originalTeam"] == b["originalTeam"]
            assert acquired["draftYear"] == b["draftYear"] and acquired["draftRound"] == b["draftRound"]
            break
    else:
        raise AssertionError("No eligible pick swap found")

    other = Client(client.base)
    other.new_save()
    other.request(client.path + "/market/trades", status=404)
    other.request(client.path + "/market/trades", "POST", body, status=404)
    assert other.market("/trades") == []
    assert len(client.market("/trades")) == 3
    assert_legal_finances(client.market("/finances"))
    print("PASS: player, mixed, and pick trades; ownership, value, hard cap, roster bounds, lineup/featured repair, game, save isolation", flush=True)


def advance(client, action):
    return client.request(client.path + "/season/advance", "POST", {"action": action})


def controlled_budget(client):
    finance = client.market("/finances")
    return next(club["budget"] for club in finance["teams"] if club["teamCode"] == finance["controlledTeam"])


def contract(salary, years=4):
    return {"annualSalary": salary, "years": years}


def offer(client, player_id, terms, status=200):
    return client.market(f"/free-agents/{player_id}/offer", "PUT", terms, status)


def expand_user_roster(client, partners):
    """Make one AI opening by exchanging one player for two plus balancing picks if needed."""
    for opponent in partners:
        options = client.market("/trade-options?partner=" + opponent)
        first, second = options["controlled"], options["partner"]
        if second["budget"]["capRoom"] < 6_000_000:
            continue
        small_picks = [p for p in first["picks"] if p["draftRound"] == 2]
        for out, pair in itertools.product(first["players"], itertools.combinations(second["players"], 2)):
            new_room = second["budget"]["capRoom"] + sum(p["player"]["salary"] for p in pair) - out["player"]["salary"]
            if new_room < 5_000_000:
                continue
            for outgoing in [[], *([p] for p in small_picks)]:
                if trade_is_balanced(first, second, ([out], outgoing), (pair, [])):
                    body = package(opponent, selection([out], outgoing), selection(pair))
                    assert client.market("/trades", "POST", body)["trade"] is not None
                    return opponent
    raise AssertionError("No balanced trade to open an AI roster spot")


def free_agency(client, save, partners):
    team = save["teamCode"]
    original_pool = client.market("/free-agents")["players"]
    assert len(original_pool) == 20
    cheapest = min(original_pool, key=lambda p: p["minimumSalary"])
    cheapest_id = cheapest["player"]["id"]
    offer(client, cheapest_id, contract(cheapest["minimumSalary"]), status=409)
    assert client.market("/free-agents")["budget"]["reservedSlots"] == 0
    roster = client.market("/finances")["roster"]
    released = sorted(roster, key=lambda c: -c["player"]["salary"])[:3]
    for item in released:
        player = item["player"]
        assert client.market(f"/roster/{player['id']}/release", "POST")["annualSalary"] == player["salary"]
    first_released_id = released[0]["player"]["id"]
    fa = client.market("/free-agents")
    entry = next(p for p in fa["players"] if p["player"]["id"] == first_released_id)
    assert entry["player"]["originalSalary"] == released[0]["player"]["originalSalary"] > 0
    assert entry["player"]["teamCode"] is None and entry["player"]["salary"] == entry["player"]["contractEndYear"] == 0
    assert len(fa["players"]) == 23 and fa["budget"]["rosterSize"] == 12
    assert all(p["player"]["position"] == "PG" for p in client.market("/free-agents?position=PG&sort=SALARY")["players"])

    # A canceled uncontested bid releases its reservation and leaves the athlete on the market.
    offer(client, cheapest_id, contract(cheapest["minimumSalary"] - 1), status=400)
    offer(client, cheapest_id, contract(cheapest["minimumSalary"] + .5), status=400)
    offer(client, cheapest_id, contract(cheapest["minimumSalary"], 5), status=400)
    empty = offer(client, cheapest_id, contract(cheapest["minimumSalary"]))
    assert controlled_budget(client)["reservedSlots"] == 1
    cancel = client.market(f"/free-agents/{cheapest_id}/offer", "DELETE")
    assert cancel["offers"][0]["status"] == "CANCELLED"
    assert controlled_budget(client)["reservedSlots"] == 0
    advance(client, "ONE_WEEK")
    after_cancel = client.market("/free-agents")
    expired = next(r for r in after_cancel["results"] if r["id"] == empty["id"])
    assert expired["resolvedOn"] == expired["closesOn"] and expired["winnerTeam"] is None
    assert any(p["player"]["id"] == cheapest_id for p in after_cancel["players"])

    expiring = next(c for c in client.market("/finances")["roster"] if c["remainingYears"] == 1)
    player_id = expiring["player"]["id"]
    renew_path = f"/roster/{player_id}/renew"
    client.market(renew_path, "POST", contract(110_000_000, 2), 409)
    assert next(c for c in client.market("/finances")["roster"] if c["player"]["id"] == player_id) == expiring
    renewal = client.market(renew_path, "POST", contract(expiring["minimumRenewalSalary"], 2))
    assert renewal["kind"] == "RENEWAL" and renewal["contractEndYear"] == 2021
    reserved_extension = next(c for c in client.market("/finances")["roster"] if c["player"]["id"] == player_id)
    assert reserved_extension["player"]["salary"] == expiring["player"]["salary"]
    assert reserved_extension["player"]["contractEndYear"] == 2019
    assert reserved_extension["player"]["extension"] == {
        "annualSalary": expiring["minimumRenewalSalary"], "startYear": 2020, "endYear": 2021
    }

    computer = expand_user_roster(client, partners)
    board = client.market("/free-agents")
    assert board["budget"]["rosterSize"] == 13 and board["budget"]["openSlots"] == 2
    primary, secondary, tertiary = board["players"][:3]
    primary_id = primary["player"]["id"]
    primary_terms = contract(primary["minimumSalary"] + 1_400_000)
    first_window = offer(client, primary_id, primary_terms)
    assert first_window["closesOn"] == (date.fromisoformat(board["gameDate"]) + timedelta(days=3)).isoformat()
    before_rejected = controlled_budget(client)
    rejected = offer(client, secondary["player"]["id"], contract(before_rejected["capRoom"] + 1), status=409)
    assert "샐러리캡" in rejected["message"]
    assert controlled_budget(client) == before_rejected

    competing = [secondary, tertiary]
    with ThreadPoolExecutor(max_workers=2) as threads:
        replies = list(threads.map(lambda p: offer(client, p["player"]["id"],
            contract(p["minimumSalary"] + 1_400_000), status=(200, 409)), competing))
    accepted = [result for result in replies if "id" in result]
    rejected = [result for result in replies if "message" in result]
    assert len(accepted) == len(rejected) == 1 and "15명" in rejected[0]["message"], replies
    other_window = accepted[0]
    assert other_window["closesOn"] == first_window["closesOn"]
    reserved = controlled_budget(client)
    assert reserved["reservedSlots"] == 2 and reserved["rosterSize"] == 13 and reserved["openSlots"] == 0
    own_trade = client.market("/trade-options?partner=" + computer)
    one = own_trade["controlled"]["players"][:1]
    two = own_trade["partner"]["players"][:2]
    preview = client.market("/trades/preview", "POST", package(computer, selection(one), selection(two)))
    assert preview["first"]["projected"]["rosterSize"] == 14
    assert {"code": "ROSTER_MAXIMUM", "teamCode": team} in [
        {"code": issue["code"], "teamCode": issue["teamCode"]} for issue in preview["issues"]]

    higher = contract(primary_terms["annualSalary"] + 100_000)
    edited = offer(client, primary_id, higher)
    assert edited["id"] == first_window["id"] and edited["closesOn"] == first_window["closesOn"]
    assert controlled_budget(client)["reservedSalary"] == reserved["reservedSalary"] + 100_000
    advance(client, "ONE_DAY")
    advance(client, "ONE_DAY")
    live = client.market("/free-agents")
    windows = [p["contest"] for p in live["players"] if p["contest"] and p["contest"]["id"] in
               (first_window["id"], other_window["id"])]
    assert len(windows) == 2 and any(
        bid["teamCode"] == computer for window in windows for bid in window["offers"]), windows
    advance(client, "ONE_WEEK")
    finished = client.market("/free-agents")
    assert finished["budget"]["reservedSlots"] == 0 and finished["budget"]["rosterSize"] == 15
    results = [result for result in finished["results"] if result["id"] in (first_window["id"], other_window["id"])]
    assert len(results) == 2 and all(result["winnerTeam"] == team and result["resolvedOn"] == result["closesOn"]
                                     for result in results), results
    for result in results:
        won = [bid for bid in result["offers"] if bid["status"] == "WON"]
        assert len(won) == 1 and won[0]["score"] == max(bid["score"] for bid in result["offers"])
        assert all(bid["status"] in ("WON", "LOST") for bid in result["offers"])
    signed = [a for a in client.market("/contracts") if a["kind"] == "SIGNING" and a["teamCode"] == team]
    assert len(signed) == 2 and {a["gameDate"] for a in signed} == {first_window["closesOn"]}
    assert all(a["contractEndYear"] == 2022 for a in signed)
    assert any(a["kind"] == "SIGNING" and a["teamCode"] == computer for a in client.market("/contracts"))
    assert not {a["playerId"] for a in signed}.intersection(p["player"]["id"] for p in finished["players"])

    # Purchase an athlete with a pick alone once a seat opens.
    contract_roster = client.market("/finances")["roster"]
    waived = min(contract_roster, key=lambda item: item["player"]["salary"])
    client.market(f"/roster/{waived['player']['id']}/release", "POST")
    for partner in partners:
        choices = client.market("/trade-options?partner=" + partner)
        first, second = choices["controlled"], choices["partner"]
        assets = itertools.product(first["picks"], second["players"])
        purchase = next(((pick, player) for pick, player in assets
                         if trade_is_balanced(first, second, ([], [pick]), ([player], []))), None)
        if purchase:
            pick, athlete = purchase
            result = client.market("/trades", "POST", package(partner, selection(picks=[pick]), selection([athlete])))
            assert result["trade"] and {item["assetKind"] for item in result["trade"]["assets"]} == {"PICK", "PLAYER"}
            break
    else:
        raise AssertionError("No eligible player-for-pick deal")

    for entry in client.market("/finances")["roster"][:5]:
        client.market(f"/roster/{entry['player']['id']}/release", "POST")
    limit = client.market("/finances")["roster"]
    assert len(limit) == 10
    client.market(f"/roster/{limit[0]['player']['id']}/release", "POST", status=409)
    assert client.market("/finances")["roster"] == limit
    assert_legal_finances(client.market("/finances"))
    print("PASS: releases, renewal, visible AI offers, edits/cancellation, two concurrent slots/settled signings, "
          "reservation-aware trade, exact date settlement and failed request rollback", flush=True)


def season_trades(client, save, partners):
    controlled = save["teamCode"]
    opponent = partners[0]
    initial = client.market("/trade-options?partner=" + opponent)["controlled"]
    initial_players = {p["player"]["id"] for p in initial["players"]}
    initial_picks = {p["id"] for p in initial["picks"]}
    end = advance(client, "TRADE_DEADLINE")
    assert end["gameDate"] == "2019-02-07"
    options = client.market("/trade-options?partner=" + opponent)
    assert options["open"]
    assert {p["player"]["id"] for p in options["controlled"]["players"]} == initial_players
    assert {p["id"] for p in options["controlled"]["picks"]} == initial_picks
    through_deadline = [record for record in client.market("/trades") if record["automatic"]]
    assert through_deadline, "No computer clubs traded in a full trade window"

    body, _, _ = find_swap(client, partners, mixed=True)
    assert client.market("/trades", "POST", body)["trade"] is not None
    assert advance(client, "ONE_DAY")["gameDate"] == "2019-02-08"
    denied = client.market("/trades", "POST", body)
    assert denied["trade"] is None and "TRADE_WINDOW" in {issue["code"] for issue in denied["preview"]["issues"]}

    end = advance(client, "REGULAR_SEASON_END")
    assert end["regularGamesCompleted"] == 645
    assert end["phase"] == "PLAYOFFS"
    restored = client.request(client.path + "/season")
    assert restored == end
    regular = end["standings"]["EAST"] + end["standings"]["WEST"]
    assert sum(team["wins"] for team in regular) == sum(team["losses"] for team in regular) == 645
    auto = [record for record in client.market("/trades") if record["automatic"]]
    assert auto == through_deadline
    assert 1 <= len(auto) <= 12
    assert len({record["gameDate"] for record in auto}) == len(auto)
    assert len({frozenset((r["firstTeam"], r["secondTeam"])) for r in auto}) == len(auto)
    counts = Counter(team for record in auto for team in (record["firstTeam"], record["secondTeam"]))
    assert max(counts.values()) <= 2 and controlled not in counts
    assert any(asset["assetKind"] == "PLAYER" for record in auto for asset in record["assets"])
    club_dates = {}
    ratios = []
    for record in reversed(auto):
        assert record["gameDate"] <= "2019-02-07"
        for side, team in (("first", record["firstTeam"]), ("second", record["secondTeam"])):
            sent = [a for a in record["assets"] if a["fromTeam"] == team]
            assert 1 <= len(sent) <= 4
            assert max(Counter(a["assetKind"] for a in sent).values()) <= 2
            ratio = record[f"{side}ReceivedValue"] / record[f"{side}SentValue"]
            assert ratio >= .92, record
            ratios.append(ratio)
            day = date.fromisoformat(record["gameDate"])
            if team in club_dates:
                assert (day - club_dates[team]).days >= 10
            club_dates[team] = day
    assert_legal_finances(client.market("/finances"))
    print(f"PASS: 645 games, automatic deals {len(auto)}, participating clubs {len(counts)}, "
          f"return ratios {min(ratios):.3f}–{max(ratios):.3f}, deadline and all 30 budgets", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base_url", nargs="?", default="http://127.0.0.1:8080")
    parser.add_argument("--season", action="store_true")
    parser.add_argument("--free-agency", action="store_true")
    parser.add_argument("--save-checkpoint", type=Path)
    parser.add_argument("--verify-checkpoint", type=Path)
    args = parser.parse_args()
    if args.verify_checkpoint:
        state = json.loads(args.verify_checkpoint.read_text())
        client = Client(args.base_url, state["key"])
        client.path = state["path"]
        assert checkpoint(client) == state, "Market state changed across the server restart"
        print("PASS: market, contest results, contracts, and ownership restored after restart")
        return
    client = Client(args.base_url)
    save = client.new_save()
    teams = client.request("/api/teams")
    partners = [team["code"] for team in teams if team["code"] != save["teamCode"]]
    manual_trades(client, save, partners)
    if args.season:
        season_trades(client, save, partners)
    if args.free_agency:
        save = client.new_save()
        partners = [team["code"] for team in teams if team["code"] != save["teamCode"]]
        free_agency(client, save, partners)
    if args.save_checkpoint:
        args.save_checkpoint.write_text(json.dumps(checkpoint(client)), encoding="utf-8")


def checkpoint(client):
    return {"key": client.key, "path": client.path, "tradeHistory": client.market("/trades"),
            "contractHistory": client.market("/contracts"), "freeAgency": client.market("/free-agents"),
            "finances": client.market("/finances")}


if __name__ == "__main__":
    main()
