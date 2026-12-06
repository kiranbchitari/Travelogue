-- Travelogue backend: Supabase Auth (Google), Postgres, Storage, Realtime, RLS. No other server.
--
-- The app keeps its own Room database on the phone and syncs it here. Every synced table mirrors a
-- Room table, with snake_case columns, a uuid id and four sync columns:
--   created_by / updated_by  who wrote the row
--   modified_at              set by the server on every write; the app pulls rows changed since its cursor
--   deleted                  soft delete, so other devices learn about deletions
--
-- Trip data is shared by everyone in trip_members. Travellers, expense categories and holidays belong
-- to one user. Photos and documents live in the private `trip-media` bucket under <trip id>/....
--
-- Run once in the SQL editor of a new project. It is safe to run again.

create extension if not exists pgcrypto;

-- ---------------------------------------------------------------------------------------------
-- People and trip membership
-- ---------------------------------------------------------------------------------------------

create table if not exists public.profiles (
    id uuid primary key references auth.users (id) on delete cascade,
    email text not null default '',
    full_name text not null default '',
    avatar_url text not null default '',
    created_at timestamptz not null default now()
);

create or replace function public.handle_new_user() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    insert into public.profiles (id, email, full_name, avatar_url)
    values (
        new.id,
        coalesce(new.email, ''),
        coalesce(new.raw_user_meta_data ->> 'full_name', new.raw_user_meta_data ->> 'name', ''),
        coalesce(new.raw_user_meta_data ->> 'avatar_url', new.raw_user_meta_data ->> 'picture', '')
    )
    on conflict (id) do update set
        email = excluded.email,
        full_name = case when excluded.full_name <> '' then excluded.full_name else public.profiles.full_name end,
        avatar_url = case when excluded.avatar_url <> '' then excluded.avatar_url else public.profiles.avatar_url end;
    return new;
end $$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created after insert or update of email, raw_user_meta_data on auth.users
    for each row execute function public.handle_new_user();

create table if not exists public.trips (
    id uuid primary key,
    owner_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    name text not null,
    destination text not null default '',
    country text not null default '',
    start_date date not null,
    end_date date not null,
    traveller_count integer not null default 1,
    description text not null default '',
    cover_path text,
    cover_focus_x real not null default 0.5,
    cover_focus_y real not null default 0.5,
    cover_zoom real not null default 1,
    status text not null default 'PLANNING',
    budget double precision not null default 0,
    currency text not null default 'INR',
    travel_type text not null default 'PERSONAL',
    notes text not null default '',
    archived boolean not null default false,
    created_at bigint not null default 0,
    updated_at bigint not null default 0,
    created_by uuid default auth.uid(),
    updated_by uuid,
    modified_at timestamptz not null default now(),
    deleted boolean not null default false
);

create table if not exists public.trip_members (
    trip_id uuid not null references public.trips (id) on delete cascade,
    user_id uuid not null references auth.users (id) on delete cascade,
    role text not null default 'editor' check (role in ('owner', 'editor')),
    joined_at timestamptz not null default now(),
    primary key (trip_id, user_id)
);
create index if not exists trip_members_user_idx on public.trip_members (user_id);

create table if not exists public.trip_invites (
    id uuid primary key default gen_random_uuid(),
    trip_id uuid not null references public.trips (id) on delete cascade,
    email text not null check (email = lower(email) and position('@' in email) > 1),
    invited_by uuid not null default auth.uid() references auth.users (id) on delete cascade,
    created_at timestamptz not null default now(),
    unique (trip_id, email)
);
create index if not exists trip_invites_email_idx on public.trip_invites (email);

-- Membership checks run inside policies, so they are security definer and never recurse into RLS.
create or replace function public.is_trip_member(t uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.trip_members m where m.trip_id = t and m.user_id = auth.uid());
$$;

create or replace function public.is_trip_owner(t uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.trips x where x.id = t and x.owner_id = auth.uid());
$$;

create or replace function public.shares_a_trip_with(u uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.trip_members a join public.trip_members b on a.trip_id = b.trip_id
        where a.user_id = auth.uid() and b.user_id = u
    );
$$;

create or replace function public.my_email() returns text
language sql stable as $$ select lower(coalesce(auth.jwt() ->> 'email', '')) $$;

-- ---------------------------------------------------------------------------------------------
-- One user's own rows
-- ---------------------------------------------------------------------------------------------

