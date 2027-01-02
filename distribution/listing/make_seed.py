"""Make a v5 backup file seeding last month's made-up listing expenses and budgets.

The Play listing script restores this file instead of typing each expense by hand
(ADR 0034). It also builds the fixture core/src/test/resources/backup-v5-seed.json.gz:
python3 distribution/listing/make_seed.py distribution/listing/expenses.txt \
    core/src/test/resources/backup-v5-seed.json.gz --today 2027-01-15
"""

import argparse
from datetime import date, timedelta
import gzip
import json
import sys

BUDGETS = [
    {"category": "Groceries", "amount": 400.0, "period": "monthly"},
    {"category": "Transport", "amount": 200.0, "period": "monthly"},
    {"category": "Utilities", "amount": 90.0, "period": "monthly"},
    {"category": "Home Improvement", "amount": 1200.0, "period": "yearly"},
    {"category": "Dining", "amount": 100.0, "period": "monthly"},
]


def main(argv) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("expenses_txt")
    parser.add_argument("out_path")
    parser.add_argument("--today", default=None, help="YYYY-MM-DD (default: today)")
    args = parser.parse_args(argv)

    today = date.fromisoformat(args.today) if args.today else date.today()
    prev = today.replace(day=1) - timedelta(days=1)
    timestamp = f"{today.isoformat()}T09:00:00Z"

    expenses = []
    with open(args.expenses_txt, encoding="utf-8") as f:
        for raw in f:
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            amount, merchant, category, day = line.split("|")
            expense_date = date.fromisoformat(f"{prev.year:04d}-{prev.month:02d}-{int(day):02d}")
            expenses.append({
                "fileId": f"manual-listing-{len(expenses) + 1:02d}",
                "date": expense_date.isoformat(),
                "merchant": merchant,
                "category": category,
                "amount": float(amount),
                "currency": "CAD",
                "paymentMethod": "Unknown",
                "description": "",
                "sourceFile": "Manual entry (app)",
                "source": "manual",
                "hasReceipt": False,
            })

    backup = {
        "format": "expense-tracker-backup",
        "version": 5,
        "createdAt": timestamp,
        "expenses": expenses,
        "budgets": BUDGETS,
        "meta": {"setup_done_at": timestamp, "budget.income": "5200.0"},
    }
    with open(args.out_path, "wb") as f:
        f.write(gzip.compress(json.dumps(backup).encode("utf-8")))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
