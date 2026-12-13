#!/usr/bin/env python3
"""Fill the screenshot emulator with made-up texts and contacts.

Every name, number, bank, shop and amount here is invented. Run against the
emulator only: python3 demo_sms.py emulator-5554
"""
import shlex, subprocess, sys, time
from datetime import datetime, timedelta

SERIAL = sys.argv[1]
assert SERIAL.startswith("emulator-"), "demo data goes on the emulator only"
NOW = datetime.now()

def sh(cmd):
    r = subprocess.run(["adb", "-s", SERIAL, "shell", cmd], check=True, capture_output=True, text=True)
    if "rror" in r.stdout + r.stderr or "xception" in r.stdout + r.stderr:
        raise SystemExit(f"failed: {cmd[:120]}\n{r.stdout}{r.stderr}")

def at(days=0, hours=0, minutes=0, hour=None, minute=0):
    t = NOW - timedelta(days=days, hours=hours, minutes=minutes)
    if hour is not None:
        t = t.replace(hour=hour, minute=minute, second=0)
    return t

def d(t):  # 05-12-26
    return t.strftime("%d-%m-%y")

def dm(t):  # 05-Dec-26
    return t.strftime("%d-%b-%y")

msgs = []  # (address, body, time, type 1=in 2=sent, read)
def add(addr, body, t, sent=False, read=True):
    msgs.append((addr, body, t, 2 if sent else 1, 1 if (read or sent) else 0))

# --- Personal -------------------------------------------------------------
PRIYA, ARJUN, MOM, NEHA = "+919000000101", "+919000000102", "+919000000103", "+919000000104"
add(PRIYA, "Are we still on for dinner on Saturday?", at(days=1, hour=19, minute=2))
add(PRIYA, "Yes! I booked a table at Olive for 8 pm", at(days=1, hour=19, minute=10), sent=True)
add(PRIYA, "Perfect. Dinner at Olive on Saturday at 8 pm, see you there 🙂", at(minutes=12), read=False)
add(ARJUN, "Did you get the tickets for the match?", at(hours=3, minutes=40))
add(ARJUN, "Got two, Sunday 4 pm, stand C", at(hours=3, minutes=31), sent=True)
add(MOM, "Call me when you're free, beta", at(days=2, hour=11, minute=5))
add(MOM, "Will call in the evening", at(days=2, hour=11, minute=20), sent=True)
add(NEHA, "Sent you the notes from today's class", at(days=4, hour=18, minute=45))

# --- Example Bank: two sender IDs, one conversation -------------------------
bal = 21250.40
spends = [  # days ago, amount, how, merchant
    (170, 2340, "upi", "freshmart"), (162, 640, "card", "CAFE MOCHA"), (150, 1899, "card", "URBAN THREADS"),
    (141, 3120, "upi", "freshmart"), (133, 450, "upi", "metrocab"), (120, 2760, "upi", "freshmart"),
    (112, 1299, "card", "BOOKNOOK"), (104, 820, "card", "CAFE MOCHA"), (96, 3480, "upi", "freshmart"),
    (88, 5200, "card", "SKYLINE TRAVEL"), (79, 560, "upi", "metrocab"), (70, 2950, "upi", "freshmart"),
    (61, 1150, "card", "CAFE MOCHA"), (52, 2399, "card", "URBAN THREADS"), (44, 3310, "upi", "freshmart"),
    (35, 720, "upi", "metrocab"), (27, 1499, "card", "BOOKNOOK"), (19, 2680, "upi", "freshmart"),
    (11, 980, "card", "CAFE MOCHA"), (6, 1840, "upi", "freshmart"), (3, 350, "upi", "metrocab"),
    (1, 760, "card", "CAFE MOCHA"),
]
salaries = [days for days in (162, 131, 101, 70, 40, 11)]
spends += [(days, 18000, "upi", "rent.anilkumar") for days in (160, 129, 99, 68, 38, 9)]
events = [(s, "spend") for s in spends] + [(s, "salary") for s in salaries]
events.sort(key=lambda e: -(e[0][0] if e[1] == "spend" else e[0]))
for e, kind in events:
    if kind == "salary":
        t = at(days=e, hour=9, minute=14)
        bal += 52000
        add("AX-EXMBNK-S", f"Dear Customer, Acct XX5678 is credited with INR 52,000.00 on {dm(t)} by NEFT from ACME PVT LTD SALARY. Avl bal INR {bal:,.2f}", t)
    else:
        days, amt, how, who = e
        t = at(days=days, hour=13 + days % 7, minute=(days * 7) % 60)
        bal -= amt
        if how == "upi":
            add("JD-EXMBNK-S", f"Rs.{amt:,.2f} debited from A/c **5678 on {d(t)} to VPA {who}@exmbank (UPI Ref No 6341{days:08d}). Avl Bal Rs.{bal:,.2f}. Not you? Call 18000000000", t)
        else:
            add("AX-EXMBNK-S", f"Rs {amt:,.2f} spent on card XX4321 at {who} on {t.strftime('%d-%m')}. Avl bal Rs {bal:,.0f}. Never share your OTP or PIN.", t)
