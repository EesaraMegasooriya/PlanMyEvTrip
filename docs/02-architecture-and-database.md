# Architecture and database design

The first section describes what is built. Everything after it is the larger design, not built yet. The full schema draft is in [schema-draft.sql](database/schema-draft.sql).

## Built now: how sources and live calls are managed

```
 operator lists, saved copies          VOLT Charge public feed
            |                                    |
   tools/build_stations.py             Spring Boot server (LiveFeed)
     (run by hand)                      (only while a page is open)
            |                                    |
     data/stations.json  ----------------------->|
                                                 v
                          /api/v1/stations, /live, /places, /nearby, /trip
                                                 |
                                                 v
                                      React page (open to everyone)
```

Every source has one entry in `data/sources.json`, with a mode:

| Mode | Meaning | Sources |
|---|---|---|
| `LIVE` | Locations from a list, status polled by the server | VOLT Charge |
| `LIST` | Locations only; downloaded again with `--refresh` | GreenEV, chargeNET, DIMO EVO, John Keells BYD list |
| `COPY` | Locations only; one saved copy, never fetched automatically | REcharge LK, Lanka EV Plus, EVCircle, VEDRIVE, PUCSL, Open Charge Map, OpenStreetMap, your own additions |
| `NONE` | Not used | eMotion, ChargeLK |

**Live-call rules**

- The browser never calls an operator. It asks our server, which shares one answer between all open pages.
- The operator is called only when a page asks, and at most once every 60 seconds.
- A call is given up after 10 seconds. After a failure, the wait grows: 1, 2, 4, 8, then 15 minutes. A longer `Retry-After` is respected.
- If the operator answers 401 or 403, calls stop until the server is restarted.
- A reading expires after 5 minutes and becomes UNKNOWN. An old "available" is never shown as current.
- If live status fails, all locations stay on the map.

**List rules**

- If a downloaded list is over 30% smaller than the saved one, the saved one is kept.
- The build stops if a source is missing from the registry.

**Reports from drivers**

- Package `report`, tables `report` and `report_flag`. No account is needed.
- Each person's newest opinion from the last 30 days counts. One problem shows "Problem reported"; two different people make it a red warning; a newer "Working" report clears it. A current live status keeps its colour, and the report is shown beside it.
- People are told apart by a keyed hash of their internet address (blanked after 30 days). A random code in the browser lets a person replace or delete their own report. Reports are deleted after 180 days.
- Notes: up to 200 characters, no links, email addresses or phone numbers. Limits: 8 reports an hour and 25 a day per address, 5 a day per charger, 2,000 a day in total.
- Three different people can hide a note until the owner decides on the private page. Its link is in `/app/state/moderator-link.txt`.

**Accounts (built, but switched off since the site became public on 26 December 2026)**

With `APP_LOGIN=off`, everyone can use the map, nobody can sign in and nothing is counted. The points below apply only with `APP_LOGIN=on`.

- The server handles sign-in itself (Spring Security). Without it, only the sign-in page and `/api/v1/auth` answer; everything else under `/api/v1` returns 401. `/api/v1/admin` is for the owner only.
- There is no open registration. The owner creates a one-time link that lasts 7 days, and the person chooses their own password. Passwords are stored as bcrypt hashes and links as SHA-256 hashes.
- Repeated wrong passwords are refused for 15 minutes. Each person also has a request limit.
- Activity is a daily count for each person, feature and charger. Search text, trips and location are never stored. Counts older than 90 days are deleted when the app starts.
- Accounts, sessions and activity are in one H2 file in `APP_STATE_DIR`. `start.sh` and `deploy/compose.yaml` set `APP_LOGIN=off`; without that setting, sign-in is on.

**The page**

The page is in `frontend/` (React, TypeScript, Vite, MapLibre). `start.sh` builds it into `frontend/dist`, and the server serves it. For live editing, run `./start.sh` and then `npm --prefix frontend run dev`.

- `src/lib.ts` holds the rules that must be right: status expiry, which plugs fit a car, filters and gaps. They are tested in `lib.test.ts`.
- `src/vehicles.json` lists cars and their sockets, each with its source. A car whose socket could not be confirmed has none, and the driver chooses it.
- A charger with no recorded plug is shown as "not known", never as fitting or not fitting.
- The chosen car is saved only in the browser.

**Main screen: find chargers**

