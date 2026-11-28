#!/usr/bin/env python3
"""Self-contained smoke test for BBGM conversion and catalog validation."""

from __future__ import annotations

import gzip
import csv
import json
from pathlib import Path
import subprocess
import sys
import tempfile

from catalog_common import TEAM_CODES, load_json, validate_catalog
from real_ratings import read_raptor, ratings_from_history


BBGM_CODES = {
    "BKN": "BKN", "GSW": "GS", "NOP": "NOL", "NYK": "NYC", "PHX": "PHO",
    "SAS": "SA",
}


def rating_row() -> dict[str, int]:
    return {
        "ovr": 60, "pot": 70, "ins": 60, "fg": 60, "tp": 60, "ft": 60,
        "pss": 60, "drb": 60, "diq": 60, "reb": 60, "spd": 60, "oiq": 60,
    }


def player(identifier: str, tid: int, draft_year: int = 2010) -> dict:
    return {
        "pid": len(identifier),
        "srID": identifier,
        "real": True,
        "name": identifier,
        "pos": "PG",
        "born": {"year": 1993},
        "hgt": 75,
        "weight": 195,
        "tid": tid,
        "draft": {"year": draft_year, "round": 1, "pick": 1},
        "ratings": [rating_row()],
        "contract": {"amount": 1000, "exp": 2020},
    }


def main() -> None:
    teams = [
        {"tid": tid, "srID": BBGM_CODES.get(code, code), "abbrev": BBGM_CODES.get(code, code)}
        for tid, code in enumerate(TEAM_CODES)
    ]
    players = [
        player(f"test-{code}-{number:02}", tid)
        for tid, code in enumerate(TEAM_CODES)
        for number in range(10)
    ]
    players.extend(
        [
            player("test-fa", -1),
            player("test-draft-2019", -2, 2019),
            player("test-draft-2020", -2, 2020),
            player("test-draft-2021", -2, 2021),
            {**player("test-generated", -1), "real": False},
        ]
    )
    draft_picks = [
        {
            "season": year,
            "round": round_number,
            "originalTid": tid,
            "tid": 1 if year == 2019 and round_number == 1 and tid == 0 else tid,
        }
        for year in (2019, 2020, 2021)
        for round_number in (1, 2)
        for tid in range(30)
    ]
    league = {
        "startingSeason": 2019,
        "gameAttributes": {"season": 2019},
        "teams": teams,
        "players": players,
        "draftPicks": draft_picks,
    }

    with tempfile.TemporaryDirectory(prefix="nba-catalog-test-") as directory:
        root = Path(directory)
        export = root / "league.json.gz"
        output = root / "catalog.json"
        with gzip.open(export, "wt", encoding="utf-8") as handle:
            json.dump(league, handle)
        subprocess.run(
            [
                sys.executable,
                str(Path(__file__).with_name("convert-bbgm-export.py")),
                str(export),
                "--output", str(output),
                "--source", "Generated converter test fixture",
                "--reuse-basis", "Project-generated fictional data",
            ],
            check=True,
            stdout=subprocess.DEVNULL,
        )
        catalog = load_json(output)
        report = validate_catalog(catalog)
        assert report["valid"], report
        assert report["players"] == 304
        assert report["entryTypes"] == {"DRAFT": 3, "FA": 1, "ROSTER": 300}
        assert report["duplicateIds"] == 0
        assert report["pickTransfers"] == 1
        assert set(report["rosterCounts"].values()) == {10}
        assert catalog["players"][0]["ratings"]["overall"] == 60
        assert catalog["pickTransfers"][0] == {
            "year": 2019,
            "round": 1,
            "originalTeam": "ATL",
            "ownerTeam": "BOS",
        }
        assert not validate_catalog(catalog, require_playable=True)["valid"]
        verify_local_evidence(root, league, players, teams)
    print("PASS: complete catalog checks, gzip exports, dated roster CSV, two-way and debut evidence, opening contracts and rating cutoff")


def verify_local_evidence(root, league, players, teams):
    sample = players[0]["srID"]
    players[0]["ratings"] = [{**rating_row(), "season": 2019}, {**rating_row(), "season": 2020, "ovr": 99}]
    players[0]["contracts"] = [{"start": 2019, "amounts": [1000.125, 1100]}]
    double_entry = "test-draft-2019"
    newcomer = "test-new-entry"
    extra = player(newcomer, 0, 2018)
    export = root / "opening.json"
    export.write_text(json.dumps(league), encoding="utf-8")
    later = root / "later.json"
    later.write_text(json.dumps({"startingSeason": 2020, "players": [extra], "teams": teams}), encoding="utf-8")
    roster = root / "dated.csv"
    with roster.open("w", newline="", encoding="utf-8-sig") as stream:
        rows = csv.writer(stream)
        rows.writerow(["openingDate", "source", "teamCode", "playerId", "status"])
        for item in players[:300]:
            rows.writerow(["2018-10-16", "Synthetic evidence", TEAM_CODES[item["tid"]], item["srID"], "STANDARD"])
        rows.writerow(["2018-10-16", "Synthetic evidence", "ATL", "test-fa", "TWO_WAY"])
    supplement = root / "supplement.json"
    supplement.write_text(json.dumps({"source": "Synthetic evidence", "players": {
        sample: {"birthDate": "1993-12-12"}, newcomer: {"nbaDebutSeasonEndYear": 2020},
        double_entry: {"nbaDebutSeasonEndYear": 2020},
    }}), encoding="utf-8")
    output, report = root / "with-evidence.json", root / "report.json"
    subprocess.run([sys.executable, str(Path(__file__).with_name("convert-bbgm-export.py")), str(export),
                    "--output", str(output), "--source", "Synthetic evidence", "--reuse-basis", "Fictional test only",
                    "--opening-rosters", str(roster), "--supplement", str(supplement), "--debut-export", f"2020={later}",
                    "--report", str(report)], check=True, stdout=subprocess.DEVNULL)
    rows = {row["id"]: row for row in load_json(output)["players"]}
    assert rows[sample]["age"] == 24 and rows[sample]["ratings"]["overall"] == 60
    assert rows[sample]["salary"] == 1_000_125
    assert rows["test-fa"]["historical"]["openingTwoWayTeam"] == "ATL"
    assert rows[double_entry]["entryType"] == "DRAFT" and rows[newcomer]["entryType"] == "DEBUT"
    assert rows[newcomer]["entryYear"] == 2020 and not load_json(report)["missingDebutProfiles"]

    stats = root / "test-stats.csv"
    stats.write_text("player_id,season,season_type,mp,raptor_box_offense,raptor_box_defense\n"
                     "test-id,2018,RS,100,8,5\ntest-id,2017,RS,800,1,2\n"
                     "test-id,2019,RS,900,99,99\ntest-id,2018,PO,500,99,99\n", encoding="utf-8")
    history = read_raptor(stats)
    _, source = ratings_from_history(history, "test-id", 24, "PG", 75, 190)
    assert sorted(history["test-id"]) == [2017, 2018] and source == "RAPTOR_RS_2018_2017"


if __name__ == "__main__":
    main()
