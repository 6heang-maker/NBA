#!/usr/bin/env python3
"""Validate and summarize an NBA_CATALOG_FILE without starting the server."""

import argparse
import json
import sys

from catalog_common import load_json, validate_catalog


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("catalog", help="NBA_CATALOG_FILE JSON or JSON.gz")
    parser.add_argument("--require-playable", action="store_true", help="require the three full draft pools")
    parser.add_argument("--report", help="write the JSON report to this path")
    args = parser.parse_args()

    report = validate_catalog(load_json(args.catalog), require_playable=args.require_playable)
    rendered = json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True)
    print(rendered)
    if args.report:
        with open(args.report, "w", encoding="utf-8") as output:
            output.write(rendered + "\n")
    return 0 if report["valid"] else 1


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, json.JSONDecodeError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        raise SystemExit(2) from None