Search for a town, place or charger name, or use your location. The nearest 25 chargers are listed with live status where a source provides it. Opening a charger offers "Places nearby" (food, toilets, shops, cash, health, places to stay and see) within 1 km. That list is fetched only when asked for, and remembered for a day in memory. The trip planner is an extra feature below this.

**Outside services (no Google, no keys; only the Directions, nearby-place and shared links open Google Maps or Apple Maps)**

| Need | Service | Why |
|---|---|---|
| Map | MapLibre GL with OpenFreeMap tiles | Free, no key |
| Place search | Photon, run by komoot | Allows search while typing; the public Nominatim server forbids it |
| Places near a charger | Overpass (overpass-api.de) | Free, no key; includes opening hours where mapped |
| Route and extra driving time | OSRM, run by FOSSGIS | Free, no key; can measure many chargers in one call |

- All are shared public services with fair-use rules, and FOSSGIS allows at most one request per second. `SharedService` keeps 1.1 seconds between calls, remembers answers for a day in memory, pauses 30 seconds or more after a failure, and stops after a refusal.
- A trip normally makes two calls: the route, then one table with the driving time to and from up to 95 nearby chargers. Trips with more nearby chargers need another table. The FOSSGIS server slows repeated table calls, so a new trip takes roughly 10 to 20 seconds.
- A charger is listed only if its measured extra driving time is within the chosen limit. One beside an expressway without a nearby exit is therefore not shown as close.
- Times do not include traffic. The start and destination are sent to FOSSGIS, and typed place names to Photon. They are not written to our log.
- Their addresses are settings (`APP_ROUTING_URL`, `APP_PLACES_URL`, `APP_NEARBY_URL`), so an OSRM server on this computer can replace the public one without code changes.

**To add another live source:** set its mode to `LIVE` with a URL in `data/sources.json`, and add one `LiveAdapter` class that translates its answer. Do this only with a documented feed or the operator's permission.

## Overview

```
 REST / files / OSM extract      OCPI hub (pushes to us)      Reports, admin edits
            |                             |                           |
            v                             v                           v
     +-------------------- source adapters (one per source) --------------------+
     |  fetch -> store original -> normalise -> validate                         |
     +---------------------------------------------------------------------------+
                                      |
                       match against existing stations
                        | exact ID           | similar
                        v                    v
                   link record        duplicate review queue
                        |                    | admin decides
                        +---------+----------+
                                  v
                build the combined station (licence gate)
                                  v
                    PostgreSQL + PostGIS -> REST API -> React map
```

It is one Spring Boot application and one database. Modules talk through Java interfaces, and Spring Modulith tests enforce the boundaries.

| Module | Covers (from your list) |
|---|---|
| `station` | Station and operator management, verification, confidence |
| `source` | Source registry, adapters, sync runs, files |
| `ingest` | Aggregation and normalisation |
| `dedup` | Matching, review, merge and unmerge |
| `search` | Nearby, map area, along a route |
| `live` | Availability and expiry |
| `vehicle` | Vehicles and compatibility |
| `report` | Community reports and photos |
| `admin` | Dashboard, authentication, audit |

## Technology choices

| Area | Choice | Reason |
|---|---|---|
| Backend | Spring Boot 4.2, Java 21 or later, Flyway, springdoc | Java 17 is installed here and would work; a newer long-term release is better for a new project |
| Database | PostgreSQL 17 with PostGIS | The official PostGIS 17 image listed only amd64, so this ARM Mac needs a multi-architecture image or emulation |
| Map | **MapLibre GL with OpenFreeMap tiles**, behind a `MapProvider` interface | No key or per-load charge. Mapbox stays possible |
| Routing | Self-hosted OSRM or Valhalla using the Sri Lanka extract | No per-request cost; origins and destinations stay private |
| Redis | Left out for now | One server and a small static dataset do not need it earlier |
| Tests | JUnit, Testcontainers, WireMock, Vitest, Playwright | Adapters are tested against recorded or documented responses |

## Adapters

```java
public interface SourceAdapter {
    String sourceCode();
    SourceCapabilities capabilities();          // static, live, price, full snapshot, push
    FetchPage fetch(FetchRequest request);      // one page; the engine handles the rest
    NormalizedStation normalize(RawRecord raw); // pure function, easy to test
}
```

The shared engine owns paging, rate limits, timeouts, retries with backoff, circuit breaking and logging. Adding a provider means one adapter class and one `data_sources` row.