create table if not exists public.travellers (
    id uuid primary key,
    user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    name text not null,
    created_at bigint not null default 0,
    created_by uuid default auth.uid(),
    updated_by uuid,
    modified_at timestamptz not null default now(),
    deleted boolean not null default false
);

create table if not exists public.expense_categories (
    id uuid primary key,
    user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    name text not null,
    icon_key text not null default 'other',
    color bigint not null default 4288914339,
    is_default boolean not null default false,
    sort_order integer not null default 0,
    created_by uuid default auth.uid(),
    updated_by uuid,
    modified_at timestamptz not null default now(),
    deleted boolean not null default false
);

create table if not exists public.holidays (
    id uuid primary key,
    user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    owner text not null,
    date date not null,
    label text not null default '',
    created_at bigint not null default 0,
    created_by uuid default auth.uid(),
    updated_by uuid,
    modified_at timestamptz not null default now(),
    deleted boolean not null default false
);

-- ---------------------------------------------------------------------------------------------
-- Trip data, shared by the trip's members. Each table carries trip_id so one policy fits all.
-- ---------------------------------------------------------------------------------------------

create table if not exists public.trip_travellers (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    traveller_id uuid not null,
    sort_order integer not null default 0
);

create table if not exists public.currency_rates (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    currency text not null,
    rate double precision not null
);

create table if not exists public.documents (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    owner_type text not null default 'TRIP',
    owner_id uuid,
    relative_path text not null,
    file_name text not null default '',
    mime_type text not null default 'application/octet-stream',
    size_bytes bigint not null default 0,
    created_at bigint not null default 0
);

create table if not exists public.expenses (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    title text not null,
    amount double precision not null default 0,
    currency text not null,
    -- Categories belong to each user, so a shared expense names its category instead of pointing at one.
    category_name text,
    category_icon text,
    category_color bigint,
    date date not null,
    time time,
    location text not null default '',
    paid_by_traveller_id uuid,
    payment_method text not null default 'CASH',
    description text not null default '',
    receipt_path text,
    notes text not null default '',
    split_type text not null default 'NONE',
    created_at bigint not null default 0
);

create table if not exists public.expense_splits (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    expense_id uuid not null,
    traveller_id uuid not null,
    amount double precision not null default 0
);

create table if not exists public.settlements (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    from_traveller_id uuid not null,
    to_traveller_id uuid not null,
    amount double precision not null default 0,
    date date not null,
    note text not null default '',
    created_at bigint not null default 0
);

create table if not exists public.hotels (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    name text not null,
    address text not null default '',
    check_in date not null,
    check_out date not null,
    room_type text not null default '',
    booking_reference text not null default '',
    booking_platform text not null default '',
    phone text not null default '',
    price_per_night double precision not null default 0,
    total_price double precision not null default 0,
    currency text not null,
    payment_status text not null default 'PAID',
    amenities text not null default '',
    review jsonb not null default '{}'::jsonb,
    created_at bigint not null default 0
);

create table if not exists public.itinerary_days (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    date date not null,
    title text not null default '',
    notes text not null default ''
);

create table if not exists public.itinerary_activities (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    day_id uuid not null,
    name text not null,
    location text not null default '',
    start_time time,
    end_time time,
    description text not null default '',
    estimated_cost double precision,
    actual_cost double precision,
    status text not null default 'PLANNED',
    photo_path text,
    notes text not null default '',
    sort_order integer not null default 0
);

create table if not exists public.places (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    name text not null,
    address text not null default '',
    maps_url text not null default '',
    latitude double precision,
    longitude double precision,
    category text not null default 'OTHER',
    visit_date date,
    description text not null default '',
    rating integer not null default 0,
    notes text not null default '',
    created_at bigint not null default 0
);

create table if not exists public.bookings (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    title text not null,
    type text not null default 'OTHER',
    provider text not null default '',
    reference text not null default '',
    from_place text not null default '',
    to_place text not null default '',
    departure timestamp,
    arrival timestamp,
    amount double precision not null default 0,
    currency text not null,
    payment_status text not null default 'PAID',
    notes text not null default '',
    created_at bigint not null default 0
);

create table if not exists public.contacts (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    name text not null,
    type text not null default 'OTHER',
    phone text not null default '',
    whatsapp text not null default '',
    address text not null default '',
    associated_with text not null default '',
    description text not null default '',
    notes text not null default '',
    created_at bigint not null default 0
);

