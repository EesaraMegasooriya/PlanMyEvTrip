# Provider discovery matrix

> **Private educational use:** the statuses and approvals below describe a public launch. ChargeLK and the Hub are skipped. For what applies now, see the [plan](03-plan-and-risks.md).

Checked 26 December 2026. "Confirmed" means read in the provider's own documentation or seen in its response. No API keys were used, so no authenticated response has been tested.

## Summary

| Source | Access | Authentication | Sri Lanka coverage | Live status | Licence to republish | Limits | Integration status |
|---|---|---|---|---|---|---|---|
| **ChargeLK** | REST, documented, OpenAPI file | Bearer key, issued by email | Its own chargers only; number unknown | Yes, per charger, timestamped | Not stated: ask | 60 requests/min per key | Awaiting key and permission |
| **EV Charger Hub** | OCPI 2.2.1; hub pushes to us | Token A after company approval | Partners named: VOLT Charge only | Depends on partner | Hub Agreement: not yet reviewed | Not stated | Awaiting approval; read access unconfirmed |
| **Open Charge Map** | GitHub export, or REST `/v3/poi` and `/v3/referencedata` | None for the export; free key for REST | **64** in the export (measured) | No reliable live feed | Mixed, set per record; `opendata=true` filters to open data | No number published; excessive use is banned | Ready through the export |
| **OpenStreetMap** | Daily Geofabrik extract | None | **67** (measured) | No | ODbL, share-alike | See Overpass note below | Technically ready; licence decision needed |
| **PUCSL map** | Public Google My Map, KML export | None | **31** entries (measured) | No | Not stated: ask | n/a | Awaiting permission |
| **GreenEV** | Website locations page | n/a | 158 (third-party count) | Not checked | Ask | n/a | No public API found |
| **VOLT Charge** | Possibly through the Hub | n/a | 103 (third-party count) | Not checked | Ask | n/a | No public API found |
| **chargeNET** | Website network map | n/a | 100 (third-party count) | Not checked | Ask | n/a | No public API found |
| **eMotion** (terms also cover LECO Charging) | Website map with live status | n/a | 30 (third-party); site says "40+ chargers" | Shown on its own site | **Terms forbid** reuse without written consent | n/a | Needs written consent |
| **EVCircle** | Website map | n/a | 3 (third-party); site says "2+" | Not checked | Ask | n/a | No public API found |
| **SLAM Power** (not in the brief) | On the PUCSL map | n/a | 12 (third-party count) | Not checked | Ask | n/a | Contact |
| **VEDRIVE, DIMO EVO, REcharge LK, Lanka EV Plus, LECO** | n/a | n/a | VEDRIVE 1, LECO 3 (third-party); others unknown | Unknown | Ask | n/a | No API documentation found |
| **ChargingKoheda** | Website | n/a | 496 locations | No, by policy | OSM-derived part ODbL on request; rest: ask | n/a | Propose a partnership |

Third-party counts are ChargingKoheda's published figures (data dated 9 December 2026), not our own counts. For the operators, "no public API found" means a home page check and a web search, not confirmation that none exists.

## Corrections to the brief

1. **ChargeLK is an operator, not an aggregator.** Its docs describe "where our chargers are". It is a good live feed for one network.
2. **The Hub documents no way to list partner locations.** Its API lets a partner push its own locations and read those back. Receiving others' locations means running a public OCPI receiver that the Hub pushes to. Its public directory currently shows 0 approved community locations.
3. **Do not sync from the public Overpass server.** Its operators strongly discourage use by apps that only consume OSM data, and say commercial use breaks the policy in nearly all cases. The daily Geofabrik extract for Sri Lanka (138 MB) replaces it.
4. **OCPI status belongs to the EVSE, not the connector.** ChargeLK also reports per charger. We show status on each connector but record which level the source reported.
5. **A similar product already exists.** ChargingKoheda lists 496 locations in 24 of 25 districts. It has no live status or prices. A map alone will not set us apart; live status, vehicle fit, trip planning and faster corrections can.

## Provider details

### ChargeLK
- `GET /stations` filters: `near`, `radius_km`, `city`, `status`, `connector`, `page`, `per_page` (maximum 200). Also `GET /stations/{id}` and `GET /chargers/{id}`.
- Fields: name, address, city, coordinates, opening hours, amenities, charger status, `status_checked_at`, connector type/current/count, power, price in LKR, planned outage.
- A request without a key returns 401, so the endpoint exists.