- Adapters without credentials report `AWAITING_CREDENTIALS` and do not run.
- We write no operator-specific adapter until its documentation exists. Until then, an operator can use the CSV, JSON or GeoJSON import.
- The Hub is not being built now. It would use a receiver endpoint that feeds the same pipeline.

**Failure rules**
- A failed or partial sync changes nothing about records it did not return.
- After a complete sync, a missing record gains one "miss". After three, an admin is asked to review it. Nothing is deleted automatically.
- Each record is processed separately, so one bad record is rejected and logged without stopping the run.

## How stations are combined

The original source records are never altered. A combined station is calculated from the records linked to it.

- **Merge:** move the links to the surviving station and log what moved.
- **Unmerge:** move those links back and recalculate.
- **Admin edits:** stored as a record from a `manual` source with top trust, so a later sync cannot overwrite them.
- **Conflicts:** the highest-trust source wins each field, then the most recent. `field_provenance` records the winner.

### Duplicate matching

| Signal | Weight | Notes |
|---|---|---|
| Distance | 0.35 | Full marks within 25 m, falling to zero at 250 m |
| Operator | 0.25 | A known mismatch caps the score at 0.40 |
| Name | 0.20 | After removing operator names and words like "EV charging station" |
| Connectors and power | 0.10 | |
| Address | 0.10 | |

| Result | Action |
|---|---|
| Same source ID, or a shared operator station ID | Link automatically |
| 0.85 and above | Suggested merge, one-click approval |
| 0.55 to 0.85 | Manual review |
| Below 0.55 | Separate stations |

Missing signals are left out and the remaining weights rescaled. These weights are starting values, to be tuned on a hand-labelled set of real pairs.

**Two entries from the same source are never suggested as a high-confidence merge.** The PUCSL map shows why: "SLAM EVC Boralesgamuwa" and "SLAM EVC Boralesgamuwa 2" are 7 metres apart, with the same operator and address but different equipment.

## Live availability

- Stored separately from station data, with the source's own timestamp and an expiry time.
- Expiry is applied when data is read, so a stopped sync job cannot leave an old "Available" on screen.
- Expired readings show UNKNOWN. Sources without a feed show "Not provided".
- Expiry is 5 minutes for VOLT Charge, adjustable per source.

## Licence gate

Collecting data and publishing it are separate switches. A source cannot be published until its licence is recorded, and static and live data have separate permissions. The public API filters on these switches, and tests cover them.

**Private mode** (the default for now) shows static data from every enabled source, each labelled with its origin. It binds to localhost only. The app refuses to start if private mode is on with a public address.

## API

Public, under `/api/v1`:

| Endpoint | Purpose |
|---|---|
| `GET /stations` | Filters: `bbox`, `q`, `district`, `operator`, `connector`, `current`, `minPowerKw`, `status`, `vehicleId` |
| `GET /stations/{id}` | Details, sources, freshness. A merged ID redirects |
| `GET /stations/nearby` | `lat`, `lng`, `radiusKm` |
| `POST /stations/within-route` | Route line and `maxDetourKm`. **POST instead of GET**, because route lines can exceed URL limits |
| `GET /operators`, `/connectors`, `/vehicles`, `/sources` | Reference data and attribution |
| `GET /vehicles/{id}/compatible-stations` | |
| `POST /reports` | Rate-limited; goes to moderation |

Admin, under `/api/v1/admin`: sources, sync runs, file imports, duplicates, merge and unmerge, stations, verifications, reports.

## Security and privacy

- Keys live in environment variables or a secret store. The database holds only the secret's name.
- Admin uses secure session cookies with CSRF protection and roles. Public endpoints are rate-limited.
- Source URLs come from configuration only, so an admin form cannot make the server call arbitrary addresses.
- Imported text is treated as untrusted: size limits, coordinate checks against Sri Lanka's boundary, and escaping.
- Photos are re-encoded to remove location metadata.
- **Favourites, vehicles and recent stations stay in the browser at first.** That avoids holding personal data and works without an account.

## Database

26 tables: the 17 you listed plus 9 the rules require. The additions are `countries`, `operator_aliases`, `connector_type_aliases`, `source_station_record_versions`, `station_source_links`, `merge_events`, `duplicate_candidates`, `connector_live_status` and `admin_audit_log`.

The schema was loaded into an embedded PostGIS (PGlite), and 12 checks passed. They cover distance search, merge and unmerge, one station per record, status expiry, the live licence gate and concurrent syncs. It has not yet been run on a standard PostgreSQL server, because Docker was not running.
