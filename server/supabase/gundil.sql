-- Gundil Life Tracking: database for Supabase.
-- Run all of this file once in the Supabase dashboard: SQL Editor > New query > paste > Run.
-- Safe to run again (for example after an app update that changes this file).
--
-- Tables: circles, members (one row per circle and user, also the live location),
-- places, alerts, messages, drives, activity, history.
-- Row level security: you see only the circles you are a member of.
-- Circle create, join and leave go through the functions create_circle, join_circle, leave_circle.
-- Times are milliseconds since 1970 (bigint), as in the app.

create table if not exists public.circles (
  id uuid primary key default gen_random_uuid(),
  name text not null check (length(name) between 1 and 60),
  invite_code text not null unique,
  owner uuid not null references auth.users (id) on delete cascade,
  created_at bigint not null default (extract(epoch from now()) * 1000)::bigint
);

create table if not exists public.members (
  circle_id uuid not null references public.circles (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  name text not null default '' check (length(name) <= 60),
  lat double precision not null default 0,
  lng double precision not null default 0,
  accuracy double precision not null default 0,
  speed_mps double precision not null default 0,
  battery integer not null default -1,
  charging boolean not null default false,
  sharing boolean not null default true,
  updated_at bigint not null default 0,
  moving text not null default '' check (length(moving) <= 20),
  trail jsonb not null default '[]'::jsonb check (jsonb_typeof(trail) = 'array' and jsonb_array_length(trail) <= 200),
  primary key (circle_id, user_id)
);
create index if not exists members_user_idx on public.members (user_id);

create table if not exists public.places (
  id uuid primary key default gen_random_uuid(),
  circle_id uuid not null references public.circles (id) on delete cascade,
  name text not null check (length(name) between 1 and 60),
  lat double precision not null,
  lng double precision not null,
  radius_m double precision not null default 150 check (radius_m between 10 and 5000)
);
create index if not exists places_circle_idx on public.places (circle_id);

create table if not exists public.alerts (
  id uuid primary key default gen_random_uuid(),
  circle_id uuid not null references public.circles (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  type text not null check (length(type) <= 20),
  message text not null check (length(message) <= 500),
  from_name text not null default '',
  created_at bigint not null,
  lat double precision,
  lng double precision,
  place_id text
);
create index if not exists alerts_circle_idx on public.alerts (circle_id, created_at desc);

create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  circle_id uuid not null references public.circles (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  text text not null check (length(text) between 1 and 2000),
  from_name text not null default '',
  created_at bigint not null
);
create index if not exists messages_circle_idx on public.messages (circle_id, created_at desc);

create table if not exists public.drives (
  id uuid primary key default gen_random_uuid(),
  circle_id uuid not null references public.circles (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  name text not null default '',
  start_at bigint not null,
  end_at bigint not null,
  distance_km double precision not null default 0,
  max_kmh double precision not null default 0
);
create index if not exists drives_circle_idx on public.drives (circle_id, end_at desc);

create table if not exists public.activity (
  id uuid primary key default gen_random_uuid(),
  circle_id uuid not null references public.circles (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  name text not null default '',
  kind text not null check (kind in ('STAY', 'WALK', 'DRIVE')),
  start_at bigint not null,
  end_at bigint not null,
  lat double precision not null default 0,
  lng double precision not null default 0,
  place_name text not null default '',
  distance_m double precision not null default 0,
  max_kmh double precision not null default 0,
  path jsonb not null default '[]'::jsonb check (jsonb_typeof(path) = 'array' and jsonb_array_length(path) <= 600),
  speeding jsonb not null default '[]'::jsonb check (jsonb_typeof(speeding) = 'array' and jsonb_array_length(speeding) <= 200)
);
create index if not exists activity_circle_idx on public.activity (circle_id, end_at desc);

create table if not exists public.history (
  id bigint generated always as identity primary key,
  circle_id uuid not null references public.circles (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  lat double precision not null,
  lng double precision not null,
  time bigint not null
);
create index if not exists history_idx on public.history (circle_id, user_id, time);

-- Membership check for the rules. Security definer, so the rule on members does not call itself.
create or replace function public.is_member(cid uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.members m where m.circle_id = cid and m.user_id = auth.uid());
$$;

-- Rules ------------------------------------------------------------------------------------------
alter table public.circles enable row level security;
alter table public.members enable row level security;
alter table public.places enable row level security;
alter table public.alerts enable row level security;
alter table public.messages enable row level security;
alter table public.drives enable row level security;
alter table public.activity enable row level security;
alter table public.history enable row level security;

revoke all on public.circles, public.members, public.places, public.alerts, public.messages,
  public.drives, public.activity, public.history from anon;

drop policy if exists circles_read on public.circles;
create policy circles_read on public.circles for select to authenticated using (public.is_member(id));
drop policy if exists circles_delete on public.circles;
create policy circles_delete on public.circles for delete to authenticated using (owner = auth.uid());

drop policy if exists members_read on public.members;
create policy members_read on public.members for select to authenticated using (public.is_member(circle_id));
-- Your own row only (your location). Rows are made by create_circle and join_circle.
drop policy if exists members_update on public.members;
create policy members_update on public.members for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid() and public.is_member(circle_id));

drop policy if exists places_all on public.places;
create policy places_all on public.places for all to authenticated
  using (public.is_member(circle_id)) with check (public.is_member(circle_id));

-- alerts, messages, drives, activity, history: members read; you add and delete your own.
do $$
declare t text;
begin
  foreach t in array array['alerts', 'messages', 'drives', 'activity', 'history'] loop
    execute format('drop policy if exists %1$s_read on public.%1$s', t);
    execute format('create policy %1$s_read on public.%1$s for select to authenticated using (public.is_member(circle_id))', t);
    execute format('drop policy if exists %1$s_add on public.%1$s', t);
    execute format('create policy %1$s_add on public.%1$s for insert to authenticated with check (user_id = auth.uid() and public.is_member(circle_id))', t);
    execute format('drop policy if exists %1$s_delete on public.%1$s', t);
    execute format('create policy %1$s_delete on public.%1$s for delete to authenticated using (user_id = auth.uid())', t);
  end loop;
end $$;

-- Functions for circles ----------------------------------------------------------------------------
create or replace function public.gundil_circle_json(c public.circles) returns json
language sql stable security definer set search_path = public as $$
  select json_build_object('id', c.id, 'name', c.name, 'invite_code', c.invite_code, 'owner', c.owner,
    'members', coalesce((select json_agg(json_build_object('user_id', m.user_id)) from public.members m where m.circle_id = c.id), '[]'::json));
$$;
revoke all on function public.gundil_circle_json(public.circles) from public, anon, authenticated;

create or replace function public.gundil_my_name() returns text
language sql stable security definer set search_path = public as $$
  select left(coalesce(nullif(u.raw_user_meta_data ->> 'name', ''), split_part(u.email, '@', 1), 'Me'), 60)
  from auth.users u where u.id = auth.uid();
$$;
revoke all on function public.gundil_my_name() from public, anon, authenticated;

create or replace function public.create_circle(p_name text) returns json
language plpgsql security definer set search_path = public as $$
declare
  code text;
  c public.circles;
begin
  if auth.uid() is null then raise exception 'Sign in first' using errcode = '28000'; end if;
  if coalesce(length(trim(p_name)), 0) = 0 then raise exception 'Enter a circle name' using errcode = '22023'; end if;
  loop
    code := (select string_agg(substr('ABCDEFGHJKLMNPQRSTUVWXYZ23456789', 1 + floor(random() * 32)::int, 1), '')
             from generate_series(1, 6));
    exit when not exists (select 1 from public.circles where invite_code = code);
  end loop;
  insert into public.circles (name, invite_code, owner) values (left(trim(p_name), 60), code, auth.uid()) returning * into c;
  insert into public.members (circle_id, user_id, name) values (c.id, auth.uid(), public.gundil_my_name());
  return public.gundil_circle_json(c);
end $$;

create or replace function public.join_circle(p_code text) returns json
language plpgsql security definer set search_path = public as $$
declare c public.circles;
begin
  if auth.uid() is null then raise exception 'Sign in first' using errcode = '28000'; end if;
  select * into c from public.circles where invite_code = upper(trim(p_code));
  if not found then raise exception 'No circle found for code %', upper(trim(p_code)) using errcode = 'P0002'; end if;
  insert into public.members (circle_id, user_id, name) values (c.id, auth.uid(), public.gundil_my_name())
    on conflict (circle_id, user_id) do nothing;
  return public.gundil_circle_json(c);
end $$;

-- Leave a circle. The last member out deletes it; if the owner leaves, the oldest other member gets it.
create or replace function public.leave_circle(p_circle uuid) returns void
language plpgsql security definer set search_path = public as $$
declare next_owner uuid;
begin
  if auth.uid() is null then raise exception 'Sign in first' using errcode = '28000'; end if;
  delete from public.members where circle_id = p_circle and user_id = auth.uid();
  if not exists (select 1 from public.members where circle_id = p_circle) then
    delete from public.circles where id = p_circle;
  elsif exists (select 1 from public.circles where id = p_circle and owner = auth.uid()) then
    select user_id into next_owner from public.members where circle_id = p_circle order by user_id limit 1;
    update public.circles set owner = next_owner where id = p_circle;
  end if;
end $$;

-- The app calls this to check that this file was run. Bump when the app needs a newer file.
create or replace function public.gundil_version() returns integer language sql immutable as $$ select 1 $$;

revoke all on function public.create_circle(text), public.join_circle(text), public.leave_circle(uuid) from public, anon;
grant execute on function public.create_circle(text), public.join_circle(text), public.leave_circle(uuid) to authenticated;
grant execute on function public.gundil_version() to anon, authenticated;

-- Live updates (Supabase Realtime) for the tables the app watches ---------------------------------
do $$
declare t text;
begin
  if not exists (select 1 from pg_publication where pubname = 'supabase_realtime') then
    create publication supabase_realtime;
  end if;
  foreach t in array array['members', 'places', 'alerts', 'messages', 'drives', 'activity', 'history'] loop
    if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = t) then
      execute format('alter publication supabase_realtime add table public.%I', t);
    end if;
  end loop;
end $$;

-- Daily cleanup (keeps the free 500 MB database small) --------------------------------------------
create or replace function public.gundil_cleanup() returns void
language sql security definer set search_path = public as $$
  delete from public.history where time < (extract(epoch from now()) * 1000)::bigint - 2 * 86400000;
  delete from public.activity where end_at < (extract(epoch from now()) * 1000)::bigint - 8 * 86400000;
  delete from public.drives where end_at < (extract(epoch from now()) * 1000)::bigint - 8 * 86400000;
  delete from public.alerts where created_at < (extract(epoch from now()) * 1000)::bigint - 30 * 86400000;
$$;
revoke all on function public.gundil_cleanup() from public, anon, authenticated;

do $$
begin
  create extension if not exists pg_cron with schema pg_catalog;
  perform cron.schedule('gundil-cleanup', '17 3 * * *', 'select public.gundil_cleanup()');
exception when others then
  raise notice 'Daily cleanup not scheduled (%). Turn on pg_cron in Database > Extensions, then run this file again.', sqlerrm;
end $$;
