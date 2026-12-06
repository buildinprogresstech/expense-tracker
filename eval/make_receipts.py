"""Draws the made-up receipts in eval/receipts/ (PNG plus the expected answers as JSON). Everything here is invented.
Run: python3 eval/make_receipts.py"""
import json, os
from PIL import Image, ImageDraw, ImageFont

OUT = os.path.join(os.path.dirname(__file__), "receipts")
FONT = ImageFont.truetype("/System/Library/Fonts/Menlo.ttc", 22)
CATS = ["Groceries", "Dining", "Transport", "Shopping", "Home Improvement", "Health", "Entertainment", "Other"]

CASES = {
    "grocery-cad": dict(lines=["MAPLE GROCERY MARKET", "123 Fake Street, Testville", "2026-03-14  10:42", "",
        "Milk 2L                 5.49", "Bread                   3.99", "Apples 1.2kg            4.80", "",
        "Subtotal               14.28", "HST 13%                1.86", "TOTAL                  16.14", "", "VISA ****0000      16.14"],
        expect=dict(merchant="Maple Grocery", date="2026-03-14", amount=16.14, category="Groceries", isReturn=False, currency="CAD")),
    "return-hardware": dict(lines=["NORTHERN HARDWARE", "55 Sample Road, Testville", "2026-04-02  15:10", "*** RETURN ***", "",
        "Paint roller set      -12.99", "Subtotal              -12.99", "HST 13%               -1.69", "AMOUNT REFUNDED      -14.68", "", "Refunded to VISA ****0000"],
        expect=dict(merchant="Northern Hardware", date="2026-04-02", amount=14.68, category="Home Improvement", isReturn=True, currency="CAD")),
    "usd-restaurant": dict(lines=["BLUE HARBOR GRILL", "9 Example Ave, Springfield, USA", "Date: 2026-05-20", "",
        "Fish tacos             18.00", "Lemonade                4.50", "Subtotal               22.50", "Tax                     1.80", "Total (USD)            24.30", "", "MASTERCARD ****1111  US$24.30"],
        expect=dict(merchant="Blue Harbor Grill", date="2026-05-20", amount=24.30, category="Dining", isReturn=False, currency="USD")),
    "jpy-ramen": dict(lines=["MENYA EXAMPLE SHIBUYA", "1-2-3 Test-cho, Tokyo", "2026-11-20  19:05", "",
        "Ramen set            ¥1,200", "Gyoza                  ¥450", "Beer                   ¥650", "",
        "Subtotal             ¥2,300", "Tax 10%               ¥230", "TOTAL                ¥2,530", "", "CASH                 ¥3,000", "CHANGE                 ¥470"],
        expect=dict(merchant="Menya Example Shibuya", date="2026-11-20", amount=2530, category="Dining", isReturn=False, currency="JPY")),
    "vnd-pho": dict(lines=["PHO EXAMPLE HANOI", "12 Pho Thu Nghiem, Hanoi", "2026-11-22  12:40", "",
        "Pho bo               65,000", "Tra da                10,000", "Nem ran               45,000", "",
        "TONG CONG           120,000 VND", "TIEN MAT             150,000", "TIEN THOI             30,000"],
        expect=dict(merchant="Pho Example Hanoi", date="2026-11-22", amount=120000, category="Dining", isReturn=False, currency="VND")),
    "thb-padthai": dict(lines=["PAD THAI EXAMPLE BANGKOK", "45 Test Soi, Bangkok", "2026-11-24  13:15", "",
        "Pad Thai               120.00", "Green curry            150.00", "Thai iced tea           60.00", "",
        "Subtotal               330.00", "VAT 7%                 23.10", "TOTAL (THB)           353.10", "", "CASH                   400.00", "CHANGE                  46.90"],
        expect=dict(merchant="Pad Thai Example Bangkok", date="2026-11-24", amount=353.10, category="Dining", isReturn=False, currency="THB")),
    "gift-card-split": dict(lines=["PIXEL ELECTRONICS", "77 Demo Blvd, Testville", "2026-06-08  18:30", "",
        "USB-C cable             19.99", "Phone case              11.00", "Subtotal               30.99", "HST 13%                 4.03", "TOTAL                  35.02", "",
        "GIFT CARD              21.21", "VISA ****0000         13.81"],
        expect=dict(merchant="Pixel Electronics", date="2026-06-08", amount=35.02, category="Shopping", isReturn=False, currency="CAD")),
    "no-date-cafe": dict(lines=["CORNER CAFE", "1 Nowhere Lane", "", "Latte                   5.25", "Muffin                  3.75", "",
        "TOTAL                   9.00", "CASH                    9.00", "", "THANK YOU!"],
        expect=dict(merchant="Corner Cafe", date=None, amount=9.00, category="Dining", isReturn=False, currency="CAD")),
}

# Line items (read as an Ontario receipt). "tax" is only given where the receipt makes it clear.
ITEMS = {
    "grocery-cad": dict(items=[dict(name="Milk", price=5.49), dict(name="Bread", price=3.99), dict(name="Apples", price=4.80)], subtotal=14.28, tax=1.86, total=16.14),
    "usd-restaurant": dict(items=[dict(name="Fish tacos", price=18.00), dict(name="Lemonade", price=4.50)], subtotal=22.50, tax=1.80, total=24.30),
    "gift-card-split": dict(items=[dict(name="USB-C cable", price=19.99), dict(name="Phone case", price=11.00)], subtotal=30.99, tax=4.03, total=35.02),
    "no-date-cafe": dict(items=[dict(name="Latte", price=5.25), dict(name="Muffin", price=3.75)], total=9.00),
}

for name, c in CASES.items():
    h = 60 + 34 * len(c["lines"])
    img = Image.new("RGB", (560, h), "white")
    d = ImageDraw.Draw(img)
    for i, line in enumerate(c["lines"]):
        d.text((30, 30 + 34 * i), line, font=FONT, fill="black")
    img.save(os.path.join(OUT, name + ".png"))
    with open(os.path.join(OUT, name + ".expected.json"), "w") as f:
        json.dump(c["expect"], f, indent=2); f.write("\n")
for name, it in ITEMS.items():
    with open(os.path.join(OUT, name + ".items.json"), "w") as f:
        json.dump(it, f, indent=2); f.write("\n")
print("wrote", len(CASES), "receipts")
