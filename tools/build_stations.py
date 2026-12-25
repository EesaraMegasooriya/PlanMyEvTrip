#!/usr/bin/env python3
"""Combine every saved source into one list of charging locations.

  python3 tools/build_stations.py             rebuild from the saved copies in data/raw
  python3 tools/build_stations.py --refresh   first download fresh copies of the operators' public pages

Writes data/stations.json (used by the server), data/stations.csv, data/stations.geojson and map.html. Standard library only.
"""
import base64, csv, glob, hashlib, html, json, math, re, sys, urllib.request
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RAW, OPS = ROOT / "data/raw", ROOT / "data/raw/operators"
PAGES = {
    "greenev-location.js": "https://greenev.lk/js/location.js",
    "chargenet-network.html": "https://www.chargenet.lk/charging-network/",
    "evo-home.html": "https://evobydimo.com/",
    "johnkeells-charger-network.html": "https://www.johnkeellscgauto.com/charger-network/",
}
VOLT_PAGE = "https://www.voltcharge.lk/charging-network/index.html"
SAME_PLACE_M = 75          # same operator: two entries this close are one location
UNKNOWN_OPERATOR_M = 150   # community pins are less exact, and often lack an operator


PLUGS = {"CCS2": "CCS2", "CCS": "CCS2", "CHADEMO": "CHAdeMO", "TYPE2": "Type 2", "TYPE1": "Type 1", "GBT": "GB/T",
         "SQ3P": "3-pin socket", "IND3P": "Industrial 3-pin"}


def charger(source, ext_id="", current="", power=None, plugs=()):
    """One charger. Anything the source did not say stays empty; nothing is inferred."""
    known = []
    for p in plugs:
        key = re.sub(r"[^A-Z0-9]", "", str(p).upper())
        if not key or key == "BLANK":
            continue
        if key not in PLUGS:
            print("Unknown plug type ignored:", source, p)
        elif PLUGS[key] not in known:
            known.append(PLUGS[key])
    try:
        power = float(power) if power not in (None, "") else None
    except ValueError:
        power = None
    return dict(source=source, id=str(ext_id or ""), current=current if current in ("AC", "DC") else "",
                powerKw=power if power and 0 < power <= 1000 else None, plugs=known)


def rec(source, operator, name, lat, lng, address="", date="", chargers=(), site_kw=None):
    clean = lambda s: re.sub(r"\s+", " ", html.unescape(str(s or ""))).strip()
    return dict(source=source, operator=clean(operator), name=clean(name) or "(unnamed)",
                lat=float(lat), lng=float(lng), address=clean(address), date=str(date or "")[:10], siteKw=site_kw,
                chargers=[c for c in chargers if c["id"] or c["current"] or c["powerKw"] or c["plugs"]])


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (compatible; personal-ev-map)"})
    return urllib.request.urlopen(req, timeout=30).read()


def refresh():
    # Download and parse-check everything before replacing any saved copy.
    new = {name: get(url) for name, url in PAGES.items()}
    script = re.search(rb'src="\.\./(assets/data/chargers\.js[^"]*)"', get(VOLT_PAGE))
    if not script:
        sys.exit("VOLT Charge page layout changed; saved copies were left alone.")
    new["volt-chargers.js"] = get("https://www.voltcharge.lk/" + script.group(1).decode())
    for name, parse in PARSERS.items():
        count = len(parse(new[name].decode("utf-8", "replace")))
        old = len(parse((OPS / name).read_text(errors="replace"))) if (OPS / name).exists() else 0
        if count < max(1, old * 0.7):
            sys.exit(f"{name}: only {count} stations found (had {old}); saved copies were left alone.")
    for name, body in new.items():
        (OPS / name).write_bytes(body)


def greenev_power(block):
    power = re.search(r"\bpowerKw:\s*([\d.]+)", block)
    listed = [float(k) for k in re.findall(r'"kw(\d+)"', block)]
    return float(power[1]) if power else max(listed, default=None)


def greenev_chargers(block):
    m = re.search(r"\bfeatures:\s*\[(.*?)\]", block, re.S)
    kinds = [k.upper() for k in re.findall(r'"(ac|dc)"', m[1])] if m else []
    # The file gives one power figure per site, so it is only assigned when there is one kind of charger.
    return [charger("GreenEV website", current=k, power=greenev_power(block) if len(kinds) == 1 else None) for k in kinds]


