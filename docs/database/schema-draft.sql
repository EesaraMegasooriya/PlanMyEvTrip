-- PlanMyEVTrip: draft schema for review. Becomes Flyway migration V1 after approval.
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TYPE evse_status AS ENUM
  ('AVAILABLE','CHARGING','RESERVED','BLOCKED','INOPERATIVE','OUTOFORDER','UNKNOWN');

-- ---------- reference data ----------
CREATE TABLE countries (
  code        char(2) PRIMARY KEY,               -- ISO 3166-1; adding a country is a row, not a redesign
  name        text NOT NULL,
  currency    char(3) NOT NULL,
  timezone    text NOT NULL,
  boundary    geography(MultiPolygon,4326)       -- import validation: is the point in the country?
);

CREATE TABLE operators (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  country_code  char(2) NOT NULL REFERENCES countries,
  name          text NOT NULL,
  website_url   text,
  app_ios_url   text,
  app_android_url text,
  hotline       text,
  regulator_ref text,                            -- PUCSL exemption certificate number, if known
  UNIQUE (country_code, name)
);
CREATE TABLE operator_aliases (                  -- "chargeNET Plus", "Charge Net" -> chargeNET
  alias_normalized text PRIMARY KEY,
  operator_id      uuid NOT NULL REFERENCES operators ON DELETE CASCADE
);

CREATE TABLE connector_types (
  code     text PRIMARY KEY,                     -- CCS2, CHADEMO, GBT_DC, GBT_AC, TYPE2, TYPE1, ...
  name     text NOT NULL,
  current_type text NOT NULL CHECK (current_type IN ('AC','DC','UNKNOWN'))
);

-- ---------- sources and synchronisation ----------
CREATE TABLE data_sources (
  id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  code             text NOT NULL UNIQUE,         -- matches the adapter's registered code
  name             text NOT NULL,
  country_code     char(2) REFERENCES countries, -- NULL = multi-country
  kind             text NOT NULL CHECK (kind IN ('REST','OCPI','FILE','OSM_EXTRACT','COMMUNITY','MANUAL')),
  integration_status text NOT NULL DEFAULT 'AWAITING_CREDENTIALS'
                   CHECK (integration_status IN ('ACTIVE','AWAITING_CREDENTIALS','AWAITING_PERMISSION','DISABLED')),
  enabled          boolean NOT NULL DEFAULT false,
  trust_rank       smallint NOT NULL DEFAULT 50, -- higher wins when sources disagree on a field
  -- licence gate: ingesting a source and publishing it are separate decisions
  licence_name     text,
  licence_url      text,
  attribution_html text,
  share_alike      boolean NOT NULL DEFAULT false,
  may_publish_static boolean NOT NULL DEFAULT false,
  may_publish_live boolean NOT NULL DEFAULT false,
  permission_evidence text,                      -- where the written permission is filed
  sync_cron        text,
  status_ttl_seconds integer CHECK (status_ttl_seconds > 0),
  credential_ref   text,                         -- NAME of the secret, never the secret
  config           jsonb NOT NULL DEFAULT '{}',
  CHECK (NOT (may_publish_static OR may_publish_live) OR licence_name IS NOT NULL)
);

CREATE TABLE connector_type_aliases (            -- provider identifier -> canonical type
  source_id    uuid NOT NULL REFERENCES data_sources ON DELETE CASCADE,
  external_id  text NOT NULL,
  connector_type_code text NOT NULL REFERENCES connector_types,
  PRIMARY KEY (source_id, external_id)
);

CREATE TABLE source_sync_logs (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id    uuid NOT NULL REFERENCES data_sources,
  trigger_type text NOT NULL CHECK (trigger_type IN ('SCHEDULED','MANUAL','PUSH','FILE_IMPORT')),
  started_at   timestamptz NOT NULL DEFAULT now(),
  finished_at  timestamptz,
  outcome      text NOT NULL DEFAULT 'RUNNING' CHECK (outcome IN ('RUNNING','SUCCESS','PARTIAL','FAILED')),
  is_full_snapshot boolean NOT NULL DEFAULT false, -- only full successes may count records as missing
  fetched int NOT NULL DEFAULT 0, created int NOT NULL DEFAULT 0, updated int NOT NULL DEFAULT 0,
  unchanged int NOT NULL DEFAULT 0, rejected int NOT NULL DEFAULT 0,
  error_summary text,
  CHECK (outcome = 'SUCCESS' OR NOT is_full_snapshot)
);
CREATE INDEX ON source_sync_logs (source_id, started_at DESC);
CREATE UNIQUE INDEX one_running_sync_per_source ON source_sync_logs (source_id) WHERE outcome = 'RUNNING';