create table if not exists public.diary_entries (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    title text not null,
    body text not null default '',
    date_time timestamp not null,
    location text not null default '',
    mood text,
    created_at bigint not null default 0,
    updated_at bigint not null default 0
);

create table if not exists public.diary_entry_tags (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    entry_id uuid not null,
    tag_name text not null
);

create table if not exists public.trip_photos (
    id uuid primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    owner_type text not null default 'GENERAL',
    owner_id uuid,
    relative_path text not null,
    caption text not null default '',
    taken_at timestamp not null,
    is_favourite boolean not null default false,
    width integer not null default 0,
    height integer not null default 0,
    size_bytes bigint not null default 0,
    sort_order integer not null default 0,
    created_at bigint not null default 0
);

-- Every write stamps modified_at and updated_by; created_by never changes.
create or replace function public.stamp_write() returns trigger
language plpgsql as $$
begin
    -- clock_timestamp, not now(): rows written in one batch get distinct times, so "changed since" pages cleanly.
    new.modified_at := clock_timestamp();
    new.updated_by := auth.uid();
    if tg_op = 'UPDATE' then
        new.created_by := old.created_by;
    end if;
    return new;
end $$;

-- Sync columns, an index for "changed since", and a policy on every synced table.
do $$
declare
    t text;
    trip_tables text[] := array[
        'trip_travellers', 'currency_rates', 'documents', 'expenses', 'expense_splits', 'settlements', 'hotels',
        'itinerary_days', 'itinerary_activities', 'places', 'bookings', 'contacts', 'diary_entries',
        'diary_entry_tags', 'trip_photos'
    ];
    user_tables text[] := array['travellers', 'expense_categories', 'holidays'];
begin
    foreach t in array trip_tables loop
        execute format('alter table public.%I add column if not exists created_by uuid default auth.uid()', t);
        execute format('alter table public.%I add column if not exists updated_by uuid', t);
        execute format('alter table public.%I add column if not exists modified_at timestamptz not null default now()', t);
        execute format('alter table public.%I add column if not exists deleted boolean not null default false', t);
        execute format('create index if not exists %I on public.%I (trip_id, modified_at)', t || '_trip_mod_idx', t);
        execute format('create index if not exists %I on public.%I (modified_at)', t || '_mod_idx', t);
        execute format('alter table public.%I enable row level security', t);
        execute format('drop policy if exists "trip members" on public.%I', t);
        execute format(
            'create policy "trip members" on public.%I for all to authenticated '
            'using (public.is_trip_member(trip_id)) with check (public.is_trip_member(trip_id))', t);
    end loop;

    foreach t in array user_tables loop
        execute format('create index if not exists %I on public.%I (user_id, modified_at)', t || '_user_mod_idx', t);
        execute format('alter table public.%I enable row level security', t);
        execute format('drop policy if exists "own rows" on public.%I', t);
        execute format(
            'create policy "own rows" on public.%I for all to authenticated '
            'using (user_id = auth.uid()) with check (user_id = auth.uid())', t);
    end loop;

    foreach t in array trip_tables || user_tables || array['trips'] loop
        execute format('drop trigger if exists stamp_write on public.%I', t);
        execute format('create trigger stamp_write before insert or update on public.%I '
                       'for each row execute function public.stamp_write()', t);
    end loop;
end $$;

-- ---------------------------------------------------------------------------------------------
-- Triggers
-- ---------------------------------------------------------------------------------------------


-- The trip's creator becomes its owner member; ownership never changes hands by an update.
create or replace function public.trip_after_insert() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    insert into public.trip_members (trip_id, user_id, role) values (new.id, new.owner_id, 'owner')
    on conflict (trip_id, user_id) do update set role = 'owner';
    return new;
end $$;

drop trigger if exists trip_after_insert on public.trips;
create trigger trip_after_insert after insert on public.trips
    for each row execute function public.trip_after_insert();

create or replace function public.trip_before_update() returns trigger
language plpgsql as $$
begin
    new.owner_id := old.owner_id;
    -- Only the owner can delete a trip for everyone (others leave it instead), or bring a deleted one back.
    if new.deleted and not old.deleted and old.owner_id <> auth.uid() then
        raise exception 'Only the trip owner can delete this trip' using errcode = '42501';
    end if;
    if old.deleted and not new.deleted and old.owner_id <> auth.uid() then
        new.deleted := true;
    end if;
    return new;