def greenev(text):
    text = re.sub(r"(?m)^\s*//.*$", "", text)
    out = []
    for block in re.split(r"\{\s*(?=id:\s*\")", text)[1:]:  # every station object starts with its id
        def field(k):
            m = re.search(rf'\b{k}:\s*"((?:[^"\\]|\\.)*)"', block)
            return m.group(1) if m else ""
        lat, lng = (re.search(rf"\b{k}:\s*(-?[\d.]+)", block) for k in ("lat", "lng"))
        city = re.search(r"\bcity:\s*\[(.*?)\]", block, re.S)
        if lat and lng:
            out.append(rec("GreenEV website", "GreenEV", field("name"), lat[1], lng[1],
                           ", ".join(re.findall(r'"([^"]*)"', city[1])) if city else "",
                           chargers=greenev_chargers(block), site_kw=greenev_power(block)))
    expected = len(re.findall(r"\blat:\s*-?\d", text)) - 1  # one is the map's own centre point
    if len(out) != expected:
        raise ValueError(f"GreenEV: read {len(out)} stations but the file has {expected}")
    return out


def volt(text):
    data = json.loads(text[text.index("{"):text.rindex("}") + 1])
    return [rec("VOLT Charge website", "VOLT Charge", s["displayName"], s["gpsCordinatesLat"],
                s["gpsCordinatesLon"], s.get("Address"), data["asOf"],
                [charger("VOLT Charge website", s["id"], s.get("ChargerType"), s.get("maxkW"),
                         [s.get(f"ConnectorType{i}") for i in (1, 2, 3)])]) for s in data["data"]
            if s.get("gpsCordinatesLat") and s.get("gpsCordinatesLon")]


def chargenet(text):
    text = text.replace('\\"', '"')
    start = text.index('"stations":[') + len('"stations":')
    stations, _ = json.JSONDecoder().raw_decode(text[start:])
    return [rec("chargeNET website", "chargeNET", s["name"], s["lat"], s["lng"], s.get("address"),
                chargers=[charger("chargeNET website", c.get("reference"), c.get("kind"), None, c.get("connectors") or [])
                          for c in s.get("chargers") or []]) for s in stations]


def evo(text):
    pins = re.findall(r"<poi [^>]*?point='([\d.]+),([\d.]+)'[^>]*?title='([^']*)'", html.unescape(text))
    return [rec("DIMO EVO website", "DIMO EVO", "EVO " + name, lat, lng) for lat, lng, name in pins]


def plug_words(text):
    return re.findall(r"CCS\s*-?2|CHAdeMO|Type\s*-?[12]|GB/?T", text, re.I)


def johnkeells(text):
    """BYD partner network: other brands' chargers, brand not stated. Entries without coordinates are left out."""
    out = []
    for block in text.split('<div class="station">')[1:]:
        cells = re.findall(r'<span class="row-content">(.*?)</span>', block, re.S)
        pos = re.search(r"[?&]q=([\d.]+),\s*([\d.]+)", html.unescape(block))
        if pos and len(cells) >= 2:
            out.append(rec("John Keells BYD list", "", cells[0], pos[1], pos[2], cells[1],
                           chargers=[charger("John Keells BYD list", plugs=plug_words(" ".join(cells[2:])))]))
    return out


PARSERS = {"greenev-location.js": greenev, "volt-chargers.js": volt, "chargenet-network.html": chargenet,
           "evo-home.html": evo, "johnkeells-charger-network.html": johnkeells}


def pucsl_chargers(placemark):
    value = lambda k: (re.search(rf'<Data name="{re.escape(k)}">\s*<value>(.*?)</value>', placemark, re.S) or ["", ""])[1]
    power = re.findall(r"\d+(?:\.\d+)?", value("Max Power per Charger (kW)"))
    return [charger("PUCSL map", power=max(map(float, power)) if power else None,
                    plugs=plug_words(value("Charges Available (Type and Number)")))]


def pucsl():
    out, text = [], (RAW / "pucsl-map.kml").read_text(errors="replace")
    for folder in re.findall(r"(?s)<Folder>.*?</Folder>", text):
        op = re.sub(r"<!\[CDATA\[|\]\]>", "", re.search(r"(?s)<name>(.*?)</name>", folder)[1]).strip()
        op = "chargeNET" if op_key(op) == "chargenet" else op
        for p in re.findall(r"(?s)<Placemark>.*?</Placemark>", folder):
            name, pos = re.search(r"(?s)<name>(.*?)</name>", p), re.search(r"<coordinates>\s*([\d.]+),([\d.]+)", p)
            if pos:  # phone numbers and emails in this file are deliberately not read
                out.append(rec("PUCSL map", op, re.sub(r"<!\[CDATA\[|\]\]>", "", name[1]) if name else "", pos[2], pos[1],
                               chargers=pucsl_chargers(p)))
    return out


