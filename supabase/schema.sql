-- Hunter Km: tablas para compartir viajes y recargas entre los dos celulares.
-- Pégalo en Supabase > SQL Editor > New query > Run.
--
-- Seguridad: la app usa la clave "anon" (pública). Cada fila guarda un car_code
-- y las políticas solo dejan ver o escribir filas cuyo car_code coincide con el
-- header x-car-code que manda la app. Elige un código largo y difícil de adivinar
-- (por ejemplo "hunter-" + 10 letras al azar) y ponlo igual en ambos celulares.

create table if not exists public.trips (
  id          text primary key,
  car_code    text   not null,
  driver      text   not null,
  started_at  bigint not null,          -- epoch ms
  ended_at    bigint,
  km          double precision not null default 0,
  source      text   not null default 'manual',
  discarded   boolean not null default false,
  odo_start   integer,
  odo_end     integer,
  updated_at  bigint not null
);

create table if not exists public.refuels (
  id               text primary key,
  car_code         text   not null,
  payer            text   not null,
  at               bigint not null,     -- epoch ms
  soles            double precision not null,
  autonomy_before  integer,
  autonomy_after   integer,
  odometer         integer,
  note             text,
  deleted          boolean not null default false,
  updated_at       bigint not null
);

create index if not exists trips_car_started on public.trips (car_code, started_at);
create index if not exists refuels_car_at on public.refuels (car_code, at);

-- Código que manda la app en el header x-car-code
create or replace function public.request_car_code() returns text
language sql stable as $$
  select coalesce(current_setting('request.headers', true)::json ->> 'x-car-code', '')
$$;

alter table public.trips   enable row level security;
alter table public.refuels enable row level security;

drop policy if exists trips_by_code on public.trips;
create policy trips_by_code on public.trips
  for all to anon
  using (car_code = public.request_car_code() and length(car_code) >= 6)
  with check (car_code = public.request_car_code() and length(car_code) >= 6);

drop policy if exists refuels_by_code on public.refuels;
create policy refuels_by_code on public.refuels
  for all to anon
  using (car_code = public.request_car_code() and length(car_code) >= 6)
  with check (car_code = public.request_car_code() and length(car_code) >= 6);

grant select, insert, update on public.trips, public.refuels to anon;