end $$;

drop trigger if exists trip_before_update on public.trips;
create trigger trip_before_update before update on public.trips
    for each row execute function public.trip_before_update();

-- ---------------------------------------------------------------------------------------------
-- Policies for trips, membership, invites and profiles
-- ---------------------------------------------------------------------------------------------

alter table public.profiles enable row level security;
alter table public.trips enable row level security;
alter table public.trip_members enable row level security;
alter table public.trip_invites enable row level security;

drop policy if exists "see self and trip mates" on public.profiles;
create policy "see self and trip mates" on public.profiles for select to authenticated
    using (id = auth.uid() or public.shares_a_trip_with(id));
drop policy if exists "update self" on public.profiles;
create policy "update self" on public.profiles for update to authenticated
    using (id = auth.uid()) with check (id = auth.uid());

drop policy if exists "members read" on public.trips;
create policy "members read" on public.trips for select to authenticated
    using (owner_id = auth.uid() or public.is_trip_member(id));
drop policy if exists "create own" on public.trips;
create policy "create own" on public.trips for insert to authenticated
    with check (owner_id = auth.uid());
drop policy if exists "members edit" on public.trips;
create policy "members edit" on public.trips for update to authenticated
    using (public.is_trip_member(id)) with check (public.is_trip_member(id));

drop policy if exists "members read" on public.trip_members;
create policy "members read" on public.trip_members for select to authenticated
    using (public.is_trip_member(trip_id));
-- Leave a trip yourself, or be removed by its owner. The owner's own row stays.
drop policy if exists "leave or remove" on public.trip_members;
create policy "leave or remove" on public.trip_members for delete to authenticated
    using (role <> 'owner' and (user_id = auth.uid() or public.is_trip_owner(trip_id)));

drop policy if exists "members and invitee read" on public.trip_invites;
create policy "members and invitee read" on public.trip_invites for select to authenticated
    using (public.is_trip_member(trip_id) or email = public.my_email());
drop policy if exists "members invite" on public.trip_invites;
create policy "members invite" on public.trip_invites for insert to authenticated
    with check (public.is_trip_member(trip_id) and invited_by = auth.uid());
drop policy if exists "members or invitee cancel" on public.trip_invites;
create policy "members or invitee cancel" on public.trip_invites for delete to authenticated
    using (public.is_trip_member(trip_id) or email = public.my_email());

-- Travellers named on a shared trip are visible (and renamable) by everyone on that trip.
create or replace function public.traveller_on_my_trip(traveller uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.trip_travellers tt
                   where tt.traveller_id = traveller and public.is_trip_member(tt.trip_id))
        or exists (select 1 from public.expenses e
                   where e.paid_by_traveller_id = traveller and public.is_trip_member(e.trip_id))
        or exists (select 1 from public.expense_splits s
                   where s.traveller_id = traveller and public.is_trip_member(s.trip_id))
        or exists (select 1 from public.settlements s
                   where (s.from_traveller_id = traveller or s.to_traveller_id = traveller)
                     and public.is_trip_member(s.trip_id));
$$;

drop policy if exists "trip mates read" on public.travellers;
create policy "trip mates read" on public.travellers for select to authenticated
    using (public.traveller_on_my_trip(id));
drop policy if exists "trip mates rename" on public.travellers;
create policy "trip mates rename" on public.travellers for update to authenticated
    using (public.traveller_on_my_trip(id)) with check (public.traveller_on_my_trip(id));

-- ---------------------------------------------------------------------------------------------
-- Functions the app calls
-- ---------------------------------------------------------------------------------------------

-- Invitations waiting for the signed-in user, with enough about the trip to decide.
create or replace function public.my_pending_invites()
returns table (id uuid, trip_id uuid, trip_name text, destination text, start_date date, end_date date,
               invited_by_name text, invited_by_email text, created_at timestamptz)
language sql stable security definer set search_path = '' as $$
    select i.id, i.trip_id, t.name, t.destination, t.start_date, t.end_date, p.full_name, p.email, i.created_at
    from public.trip_invites i
    join public.trips t on t.id = i.trip_id and not t.deleted
    left join public.profiles p on p.id = i.invited_by
    where i.email = public.my_email()
      and not exists (select 1 from public.trip_members m where m.trip_id = i.trip_id and m.user_id = auth.uid())
    order by i.created_at desc;
$$;

create or replace function public.accept_invite(invite_id uuid) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
    t uuid;
