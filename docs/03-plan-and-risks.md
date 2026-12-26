# Implementation plan and risks

> **Update, 26 December 2026:** the owner opened ev.eesara.com to everyone, without a login. The private-use answers below no longer apply, and the steps in "Before going public" are still to be done.

## Scope: private educational project (before it was opened)

Updated 26 December 2026. PlanMyEVTrip is for the owner's own use and learning. It runs locally and is not offered to the public. That settles the earlier questions:

| Question | Answer while private |
|---|---|
| Show OpenStreetMap chargers? | **Yes.** The share-alike duty applies when a combined database is used publicly. Attribution stays on the map |
| Register with PUCSL? | **Not pursued.** The rule covers entities operating as a service provider, and no service is being offered |
| Registered company? | **Not needed.** EV Charger Hub is dropped, because it requires one |
| Operator permission letters? | **Optional**, but the best way to add many accurate stations: GreenEV, VOLT Charge and chargeNET run about 73% of known locations |

Still true for private use: collect only from public pages whose terms and robots files do not forbid it, never from apps or private APIs. API terms apply, and keys stay out of the code.

**If this ever goes public, including a shared link or a public demo, return to "Before going public" below first.**

## Data available now

`python3 tools/build_stations.py` combines everything below into **559 locations** (26 December 2026) and writes `map.html`. Add `--refresh` to download the operators' current lists first.

| Source | Records |
|---|---|
| GreenEV website | 187 |
| VOLT Charge website | 125 |
| chargeNET website | 104 |
| OpenStreetMap | 67 |
| Open Charge Map | 64 |
| PUCSL map (includes 3 LECO sites) | 31 |
| John Keells BYD charger list (brand not stated) | 77 of 134; the rest have no coordinates in the page |
| DIMO EVO website | 5 |
| EVCircle public map | 3 |
| Lanka EV Plus (list supplied by the owner of this project) | 10 |
| REcharge LK public map (one-time copy, location fields only) | 52 |
| VEDRIVE, named by its owner Vidullanka | 5; pins mark the building |

The operator lists come from public pages whose robots files, where present, allow it. This is for private use; publishing them needs permission.

| Not collected automatically | Reason | How to add |
|---|---|---|
| Lanka EV Plus updates | Its terms forbid scraping, so the app is not queried | Ask them, or by hand |
| eMotion (about 30) | Terms forbid reuse without written consent. A comparison list from December 2026 also holds them; they were not copied from it | Ask them |
| VEDRIVE at Nilaveli Beach Hotel, W15 Lake Gregory and W15 Ambuluwawa | Confirmed sites, but no reliable coordinates | By hand |
| REcharge LK updates | Not downloaded automatically | Ask them for a proper feed |
| LECO beyond 3 sites | Website was unreachable; its eMotion-run chargers fall under eMotion's terms | By hand, or ask them |
| ChargeLK, ChargeUP and others | No public list found | By hand, or ask them |

Stations you add go in `data/manual-stations.csv`, one line each. EVCircle chargers are at private homes, so their positions are rounded to about 1 km.

## How accuracy is improved

More sources mostly add coverage. Accuracy comes from agreement and checking, so each station gets a visible level:

| Level | Rule |
|---|---|
| **Verified** | You visited it, or confirmed it with the operator |
| **Confirmed by sources** | Two or more independent sources agree on place and operator |
| **Listed** | One source, updated within two years, or on the PUCSL map |
| **Needs check** | One older source, no name, or sources that disagree |

- Location preference: your own check, then PUCSL, then the most recently updated source.
- The admin screen lists "Needs check" stations first, so effort goes where it helps most.
- Checking by hand means calling the hotline, looking at the operator's own map or app, or visiting. Record only what you confirmed yourself, with the date.

## Where the project stands

