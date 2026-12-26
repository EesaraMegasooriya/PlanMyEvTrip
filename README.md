<p align="center">
  <img src="docs/Logo/PlanMyEvTrip.webp" alt="PlanMyEvTrip: find, plan, charge, travel" width="640">
</p>

<p align="center"><b>One map of electric car chargers in Sri Lanka, whichever company runs them.</b></p>

<p align="center">
  <img src="https://img.shields.io/badge/licence-all%20rights%20reserved-b3151b" alt="Licence: all rights reserved">
  <img src="https://img.shields.io/badge/status-educational%20project-00102a" alt="Status: educational project">
</p>

> [!IMPORTANT]
> **This is not open source.** You may not clone, use, change, share or republish this project, its name or its logo without written permission. See [Licence](#licence).

**Open the map: [ev.eesara.com](https://ev.eesara.com)** · free, no account needed

## What it does

Each charging company in Sri Lanka has its own app or website. PlanMyEvTrip brings their locations together, so a driver can answer one question quickly: **where can I charge my car near here?**

- **559 locations** (December 2026) from GreenEV, chargeNET, VOLT Charge, REcharge LK and others.
- **Search** by town, place or charger name, or use your location. The nearest chargers come first.
- **Live status** (available, in use or offline) for the 110 VOLT Charge locations. The other brands do not share it, and the app says so.
- **Reports from drivers** on every charger: working, not working, closed or blocked, not there, or a tip. Two different people make a red warning; a newer "Working" report clears it.
- **My car:** choose your model or its sockets. The app then shows what fits, what needs an adapter and what is not known.
- **Filters** for fast or normal charging, power, brand and "available now".
- **Places nearby:** food, toilets, shops, cash and hotels within 1 km of a charger.
- **Directions** open in Google Maps, or Apple Maps if you choose it.
- **Install** it on a phone or computer from the browser. It then opens like an app and updates by itself.
- **Share** any charger as a map link.
- **Trip planner (testing):** chargers along a route, the extra driving time to each, and the longest stretch without one.

<p align="center">
  <img src="docs/screenshots/phone-home.png" alt="Phone screen with the map and a list of chargers" width="195">
  <img src="docs/screenshots/phone-nearest.png" alt="Nearest chargers to Kandy" width="195">
  <img src="docs/screenshots/phone-charger.png" alt="One charger, available now, with directions" width="195">
  <img src="docs/screenshots/phone-car.png" alt="Choosing a car and its sockets" width="195">
</p>
<p align="center"><img src="docs/screenshots/desktop.png" alt="The same app on a computer screen" width="800"></p>

## Honest by design

- A live status expires after 5 minutes. An old "available" is never shown as current.
- Missing details appear as "not known". Nothing is guessed.
- Every charger shows where its information came from.
- Chargers from different companies are never merged into one.

Always check with the operator before you depend on a charger.

## How it works

```mermaid
flowchart LR
  A[Operators' lists and open data] -->|Python importer, run by hand| B[(stations.json)]
  V[VOLT Charge live status] -->|at most once a minute| S
  O[OpenStreetMap services: places and routes] --> S
  B --> S[Spring Boot server]
  S --> P[React app on phone or computer]
```

| Part | Folder | Built with |
|---|---|---|
| App | `frontend/` | React, TypeScript, Vite, MapLibre |
| Server | `backend/` | Java 21, Spring Boot, H2 database (optional sign-in) |
| Importer | `tools/` | Python |
| Data and sources | `data/` | JSON and CSV |
| Design notes | `docs/` | [Architecture](docs/02-architecture-and-database.md), [plan and risks](docs/03-plan-and-risks.md), [hosting](docs/04-hosting.md) |

No API key is needed. Your chosen car stays in your browser. Place names you type, and the start and end of a trip, are sent to the OpenStreetMap-based services listed in the [notices](THIRD-PARTY-NOTICES.md).

**Accounts.** There are none: the site is open to everyone and does not track who uses it. The server also has an optional invitation-only sign-in, which is switched off.

## Running it (owner and people with permission)

You need Java 21, Maven, Python 3 and Node.js. Operators' lists are not stored in Git, so a fresh copy of this repository does not build on its own.

```sh
./start.sh            # opens at http://localhost:8080, on this computer only
./start.sh --phone    # also opens on phones on the same Wi-Fi
```

| Task | Command |
|---|---|
| Update the operators' lists | `python3 tools/build_stations.py --refresh` |
| Test the server | `mvn -f backend/pom.xml test` |
| Test the app | `npm --prefix frontend test` |

To add a charger yourself, press and hold (or right-click) the map and follow the instructions there.

## About

Project by **Eesara Megasooriya** · [www.eesara.com](https://www.eesara.com)

An independent educational project, not connected with any charging company.

## Licence

**Copyright © 2026 Eesara Megasooriya. All rights reserved.**

You may not copy, clone, use, change, distribute, sell or republish this project, in whole or in part. The PlanMyEvTrip name and logo may not be used either. Read the full terms in [LICENSE](LICENSE).

Map data, charger data and software libraries from other people keep their own licences, listed in [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