begin
    select i.trip_id into t from public.trip_invites i where i.id = invite_id and i.email = public.my_email();
    if t is null then
        raise exception 'This invitation is not for you or no longer exists' using errcode = '42501';
    end if;
    insert into public.trip_members (trip_id, user_id, role) values (t, auth.uid(), 'editor')
    on conflict (trip_id, user_id) do nothing;
    delete from public.trip_invites where id = invite_id;
    return t;
end $$;

-- Everyone on a trip, for the members list.
create or replace function public.trip_people(t uuid)
returns table (user_id uuid, role text, email text, full_name text, avatar_url text, joined_at timestamptz)
language sql stable security definer set search_path = '' as $$
    select m.user_id, m.role, p.email, p.full_name, p.avatar_url, m.joined_at
    from public.trip_members m left join public.profiles p on p.id = m.user_id
    where m.trip_id = t and public.is_trip_member(t)
    order by m.role = 'owner' desc, m.joined_at;
$$;

create or replace function public.leave_trip(t uuid) returns void
language sql security definer set search_path = '' as $$
    delete from public.trip_members where trip_id = t and user_id = auth.uid() and role <> 'owner';
$$;

-- Deletes the signed-in user and, by cascade, the trips they own and their own rows. The app removes
-- their trips' files from Storage first. Required by Google Play for apps with accounts.
create or replace function public.delete_my_account() returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then
        raise exception 'Not signed in' using errcode = '42501';
    end if;
    delete from auth.users where id = auth.uid();
end $$;

-- ---------------------------------------------------------------------------------------------
-- Storage: one private bucket; the first folder of every object is the trip id.
-- ---------------------------------------------------------------------------------------------

insert into storage.buckets (id, name, public, file_size_limit)
values ('trip-media', 'trip-media', false, 26214400)
on conflict (id) do update set public = false, file_size_limit = excluded.file_size_limit;

create or replace function public.can_use_trip_media(object_name text) returns boolean
language plpgsql stable security definer set search_path = '' as $$
declare
    folder text := split_part(object_name, '/', 1);
begin
    if folder !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then
        return false;
    end if;
    return public.is_trip_member(folder::uuid);
end $$;

drop policy if exists "trip media read" on storage.objects;
create policy "trip media read" on storage.objects for select to authenticated
    using (bucket_id = 'trip-media' and public.can_use_trip_media(name));
drop policy if exists "trip media add" on storage.objects;
create policy "trip media add" on storage.objects for insert to authenticated
    with check (bucket_id = 'trip-media' and public.can_use_trip_media(name));
drop policy if exists "trip media replace" on storage.objects;
create policy "trip media replace" on storage.objects for update to authenticated
    using (bucket_id = 'trip-media' and public.can_use_trip_media(name))
    with check (bucket_id = 'trip-media' and public.can_use_trip_media(name));
drop policy if exists "trip media remove" on storage.objects;
create policy "trip media remove" on storage.objects for delete to authenticated
    using (bucket_id = 'trip-media' and public.can_use_trip_media(name));

-- ---------------------------------------------------------------------------------------------
-- Grants and realtime
-- ---------------------------------------------------------------------------------------------

revoke all on all tables in schema public from anon;
revoke execute on all functions in schema public from anon, public;
grant usage on schema public to authenticated;
grant select, insert, update, delete on all tables in schema public to authenticated;
grant execute on function public.is_trip_member(uuid), public.is_trip_owner(uuid), public.shares_a_trip_with(uuid),
    public.my_email(), public.traveller_on_my_trip(uuid), public.my_pending_invites(), public.accept_invite(uuid),
    public.trip_people(uuid), public.leave_trip(uuid), public.delete_my_account(), public.can_use_trip_media(text)
    to authenticated;

do $$
declare
    t text;
begin
    foreach t in array array[
        'trips', 'trip_members', 'trip_invites', 'travellers', 'expense_categories', 'holidays',
        'trip_travellers', 'currency_rates', 'documents', 'expenses', 'expense_splits', 'settlements', 'hotels',
        'itinerary_days', 'itinerary_activities', 'places', 'bookings', 'contacts', 'diary_entries',
        'diary_entry_tags', 'trip_photos'
    ] loop
        if not exists (select 1 from pg_publication_tables
                       where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = t) then
            execute format('alter publication supabase_realtime add table public.%I', t);
        end if;
    end loop;
end $$;