| Part | State |
|---|---|
| Station list from all usable sources | Done: 559 locations |
| Source registry and refresh | Done |
| Live status | Done for VOLT Charge (110 locations). No other source gives a usable live feed |
| **Main feature:** find chargers near a place, with live status and places nearby | Done |
| Extra feature: chargers along a trip | Done with free OpenStreetMap services. Google Maps is not used |
| Charging stops chosen for your car's range | Next; drivers can now choose their car and enter its range |
| Database, admin and review screens | Not started. Files are enough for one user |

The VOLT Charge feed needs no login, but it is the one its own website uses and is not offered as a public API. Its browser rules allow only that website, so our server makes the call. Ask VOLT Charge for permission, and get it before any public use.

The page is a React and Vite app designed for phones first: Find, Trip (marked "Testing") and My car. Drivers choose their car, and only chargers that fit, may fit, or need an adapter are shown.

## Phases (original full plan)

| Phase | Delivers | Done when |
|---|---|---|
| **1. Research** | This document set | You approve it |
| **2. Foundation** | Project skeleton, Docker Compose, migrations, admin login, Swagger | One command starts it; tests pass on real PostGIS |
| **3. Ingestion** | Sync engine, file import, adapters for OpenStreetMap, PUCSL map and Open Charge Map | A failed or partial sync demonstrably loses nothing |
| **4. Matching and accuracy** | Normalisation, matching, accuracy levels, review screen, merge and unmerge | Accuracy measured on labelled real pairs; unmerge restores exactly |
| **5. Map** | Map, list, search, filters, station page, attribution | Real stations are browsable on desktop and mobile |
| **6. Vehicles** | Garage, compatibility, filters | Specifications cited, including Japanese-import variants |
| **7. Trip planner** | Routing, stops along the route, detour limit | Stops match the vehicle and stay inside the detour limit |
| **8. Admin and reports** | Dashboard, source health, verification, reports | Daily work needs no database access |

Dropped for now: ChargeLK, the Hub receiver, Redis, production deployment and load testing. The design leaves room for each.

## Risks

| Risk | Response |
|---|---|
| Thin data makes the app feel empty | Add stations by hand; ask ChargingKoheda for its OpenStreetMap-derived data, which it offers on request |
| Wrong or outdated stations | Show source, last check and confidence |
| Different stations merged | Admin approval; same-source rule; reversible merges |
| Scope too large for one person | Each phase leaves something usable; stop after any of them |

## Before going public (still open)

1. Choose: remove OpenStreetMap chargers, or publish the combined station list under ODbL. The OSM Foundation's guidelines give combining and de-duplicating two lists as an example that may trigger share-alike.
2. Ask PUCSL whether registration as an E-Mobility Service Provider applies. Its triggers include "digital platforms or mobile applications for EV charging access", and its service list includes "Real-time Station Information".
3. Get written permission from PUCSL and each operator whose data is shown.
4. Turn off private mode, so the licence gate hides every source without recorded permission.

The licence and registration points are my reading of published documents, not legal advice.

## Outreach drafts (only if going public)

**To operators**

> Subject: Listing your public charging stations on PlanMyEVTrip
>
> Hello,
>
> PlanMyEVTrip is an independent map that helps drivers find public EV chargers in Sri Lanka, whichever network runs them. It does not take payments or start charging sessions. Drivers are sent to your own app for that.
>
> We would like your permission to list your public stations, with your name and a link to your app. Could you share, by API, OCPI or spreadsheet: station name, coordinates, address, connector types, power and opening hours? If you have a live status feed for third-party apps, as described in clause 3.3.15 of the PUCSL Code of Practice, we would like to discuss that too.
>
> Please confirm that we may store and publicly display this data, and tell us how you want to be credited.

**To PUCSL**

> Subject: Whether an EV charger map requires EMSP registration
>
> Hello,
>
> We are developing PlanMyEVTrip, a public map of EV charging stations in Sri Lanka. It will not sell electricity, take payments, authenticate charging sessions or provide roaming.
>
> 1. Is EMSP registration required if we show only station locations and details?
> 2. Does the answer change if we also show real-time availability supplied by operators, or offer optional user accounts for saved stations?
> 3. May we republish the station details on your map of exempted charging stations, and is a fuller or more recent list available?
