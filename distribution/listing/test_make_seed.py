import gzip
import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_seed  # noqa: E402

EXPENSES_TXT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "expenses.txt")


class MakeSeedTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.out_path = os.path.join(self.tmp.name, "seed.json.gz")

    def run_seed(self, today):
        self.assertEqual(make_seed.main([EXPENSES_TXT, self.out_path, "--today", today]), 0)
        with open(self.out_path, "rb") as f:
            raw = f.read()
        return raw, json.loads(gzip.decompress(raw).decode("utf-8"))

    def test_gzip_magic_bytes(self):
        raw, _ = self.run_seed("2027-01-15")
        self.assertTrue(raw.startswith(b"\x1f\x8b"))

    def test_backup_fields_for_january(self):
        _, backup = self.run_seed("2027-01-15")
        self.assertEqual(backup["format"], "expense-tracker-backup")
        self.assertEqual(backup["version"], 5)
        self.assertEqual(backup["createdAt"], "2027-01-15T09:00:00Z")
        self.assertEqual(backup["meta"], {
            "setup_done_at": "2027-01-15T09:00:00Z",
            "budget.income": "5200.0",
        })
        self.assertEqual(backup["budgets"], [
            {"category": "Groceries", "amount": 400.0, "period": "monthly"},
            {"category": "Transport", "amount": 200.0, "period": "monthly"},
            {"category": "Utilities", "amount": 90.0, "period": "monthly"},
            {"category": "Home Improvement", "amount": 1200.0, "period": "yearly"},
            {"category": "Dining", "amount": 100.0, "period": "monthly"},
        ])

        expenses = backup["expenses"]
        self.assertEqual(len(expenses), 12)
        self.assertEqual(len({e["fileId"] for e in expenses}), 12)
        self.assertEqual(expenses[0], {
            "fileId": "manual-listing-01",
            "date": "2026-12-12",
            "merchant": "Green Basket Market",
            "category": "Groceries",
            "amount": 54.10,
            "currency": "CAD",
            "paymentMethod": "Unknown",
            "description": "",
            "sourceFile": "Manual entry (app)",
            "source": "manual",
            "hasReceipt": False,
        })
        for i, e in enumerate(expenses, start=1):
            self.assertEqual(e["fileId"], f"manual-listing-{i:02d}")
            self.assertTrue(e["date"].startswith("2026-12-"), e["date"])
            self.assertEqual(set(e), {
                "fileId", "date", "merchant", "category", "amount", "currency",
                "paymentMethod", "description", "sourceFile", "source", "hasReceipt",
            })

    def test_an_expense_on_the_first_so_the_planner_shows_bars(self):
        # A month counts only when some expense is dated on or before its first day (hasHistory in core/BudgetReview.kt).
        _, backup = self.run_seed("2027-01-15")
        self.assertIn("2026-12-01", [e["date"] for e in backup["expenses"]])

    def test_previous_month_across_year_boundary_and_march(self):
        _, backup = self.run_seed("2027-03-31")
        expenses = backup["expenses"]
        self.assertEqual(len(expenses), 12)
        for e in expenses:
            self.assertTrue(e["date"].startswith("2027-02-"), e["date"])
        self.assertEqual(backup["createdAt"], "2027-03-31T09:00:00Z")


if __name__ == "__main__":
    unittest.main()