-- ---------- users (admins first; public accounts are optional) ----------
CREATE TABLE users (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  email         text NOT NULL,
  password_hash text NOT NULL,
  role          text NOT NULL CHECK (role IN ('USER','MODERATOR','ADMIN')),
  enabled       boolean NOT NULL DEFAULT true,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX users_email_uq ON users (lower(email));

-- ---------- canonical stations ----------
CREATE TABLE charging_stations (
  id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  country_code   char(2) NOT NULL REFERENCES countries,
  operator_id    uuid REFERENCES operators,
  name           text NOT NULL,
  address        text, city text, district text,
  location       geography(Point,4326) NOT NULL,
  access_type    text NOT NULL DEFAULT 'UNKNOWN' CHECK (access_type IN ('PUBLIC','CUSTOMERS','RESTRICTED','PRIVATE','UNKNOWN')),
  opening_hours  jsonb,
  lifecycle      text NOT NULL DEFAULT 'ACTIVE' CHECK (lifecycle IN ('ACTIVE','PLANNED','CLOSED','MERGED','HIDDEN')),
  merged_into_id uuid REFERENCES charging_stations, -- old links and favourites keep resolving
  verification_status text NOT NULL DEFAULT 'UNVERIFIED'
                 CHECK (verification_status IN ('UNVERIFIED','SOURCE_CONFIRMED','ADMIN_VERIFIED','NEEDS_REVIEW')),
  confidence     numeric(4,3) NOT NULL DEFAULT 0 CHECK (confidence BETWEEN 0 AND 1),
  field_provenance jsonb NOT NULL DEFAULT '{}',  -- {"name": "<source_station_record id>", ...}
  is_demo        boolean NOT NULL DEFAULT false,
  last_synced_at timestamptz,
  last_verified_at timestamptz,
  created_at     timestamptz NOT NULL DEFAULT now(),
  updated_at     timestamptz NOT NULL DEFAULT now(),
  version        bigint NOT NULL DEFAULT 0,
  CHECK ((lifecycle = 'MERGED') = (merged_into_id IS NOT NULL)),
  CHECK (merged_into_id IS DISTINCT FROM id)
);
CREATE INDEX stations_location_gix ON charging_stations USING gist (location);
CREATE INDEX stations_name_trgm ON charging_stations USING gin (name gin_trgm_ops);
CREATE INDEX stations_operator_ix ON charging_stations (operator_id);
CREATE INDEX stations_area_ix ON charging_stations (country_code, district, city);

-- ---------- original source records (never rewritten by a merge) ----------
CREATE TABLE source_station_records (
  id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id      uuid NOT NULL REFERENCES data_sources,
  external_id    text NOT NULL,
  raw_payload    jsonb NOT NULL,
  payload_hash   bytea NOT NULL,
  normalized     jsonb NOT NULL,
  location       geography(Point,4326),
  record_licence text,                           -- per-record: Open Charge Map licences vary by provider
  record_attribution text,
  source_updated_at timestamptz,
  first_seen_at  timestamptz NOT NULL DEFAULT now(),
  last_seen_at   timestamptz NOT NULL DEFAULT now(),
  consecutive_misses int NOT NULL DEFAULT 0,     -- reaching the limit raises a review; it never deletes
  UNIQUE (source_id, external_id)
);
CREATE INDEX ssr_location_gix ON source_station_records USING gist (location);
CREATE TABLE source_station_record_versions (    -- history of what the source said
  record_id    uuid NOT NULL REFERENCES source_station_records ON DELETE CASCADE,
  observed_at  timestamptz NOT NULL DEFAULT now(),
  raw_payload  jsonb NOT NULL,
  sync_log_id  uuid REFERENCES source_sync_logs,
  PRIMARY KEY (record_id, observed_at)
);

-- ---------- matching, merging, unmerging ----------
CREATE TABLE merge_events (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  surviving_station_id uuid NOT NULL REFERENCES charging_stations,
  absorbed_station_id  uuid NOT NULL REFERENCES charging_stations,
  moved_record_ids uuid[] NOT NULL,              -- exactly what an unmerge must move back
  reason       text NOT NULL,
  merged_by    uuid REFERENCES users,            -- NULL = exact-identifier rule
  merged_at    timestamptz NOT NULL DEFAULT now(),
  reverted_by  uuid REFERENCES users,
  reverted_at  timestamptz,
  CHECK (surviving_station_id <> absorbed_station_id)
);
CREATE TABLE station_source_links (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  station_id  uuid NOT NULL REFERENCES charging_stations,
  record_id   uuid NOT NULL REFERENCES source_station_records,
  link_reason text NOT NULL,
  linked_at   timestamptz NOT NULL DEFAULT now(),
  unlinked_at timestamptz
);
CREATE UNIQUE INDEX one_active_link_per_record ON station_source_links (record_id) WHERE unlinked_at IS NULL;
CREATE INDEX links_station_ix ON station_source_links (station_id) WHERE unlinked_at IS NULL;

CREATE TABLE duplicate_candidates (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  station_a_id uuid NOT NULL REFERENCES charging_stations,
  station_b_id uuid NOT NULL REFERENCES charging_stations,
  score        numeric(4,3) NOT NULL CHECK (score BETWEEN 0 AND 1),
  signals      jsonb NOT NULL,                   -- why: distance, name, address, operator, connectors
  state        text NOT NULL DEFAULT 'OPEN' CHECK (state IN ('OPEN','MERGED','NOT_DUPLICATE')),
  decided_by   uuid REFERENCES users,
  decided_at   timestamptz,
  created_at   timestamptz NOT NULL DEFAULT now(),
  CHECK (station_a_id < station_b_id),
  UNIQUE (station_a_id, station_b_id)            -- a rejected pair stays rejected
);

-- ---------- equipment ----------
CREATE TABLE charging_units (                    -- one row = one EVSE (serves one vehicle at a time)
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  station_id  uuid NOT NULL REFERENCES charging_stations ON DELETE CASCADE,
  record_id   uuid REFERENCES source_station_records,
  external_id text,
  label       text,
  UNIQUE (record_id, external_id)
);
CREATE INDEX ON charging_units (station_id);
CREATE TABLE connectors (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  unit_id     uuid NOT NULL REFERENCES charging_units ON DELETE CASCADE,
  external_id text,
  connector_type_code text REFERENCES connector_types, -- NULL = source did not say
  raw_type    text,
  current_type text NOT NULL DEFAULT 'UNKNOWN' CHECK (current_type IN ('AC','DC','UNKNOWN')),
  max_power_kw numeric(6,1) CHECK (max_power_kw > 0 AND max_power_kw <= 1000),
  tethered    boolean,
  price       jsonb,                             -- shown only with a source and an observation time
  price_observed_at timestamptz
);
CREATE INDEX ON connectors (unit_id);
CREATE INDEX ON connectors (connector_type_code, max_power_kw);

-- ---------- live availability ----------
CREATE TABLE connector_live_status (             -- latest reading; expiry is applied on read
  connector_id uuid PRIMARY KEY REFERENCES connectors ON DELETE CASCADE,
  source_id    uuid NOT NULL REFERENCES data_sources,
  status       evse_status NOT NULL,
  raw_status   text NOT NULL,
  scope        text NOT NULL CHECK (scope IN ('CONNECTOR','EVSE')), -- granularity the source really gave
  observed_at  timestamptz NOT NULL,             -- the source's clock, not ours
  received_at  timestamptz NOT NULL DEFAULT now(),
  expires_at   timestamptz NOT NULL,
  CHECK (expires_at > observed_at)
);
CREATE VIEW connector_current_status AS
SELECT c.id AS connector_id,
       CASE WHEN l.expires_at > now() AND s.may_publish_live THEN l.status ELSE 'UNKNOWN'::evse_status END AS status,
       CASE WHEN l.connector_id IS NULL OR NOT s.may_publish_live THEN 'NOT_PROVIDED'
            WHEN l.expires_at <= now() THEN 'EXPIRED' ELSE 'FRESH' END AS freshness,
       CASE WHEN s.may_publish_live THEN l.observed_at END AS observed_at
FROM connectors c
LEFT JOIN connector_live_status l ON l.connector_id = c.id
LEFT JOIN data_sources s ON s.id = l.source_id;

CREATE TABLE station_status_history (            -- partition by month when a live feed goes in
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  connector_id uuid NOT NULL REFERENCES connectors ON DELETE CASCADE,
  source_id    uuid NOT NULL REFERENCES data_sources,
  status       evse_status NOT NULL,
  observed_at  timestamptz NOT NULL
);
CREATE INDEX ON station_status_history (connector_id, observed_at DESC);

-- ---------- station extras, verification, reports ----------
CREATE TABLE station_amenities (
  station_id uuid NOT NULL REFERENCES charging_stations ON DELETE CASCADE,
  amenity    text NOT NULL,
  record_id  uuid REFERENCES source_station_records,
  PRIMARY KEY (station_id, amenity)
);
CREATE TABLE station_verifications (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  station_id  uuid NOT NULL REFERENCES charging_stations ON DELETE CASCADE,
  method      text NOT NULL CHECK (method IN ('SITE_VISIT','OPERATOR_CONFIRMED','REGULATOR_LIST','PHOTO','DESK_CHECK')),
  result      text NOT NULL CHECK (result IN ('CONFIRMED','CORRECTED','NOT_FOUND','CLOSED')),
  notes       text,
  verified_by uuid NOT NULL REFERENCES users,
  verified_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON station_verifications (station_id, verified_at DESC);
CREATE TABLE station_reports (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  station_id  uuid REFERENCES charging_stations,  -- NULL only for a missing station
  report_type text NOT NULL CHECK (report_type IN ('MISSING_STATION','WRONG_LOCATION','CLOSED','CONNECTOR_CHANGE','OTHER')),
  details     jsonb NOT NULL,
  proposed_location geography(Point,4326),
  contact_email text,                            -- optional; erased when the report is closed
  licence_accepted_at timestamptz NOT NULL,      -- contributor agreed to the contribution terms
  state       text NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','APPROVED','REJECTED','DUPLICATE')),
  reviewed_by uuid REFERENCES users,
  reviewed_at timestamptz,
  created_at  timestamptz NOT NULL DEFAULT now(),
  CHECK (station_id IS NOT NULL OR report_type = 'MISSING_STATION')
);
CREATE INDEX ON station_reports (state, created_at);
CREATE TABLE station_images (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  station_id  uuid REFERENCES charging_stations ON DELETE CASCADE,
  report_id   uuid REFERENCES station_reports ON DELETE CASCADE,
  storage_key text NOT NULL,
  licence     text NOT NULL,
  attribution text,
  approved    boolean NOT NULL DEFAULT false,
  created_at  timestamptz NOT NULL DEFAULT now(),
  CHECK (station_id IS NOT NULL OR report_id IS NOT NULL)
);

-- ---------- vehicles and favourites ----------
CREATE TABLE vehicles (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  make        text NOT NULL, model text NOT NULL, variant text NOT NULL DEFAULT '',
  market      text NOT NULL,                     -- JDM Leaf (Type 1 + CHAdeMO) differs from a UK Leaf
  year_from   smallint NOT NULL, year_to smallint,
  usable_battery_kwh numeric(5,1), rated_range_km smallint,
  max_ac_kw   numeric(5,1), max_dc_kw numeric(5,1),
  data_source text NOT NULL,                     -- citation for the specification
  CHECK (year_to IS NULL OR year_to >= year_from),
  UNIQUE (make, model, variant, market, year_from)
);
CREATE TABLE vehicle_connectors (
  vehicle_id  uuid NOT NULL REFERENCES vehicles ON DELETE CASCADE,
  connector_type_code text NOT NULL REFERENCES connector_types,
  via_adapter boolean NOT NULL DEFAULT false,
  PRIMARY KEY (vehicle_id, connector_type_code)
);
CREATE TABLE favourites (
  user_id     uuid NOT NULL REFERENCES users ON DELETE CASCADE,
  station_id  uuid NOT NULL REFERENCES charging_stations,
  created_at  timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, station_id)
);

-- ---------- admin audit ----------
CREATE TABLE admin_audit_log (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  actor_id uuid REFERENCES users, action text NOT NULL,
  entity_type text NOT NULL, entity_id uuid,
  before_state jsonb, after_state jsonb,
  at timestamptz NOT NULL DEFAULT now()
);