| ChargeLK status | Ours | Reason |
|---|---|---|
| available | AVAILABLE | |
| occupied | CHARGING | Also covers "plugged in"; raw value is kept |
| offline | UNKNOWN | Their docs say to treat it as unknown, not broken |
| faulted | OUTOFORDER | |
| maintenance | INOPERATIVE | |

- **Ask:** station count, permission to store and display, permission to show live status and price, required attribution.

### EV Charger Hub
- Onboarding: sign up, submit company registration, choose a role, wait for admin approval, receive Token A, complete the handshake.
- The starter kit is MIT-licensed Node code with receivers for locations, sessions, CDRs and tokens. We would build only the credentials and locations receivers, in Spring.
- **Ask:** does an eMSP or hub user receive every partner's locations? May they be shown to the public? Is PUCSL registration required first? Which operators are live?

### Open Charge Map
- Send the key as `X-API-Key`, plus a custom user agent. Requests without a key return 403.
- User-contributed data is CC BY 4.0. Imported data keeps its original owner's licence.
- The data provider and licence must be visible to end users.

### OpenStreetMap
- One query returned 67 nodes and no ways or relations. Only 21 have a name and 24 an operator. 32 were last edited in 2016. 10 are Ather sites for two-wheelers.
- Using it has licence consequences for the whole map: see "Before going public" in the [plan](03-plan-and-risks.md).

### PUCSL
- The map groups are SLAM, ChargeNet, LECO and one guest house. Fields include address, coordinates, connectors, power, hours, payment methods and public/private.
- It also contains phone numbers and email addresses. Import only operator hotlines, never personal contacts.
- It covers a small part of the network, so absence from it does not mean a station is unlicensed.
- The website failed with a database error several times during this check. Do not depend on it at run time.

**The Code of Practice supports our requests to operators** (April 2025):

| Clause | Requirement on operators |
|---|---|
| 3.3.15 | Offer an API for third-party applications, such as navigation, to access real-time data |
| 8.3 | Publish location, connector types and amenities on a website and/or app |
| 8.4 | Make real-time availability accessible to the public through a common website and/or app |

This is leverage for asking. It is not permission to copy an operator's data.

## What needs registration or approval

| Action | Who acts | What it needs |
|---|---|---|
| Open Charge Map key | You | Free account and app registration |
| ChargeLK key | You | Email to hello@cmstechnosolutions.com with product name, data use and contact |
| Ask PUCSL whether we must register, and for its station list | You | Letter or email to info@pucsl.gov.lk |
| GreenEV, VOLT Charge, chargeNET data | You | Written permission from each |
| EV Charger Hub | You | Company registration, then admin approval |
| Remaining operators and ChargingKoheda | You | Written permission from each |

## Still unverified

- Every provider's real data quality and authenticated behaviour.
- Operator counts, which are third-party figures.
- ChargeLK's station count and redistribution terms.
- The Hub's agreement, active partners and subscription rules.
- Whether operators actually follow Code of Practice clause 3.3.15.

## Sources

[ChargeLK API](https://chargelk.com/developers) · [EV Charger Hub API](https://evchargerhub.lk/docs) · [Hub directory](https://evchargerhub.lk/locations) · [OCPI starter kit](https://github.com/Volt-Charge/vc-ocpi-starter) · [Open Charge Map terms](https://openchargemap.org/develop/) · [Open Charge Map API spec](https://github.com/openchargemap/ocm-docs) · [Overpass usage policy](https://wiki.openstreetmap.org/wiki/Overpass_API) · [Geofabrik Sri Lanka](https://download.geofabrik.de/asia/sri-lanka.html) · [PUCSL EV framework and map](https://www.pucsl.gov.lk/ev-charging-regulations/) · [PUCSL Code of Practice](https://www.pucsl.gov.lk/wp-content/uploads/2025/04/Code-of-Practise-for-CPO_April-2025-1.pdf) · [PUCSL EMSP framework](https://www.pucsl.gov.lk/emobility-service-provide-registration-framework/) · [eMotion terms](https://emotion.lk/terms-of-service) · [ChargingKoheda sources](https://chargingkoheda.lk/about)
