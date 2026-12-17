"""Writes demo SharedPreferences for Meter Mate, Radar and trove, so the companion screenshots show real screens.

Usage: python3 companion_seed.py OUT_DIR
"""
import json
import os
import sys
import time
from xml.sax.saxutils import escape

DAY = 24 * 60 * 60 * 1000
now = int(time.time() * 1000)
out = sys.argv[1]
os.makedirs(out, exist_ok=True)


def at9(days):
    t = now + days * DAY
    return t - (t % DAY) + 3 * 60 * 60 * 1000 + 30 * 60 * 1000  # 09:00 IST


def prefs(name, entries):
    body = "".join(entries)
    with open(os.path.join(out, name), "w") as f:
        f.write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" + body + "</map>\n")


def s(k, v): return f'    <string name="{k}">{escape(v, {chr(34): "&quot;"})}</string>\n'
def fl(k, v): return f'    <float name="{k}" value="{v}" />\n'
def lg(k, v): return f'    <long name="{k}" value="{v}" />\n'
def it(k, v): return f'    <int name="{k}" value="{v}" />\n'


# Meter Mate: a cycle 12 days in, heading past the 150 free units.
start = now - 12 * DAY
readings = [{"id": start + d * DAY, "at": start + d * DAY, "kwh": k, "photo": ""}
            for d, k in [(0, 4000), (4, 4024), (8, 4051), (12, 4075)]]
prefs("meter.xml", [
    fl("startReading", 4000.0), lg("startMillis", start), it("cycleDays", 30), fl("rate", 7.1),
    fl("fixed", 220.0), fl("other", 60.0), it("free", 150), s("readings", json.dumps(readings)),
])

# Radar: four things across groups, one ending soon, one ended.
items = [
    {"id": 1, "name": "Samsung 55in TV", "group": "HOME", "kind": "warranty", "brand": "Samsung", "model": "UA55CU8000",
     "serial": "0B3K4CAW200171", "seller": "Croma, Indiranagar", "price": "₹52,990", "purchase": at9(-344), "ends": at9(21),
     "service": "1800-40-7267864", "notes": "Extended warranty card in the TV drawer", "photo": "", "troveId": 0},
    {"id": 2, "name": "Car insurance (HDFC Ergo)", "group": "INSURANCE", "kind": "renewal", "brand": "", "model": "",
     "serial": "2311 2034 5678 9000", "seller": "HDFC Ergo", "price": "₹18,420", "purchase": 0, "ends": at9(75),
     "service": "care@hdfcergo.com", "notes": "", "photo": "", "troveId": 0},
    {"id": 3, "name": "Passport", "group": "IDS", "kind": "renewal", "brand": "", "model": "", "serial": "", "seller": "",
     "price": "", "purchase": 0, "ends": at9(400), "service": "passportindia.gov.in", "notes": "", "photo": "", "troveId": 0},
    {"id": 4, "name": "Bike PUC", "group": "VEHICLE", "kind": "renewal", "brand": "", "model": "", "serial": "", "seller": "",
     "price": "", "purchase": 0, "ends": at9(-5), "service": "", "notes": "", "photo": "", "troveId": 0},
]
claims = [{"id": 11, "item": 1, "at": at9(-60), "type": "Service visit", "ref": "SRV-4471902", "notes": "Panel flicker, fixed under warranty", "cost": "₹0"}]
prefs("radar.xml", [s("items", json.dumps(items)), s("claims", json.dumps(claims))])

# trove: an expiry it found itself, which Radar should offer to adopt.
reminders = [{"id": now - 5000, "title": "Bosch dishwasher warranty ends", "at": at9(40), "kind": "expiry",
              "memoryId": 0, "status": "suggested", "notifyAt": 0, "hasTime": False}]
prefs("reminders.xml", [s("items", json.dumps(reminders))])
# trove set to Onyx in dark mode, to check the companions follow trove's look.
prefs("theme_prefs_onyx.xml", [s("palette", "onyx"), s("mode2", "DARK")])
print("seeded", out)
