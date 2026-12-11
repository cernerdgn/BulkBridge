#!/usr/bin/env python3
"""Generate synthetic CSV incrementally: every 100 rows contain 90 valid, 5 invalid, 5 duplicate."""
import argparse
import csv
import hashlib
import json
from pathlib import Path

HEADER = ["Customer ID", "First Name", "Last Name", "National ID", "Email", "Phone", "Birth Date", "Created Date"]


def national_id(number):
    nine = str(number)
    if len(nine) != 9 or nine[0] == "0":
        raise ValueError("Synthetic ID seed must have nine digits")
    digits = [int(value) for value in nine]
    tenth = (sum(digits[::2]) * 7 - sum(digits[1::2])) % 10
    return nine + str(tenth) + str((sum(digits) + tenth) % 10)


def generate(output, rows, offset, prefix):
    if rows < 100 or rows > 1_000_000 or rows % 100:
        raise ValueError("Row count must be a multiple of 100, between 100 and 1,000,000")
    national_id(100_000_000 + offset + rows)
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("w", encoding="utf-8", newline="") as stream:
        writer = csv.writer(stream)
        writer.writerow(HEADER)
        for index in range(rows):
            position = index % 100
            source = index - 95 if position >= 95 else index
            invalid = 90 <= position < 95
            writer.writerow([f"{prefix}-{source}", "Synthetic", f"Customer{source}",
                             national_id(100_000_000 + offset + source),
                             "invalid-email" if invalid else f"synthetic{source}@example.com",
                             "", "2000-01-01", "2026-01-01"])
    with output.open("rb") as stream:
        hasher = hashlib.sha256()
        while block := stream.read(64 * 1024):
            hasher.update(block)
        digest = hasher.hexdigest()
    expected = {"rows": rows, "success": rows * 90 // 100, "error": rows * 5 // 100,
                "duplicate": rows * 5 // 100, "seed_offset": offset, "prefix": prefix,
                "file_bytes": output.stat().st_size, "sha256": digest,
                "note": "Expected for an empty database or a non-overlapping seed/prefix. All data is synthetic."}
    output.with_suffix(".expected.json").write_text(json.dumps(expected, indent=2) + "\n")
    print(json.dumps({"file": str(output), **expected}, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--rows", type=int, default=10_000)
    parser.add_argument("--output", type=Path, default=Path("samples/customers-10000.csv"))
    parser.add_argument("--offset", type=int, default=0)
    parser.add_argument("--prefix", default="SAMPLE")
    args = parser.parse_args()
    generate(args.output, args.rows, args.offset, args.prefix)