def ocm():
    out = []
    for f in sorted(glob.glob(str(RAW / "open-charge-map/*.json"))):
        r = json.load(open(f)); a = r["AddressInfo"]
        out.append(rec("Open Charge Map", OCM_OPERATORS.get(r.get("OperatorID"), ""), a["Title"], a["Latitude"],
                       a["Longitude"], a.get("AddressLine1"), r.get("DateLastVerified"),
                       [charger("Open Charge Map", power=c.get("PowerKW"), plugs=[OCM_PLUGS.get(c.get("ConnectionTypeID"), "")])
                        for c in r.get("Connections") or []]))
    return out


OCM_OPERATORS = {227: "chargeNET"}  # IDs from the export's referencedata.json; others are generic or wrong here
OCM_PLUGS = {1: "Type1", 2: "CHAdeMO", 25: "Type2", 33: "CCS2", 1036: "Type2"}
COMMUNITY = {"Open Charge Map", "OpenStreetMap"}


def osm():
    out = []
    for e in json.load(open(RAW / "openstreetmap.json"))["elements"]:
        t, pos = e["tags"], e.get("center", e)
        op = t.get("brand") or t.get("operator") or ""
        out.append(rec("OpenStreetMap", op, t.get("name") or op, pos["lat"], pos["lon"],
                       " ".join(filter(None, [t.get("addr:street"), t.get("addr:city")])), e["timestamp"]))
    return out


def recharge():
    # Location fields only. Not part of --refresh: the live link also returns owners' private account data.
    data = json.loads((OPS / "recharge-locations.json").read_text())
    return [rec("REcharge LK website", "REcharge LK", s["locationName"], s["lat"], s["lng"], s["fullAddress"], data["fetched"])
            for s in data["stations"]]


def evcircle():
    data = json.loads((OPS / "evcircle-locations.json").read_text())
    return [rec("EVCircle website", "EVCircle", s["station_name"], s["latitude"], s["longitude"],
                "" if re.match(r"[\d., ]+$", s["location"]) else s["location"], data["fetched"]) for s in data["stations"]]


def lankaevplus():
    data = json.loads((OPS / "lankaevplus-locations.json").read_text())
    return [rec("Lanka EV Plus list", "Lanka EV Plus", s["name"], s["lat"], s["lng"], s["address"], data["fetched"])
            for s in data["stations"]]


def researched():
    with open(ROOT / "data/researched-stations.csv", newline="") as f:
        return [rec("Operator announcement", r["operator"], r["name"], r["lat"], r["lng"], r["address"])
                for r in csv.DictReader(f)]


def manual():
    with open(ROOT / "data/manual-stations.csv", newline="") as f:
        return [rec("Added by you", r["operator"], r["name"], r["lat"], r["lng"], r["address"], r["checked_on"])
                for r in csv.DictReader(f) if r.get("lat") and r.get("lng")]


def op_key(name):
    n = re.sub(r"[^a-z0-9]", "", name.lower())
    for k in ("chargenet", "volt", "greenev", "slam", "leco", "ather", "lankaev"):
        if k in n:
            return k
    return n


def metres(a, b):
    p = math.pi / 180
    h = (math.sin((b["lat"] - a["lat"]) * p / 2) ** 2
         + math.cos(a["lat"] * p) * math.cos(b["lat"] * p) * math.sin((b["lng"] - a["lng"]) * p / 2) ** 2)
    return 12742000 * math.asin(math.sqrt(h))