add("AX-EXMBNK-S", f"Credit card statement: Total amount due Rs 12,400.00, minimum due Rs 620.00. Pay by {(NOW + timedelta(days=9)).strftime('%d/%m/%Y')}.", at(days=2, hour=10, minute=30))

# --- Nova Bank ---------------------------------------------------------------
add("VM-NOVABK-S", f"Rs 2000 withdrawn at ATM S1AW000123 from A/c XX9012 on {at(days=8).strftime('%d%b%y')}. Avl Bal Rs 15,000.", at(days=8, hour=17, minute=3))
add("VM-NOVABK-S", f"Rs 500 will be debited from your account on {d(NOW + timedelta(days=3))} towards your SIP.", at(days=1, hour=8, minute=0))

# --- Bills -------------------------------------------------------------------
add("VM-CITYPW-S", f"City Power: your electricity bill of Rs 1,842.00 for Nov is due on {dm(NOW + timedelta(days=2))}. Pay at citypower.example", at(days=5, hour=10, minute=0))
add("JD-VOLTMB-S", f"Reminder: your Volt Mobile bill of Rs 499.00 is due on {dm(NOW + timedelta(days=6))}.", at(days=1, hour=11, minute=30), read=False)
add("VM-AQUAGS-S", f"AquaGas: bill of Rs 735.00 was due on {dm(NOW - timedelta(days=1))}. Please pay to avoid a late fee.", at(days=4, hour=9, minute=15))

# --- Deliveries --------------------------------------------------------------
add("VM-SHPESY-S", "ShopEasy: your order #4521 (wireless earbuds) has shipped. Arriving by tomorrow.", at(days=1, hour=16, minute=20))
add("VM-SHPESY-S", "ShopEasy: your order #4521 is out for delivery today.", at(hours=2, minutes=5), read=False)
add("VM-BKNOOK-S", "BookNook: your package was delivered at 2:14 PM. Enjoy your read!", at(days=3, hour=14, minute=16))

# --- OTP ---------------------------------------------------------------------
add("VM-QUIKPE-S", "551093 is your OTP to verify your number on QuickPay. Do not share it with anyone.", at(minutes=48))

# --- Updates -----------------------------------------------------------------
add("VM-RAILIN-G", "PNR 4521367890: your ticket for 20 Dec is confirmed. Coach B2, seat 34. Have a safe journey.", at(days=2, hour=20, minute=40))

# --- Promotions --------------------------------------------------------------
add("VM-URBNTH-P", "Flat 50% off on all orders at Urban Threads! Offer valid till 31-Dec. Shop now. Reply STOP to opt out", at(days=1, hour=12, minute=0))
add("VM-CAFEMO-P", "Get Rs 100 off your next order at Cafe Mocha with code BREW100. T&C apply.", at(days=6, hour=9, minute=30))

# --- Spam --------------------------------------------------------------------
add("+919000000199", "Congratulations! You have won Rs 25,00,000 in a lucky draw. Claim now bit.ly/3luckywin", at(days=3, hour=22, minute=10))

msgs.sort(key=lambda m: m[2])
for addr, body, t, typ, read in msgs:
    # The content tool splits on ":" and has no escape: no colons in demo texts.
    body = body.replace(": ", " - ").replace(":", ".")
    ms = int(t.timestamp() * 1000)
    cmd = ("content insert --uri content://sms"
           f" --bind address:s:{shlex.quote(addr)} --bind body:s:{shlex.quote(body)}"
           f" --bind date:l:{ms} --bind date_sent:l:{ms} --bind type:i:{typ} --bind read:i:{read} --bind seen:i:1")
    sh(cmd)
print(f"{len(msgs)} texts")

# --- Contacts ----------------------------------------------------------------
if "--no-contacts" in sys.argv:
    raise SystemExit(0)
for name, num in [("Priya Sharma", PRIYA), ("Arjun Mehta", ARJUN), ("Mom", MOM), ("Neha Kapoor", NEHA)]:
    sh("content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:")
    out = subprocess.run(["adb", "-s", SERIAL, "shell", "content query --uri content://com.android.contacts/raw_contacts --projection _id"],
                         capture_output=True, text=True).stdout
    rid = max(int(x.split("_id=")[1].split(",")[0]) for x in out.splitlines() if "_id=" in x)
    sh(f"content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{rid} --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:{shlex.quote(name)}")
    sh(f"content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{rid} --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:{num} --bind data2:i:2")
print("4 contacts")
