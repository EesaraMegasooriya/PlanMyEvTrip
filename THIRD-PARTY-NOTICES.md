# Third-party notices

PlanMyEvTrip uses the work below. Each item belongs to its owners and keeps its own licence. The project's [LICENSE](LICENSE) does not apply to it.

## Data and online services

| Source | Used for | Terms |
|---|---|---|
| [OpenStreetMap](https://www.openstreetmap.org/copyright) | Some charger locations, map, places and routes | © OpenStreetMap contributors, Open Database License (ODbL) |
| [Open Charge Map](https://openchargemap.org) | Some charger locations | CC BY 4.0, Open Charge Map contributors |
| [OpenFreeMap](https://openfreemap.org) and [OpenMapTiles](https://openmaptiles.org) | Map tiles and style | Credit shown on the map |
| [Photon](https://photon.komoot.io) by komoot | Place search | Fair use |
| [OSRM on the FOSSGIS server](https://routing.openstreetmap.de/about.html) | Routes and driving times | Fair use, at most one request per second |
| [Overpass API](https://overpass-api.de) | Places near a charger | Fair use |
| PUCSL and charging operators' websites | Charger locations and VOLT Charge live status | They belong to those organisations. No reuse licence is stated or granted here |

Combining OpenStreetMap data with other data and publishing the result can create duties under the ODbL.

## Software

| Library | Licence |
|---|---|
| React, React DOM, Vite, Vitest, @vitejs/plugin-react | MIT |
| MapLibre GL JS | BSD 3-Clause |
| TypeScript | Apache 2.0 |
| Spring Boot | Apache 2.0 |

These libraries bring in others with their own licences. The full lists are in `frontend/package-lock.json` and in the output of `mvn -f backend/pom.xml dependency:tree`.

Brand and car names belong to their owners. PlanMyEvTrip is not connected to or approved by any of them.
