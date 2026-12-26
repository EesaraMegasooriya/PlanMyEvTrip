create table if not exists account (
  id bigint generated always as identity primary key,
  username varchar(40) not null unique,
  password_hash varchar(200),
  role varchar(10) not null,
  enabled boolean not null default true,
  created_at timestamp with time zone not null default current_timestamp,
  last_seen timestamp with time zone,
  invite_hash varchar(64) unique,
  invite_expires timestamp with time zone
);
create table if not exists activity (
  account_id bigint not null references account(id) on delete cascade,
  on_day date not null,
  kind varchar(20) not null,
  item varchar(40) not null,
  times int not null,
  primary key (account_id, on_day, kind, item)
);
create table if not exists report (
  id bigint generated always as identity primary key,
  station_id varchar(20) not null,
  kind varchar(10) not null,
  note varchar(400) not null,
  created_at timestamp with time zone not null,
  device varchar(64) not null,
  who varchar(64) not null,
  shown varchar(10) not null default 'YES'
);
create index if not exists report_station on report (station_id, created_at);
create table if not exists report_flag (
  report_id bigint not null references report(id) on delete cascade,
  who varchar(64) not null,
  primary key (report_id, who)
);