def combine(records):
    """Records arrive most-trusted first. Two different named operators are never joined."""
    places = []
    for r in records:
        best = None
        for p in places:
            ka, kb = op_key(r["operator"]), op_key(p["operator"])
            if ka and kb and ka != kb:
                continue
            d = metres(r, p)
            exact = ka and kb and r["source"] not in COMMUNITY
            if d <= (SAME_PLACE_M if exact else UNKNOWN_OPERATOR_M) and (best is None or d < best[0]):
                best = (d, p)
        if best:
            p = best[1]
            p["records"].append(r)
            p["operator"] = p["operator"] or r["operator"]
            p["address"] = p["address"] or r["address"]
        else:
            places.append({**r, "records": [r]})
    for p in places:
        p["sources"] = sorted({r["source"] for r in p["records"]})
        own = {"Added by you", "GreenEV website", "VOLT Charge website", "chargeNET website", "PUCSL map",
               "DIMO EVO website", "REcharge LK website", "EVCircle website", "Lanka EV Plus list", "Operator announcement", "John Keells BYD list"}
        recent = any(r["date"] >= "2024-12-26" for r in p["records"])
        agree = {r["source"] for r in p["records"] if op_key(r["operator"]) and op_key(r["operator"]) == op_key(p["operator"])}
        p["level"] = ("Verified" if "Added by you" in p["sources"] else
                      "Confirmed by sources" if len(agree) > 1 else
                      "Listed" if own & set(p["sources"]) or (recent and p["operator"]) else "Needs check")
        # Community details are old, so they are used only when nothing better exists.
        every = [c for r in p["records"] for c in r["chargers"]]
        p["chargers"] = [c for c in every if c["source"] not in COMMUNITY] or every
        p["plugs"] = sorted({x for c in p["chargers"] for x in c["plugs"]})
        p["currents"] = sorted({c["current"] for c in p["chargers"] if c["current"]})
        p["maxPowerKw"] = max([c["powerKw"] for c in p["chargers"] if c["powerKw"]]
                              + [r["siteKw"] for r in p["records"] if r["siteKw"]], default=None)
        first = p["records"][0]
        key = next((c["id"] for c in first["chargers"] if c["id"]), f"{first['name']}|{first['lat']:.4f}|{first['lng']:.4f}")
        p["id"] = hashlib.sha1(f"{first['source']}|{key}".encode()).hexdigest()[:12]
    if len({p["id"] for p in places}) != len(places):
        raise ValueError("Two locations have the same id")
    return places


def main():
    if "--refresh" in sys.argv:
        refresh()
    records = manual() + researched()
    for name, parse in PARSERS.items():
        records += parse((OPS / name).read_text(errors="replace"))
    records += recharge() + evcircle() + lankaevplus() + pucsl() + ocm() + osm()
    ok = [r for r in records if 5.8 <= r["lat"] <= 9.95 and 79.4 <= r["lng"] <= 82.0
          and not re.match(r"(?i)test\b", r["name"])]
    for r in records:
        if r not in ok:
            print("Skipped (test entry or outside Sri Lanka):", r["source"], r["name"], r["lat"], r["lng"])
    places = sorted(combine(ok), key=lambda p: (p["operator"].lower() or "~", p["name"].lower()))
    with open(ROOT / "data/stations.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["operator", "name", "lat", "lng", "address", "level", "sources"])
        for p in places:
            w.writerow([p["operator"], p["name"], p["lat"], p["lng"], p["address"], p["level"], "; ".join(p["sources"])])
    registry = {s["name"] for s in json.loads((ROOT / "data/sources.json").read_text())["sources"]}
    if unknown := {r["source"] for r in ok} - registry:
        sys.exit(f"Missing from data/sources.json: {unknown}")
    out = {"generatedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"), "stations": [
        {k: p[k] for k in ("id", "operator", "name", "lat", "lng", "address", "level", "sources", "plugs", "currents",
                           "maxPowerKw", "chargers")} for p in places]}
    tmp = ROOT / "data/stations.json.tmp"
    tmp.write_text(json.dumps(out, ensure_ascii=False, indent=1))
    tmp.replace(ROOT / "data/stations.json")  # the server never sees a half-written file
    geo = {"type": "FeatureCollection", "features": [
        {"type": "Feature", "geometry": {"type": "Point", "coordinates": [p["lng"], p["lat"]]},
         "properties": {k: p[k] for k in ("operator", "name", "address", "level")} | {"sources": "; ".join(p["sources"])}}
        for p in places]}
    (ROOT / "data/stations.geojson").write_text(json.dumps(geo, ensure_ascii=False, indent=1))
    page = (ROOT / "web/index.html").read_text()
    for name, kind in (("logo.webp", "webp"), ("icon.png", "png")):  # the offline copy is a single file
        page = page.replace(f'"{name}"', f'"data:image/{kind};base64,{base64.b64encode((ROOT / "web" / name).read_bytes()).decode()}"')
    (ROOT / "map.html").write_text(page.replace("/*DATA*/null", json.dumps(out, ensure_ascii=False).replace("<", "\\u003c")))
    print("Records by source:", dict(Counter(r["source"] for r in ok)))
    print("Locations:", len(places))
    print("By operator:", dict(Counter(p["operator"] or "Unknown" for p in places).most_common(12)))
    print("By level:", dict(Counter(p["level"] for p in places)))


if __name__ == "__main__":
    main()
