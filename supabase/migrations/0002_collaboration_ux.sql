-- Travelogue: view-only members, invite links, and lookups the app uses to show who is on a trip.
-- Run after 0001_travelogue.sql. It is safe to run again.

-- ---------------------------------------------------------------------------------------------
-- Roles: owner, editor (adds and changes everything), viewer (sees the trip, changes nothing)
-- ---------------------------------------------------------------------------------------------

alter table public.trip_members drop constraint if exists trip_members_role_check;
alter table public.trip_members add constraint trip_members_role_check check (role in ('owner', 'editor', 'viewer'));

alter table public.trip_invites add column if not exists role text not null default 'editor';
alter table public.trip_invites drop constraint if exists trip_invites_role_check;
alter table public.trip_invites add constraint trip_invites_role_check check (role in ('editor', 'viewer'));

create or replace function public.can_edit_trip(t uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.trip_members m
                   where m.trip_id = t and m.user_id = auth.uid() and m.role in ('owner', 'editor'));
$$;

-- Trip tables: everyone on the trip reads, only owners and editors write.
do $$
declare
    t text;
    trip_tables text[] := array[
        'trip_travellers', 'currency_rates', 'documents', 'expenses', 'expense_splits', 'settlements', 'hotels',
        'itinerary_days', 'itinerary_activities', 'places', 'bookings', 'contacts', 'diary_entries',
        'diary_entry_tags', 'trip_photos'
    ];
begin
    foreach t in array trip_tables loop
        execute format('drop policy if exists "trip members" on public.%I', t);
        execute format('drop policy if exists "trip members read" on public.%I', t);
        execute format('drop policy if exists "trip editors add" on public.%I', t);
        execute format('drop policy if exists "trip editors change" on public.%I', t);
        execute format('drop policy if exists "trip editors remove" on public.%I', t);
        execute format('create policy "trip members read" on public.%I for select to authenticated '
                       'using (public.is_trip_member(trip_id))', t);
        execute format('create policy "trip editors add" on public.%I for insert to authenticated '
                       'with check (public.can_edit_trip(trip_id))', t);
        execute format('create policy "trip editors change" on public.%I for update to authenticated '
                       'using (public.can_edit_trip(trip_id)) with check (public.can_edit_trip(trip_id))', t);
        execute format('create policy "trip editors remove" on public.%I for delete to authenticated '
                       'using (public.can_edit_trip(trip_id))', t);
    end loop;
end $$;

drop policy if exists "members edit" on public.trips;
create policy "members edit" on public.trips for update to authenticated
    using (public.can_edit_trip(id)) with check (public.can_edit_trip(id));

-- Only the owner invites (by email or link).
drop policy if exists "members invite" on public.trip_invites;
create policy "members invite" on public.trip_invites for insert to authenticated
    with check (public.is_trip_owner(trip_id) and invited_by = auth.uid());

-- Photos and documents: everyone on the trip downloads, only owners and editors upload or remove.
create or replace function public.can_edit_trip_media(object_name text) returns boolean
language plpgsql stable security definer set search_path = '' as $$
declare
    folder text := split_part(object_name, '/', 1);
begin
    if folder !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then
        return false;
    end if;
    return public.can_edit_trip(folder::uuid);
end $$;

drop policy if exists "trip media add" on storage.objects;
create policy "trip media add" on storage.objects for insert to authenticated
    with check (bucket_id = 'trip-media' and public.can_edit_trip_media(name));
drop policy if exists "trip media replace" on storage.objects;
create policy "trip media replace" on storage.objects for update to authenticated
    using (bucket_id = 'trip-media' and public.can_edit_trip_media(name))
    with check (bucket_id = 'trip-media' and public.can_edit_trip_media(name));
drop policy if exists "trip media remove" on storage.objects;
create policy "trip media remove" on storage.objects for delete to authenticated
    using (bucket_id = 'trip-media' and public.can_edit_trip_media(name));

-- Accepting an email invite gives the role it was sent with.
create or replace function public.accept_invite(invite_id uuid) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
    t uuid;
    r text;
begin
    select i.trip_id, i.role into t, r from public.trip_invites i where i.id = invite_id and i.email = public.my_email();
    if t is null then
        raise exception 'This invitation is not for you or no longer exists' using errcode = '42501';
    end if;
    insert into public.trip_members (trip_id, user_id, role) values (t, auth.uid(), coalesce(r, 'editor'))
    on conflict (trip_id, user_id) do nothing;
    delete from public.trip_invites where id = invite_id;
    return t;
end $$;

-- The owner changes someone's role. The owner's own role never changes.
create or replace function public.set_member_role(t uuid, member uuid, new_role text) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not public.is_trip_owner(t) then
        raise exception 'Only the trip owner can change roles' using errcode = '42501';
    end if;
    if new_role not in ('editor', 'viewer') then
        raise exception 'Unknown role %', new_role using errcode = '22023';
    end if;
    update public.trip_members set role = new_role where trip_id = t and user_id = member and role <> 'owner';
end $$;

-- ---------------------------------------------------------------------------------------------
-- Invite links: a short code anyone signed in can use to join, until it expires or is turned off
-- ---------------------------------------------------------------------------------------------

create table if not exists public.trip_invite_links (
    code text primary key,
    trip_id uuid not null references public.trips (id) on delete cascade,
    role text not null default 'editor' check (role in ('editor', 'viewer')),
    created_by uuid not null default auth.uid() references auth.users (id) on delete cascade,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default now() + interval '14 days'
);
create index if not exists trip_invite_links_trip_idx on public.trip_invite_links (trip_id);

alter table public.trip_invite_links enable row level security;
drop policy if exists "owner reads links" on public.trip_invite_links;
create policy "owner reads links" on public.trip_invite_links for select to authenticated
    using (public.is_trip_owner(trip_id));
drop policy if exists "owner removes links" on public.trip_invite_links;
create policy "owner removes links" on public.trip_invite_links for delete to authenticated
    using (public.is_trip_owner(trip_id));

-- A new link for the trip (the owner only). Older links for the same role stop working.
create or replace function public.create_invite_link(t uuid, link_role text default 'editor') returns text
language plpgsql security definer set search_path = '' as $$
declare
    c text;
begin
    if not public.is_trip_owner(t) then
        raise exception 'Only the trip owner can make an invite link' using errcode = '42501';
    end if;
    if link_role not in ('editor', 'viewer') then
        raise exception 'Unknown role %', link_role using errcode = '22023';
    end if;
    delete from public.trip_invite_links where trip_id = t and role = link_role;
    -- 10 characters from an alphabet without look-alikes (no 0/O, 1/l/I).
    c := array_to_string(array(
        select substr('abcdefghijkmnpqrstuvwxyz23456789', 1 + (get_byte(b, i) % 32), 1)
        from (select extensions.gen_random_bytes(10) as b) r, generate_series(0, 9) i
    ), '');
    insert into public.trip_invite_links (code, trip_id, role) values (c, t, link_role);
    return c;
end $$;

-- What a link leads to, so the app can ask "Join Goa trip?" before joining.
create or replace function public.invite_link_info(link text)
returns table (trip_id uuid, trip_name text, destination text, start_date date, end_date date,
               role text, invited_by_name text, already_member boolean)
language sql stable security definer set search_path = '' as $$
    select l.trip_id, t.name, t.destination, t.start_date, t.end_date, l.role,
           coalesce(nullif(p.full_name, ''), p.email),
           exists (select 1 from public.trip_members m where m.trip_id = l.trip_id and m.user_id = auth.uid())
    from public.trip_invite_links l
    join public.trips t on t.id = l.trip_id and not t.deleted
    left join public.profiles p on p.id = l.created_by
    where l.code = lower(trim(link)) and l.expires_at > now();
$$;

create or replace function public.join_by_link(link text) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
    t uuid;
    r text;
begin
    if auth.uid() is null then
        raise exception 'Not signed in' using errcode = '42501';
    end if;
    select l.trip_id, l.role into t, r
    from public.trip_invite_links l join public.trips tr on tr.id = l.trip_id and not tr.deleted
    where l.code = lower(trim(link)) and l.expires_at > now();
    if t is null then
        raise exception 'This invite link has expired or was turned off' using errcode = '42501';
    end if;
    insert into public.trip_members (trip_id, user_id, role) values (t, auth.uid(), r)
    on conflict (trip_id, user_id) do nothing;
    delete from public.trip_invites where trip_id = t and email = public.my_email();
    return t;
end $$;

-- ---------------------------------------------------------------------------------------------
-- Lookups for the app
-- ---------------------------------------------------------------------------------------------

-- Everyone on every trip the signed-in user is on: avatars on trip cards, "Added by", roles.
create or replace function public.my_trip_people()
returns table (trip_id uuid, user_id uuid, role text, email text, full_name text, avatar_url text, joined_at timestamptz)
language sql stable security definer set search_path = '' as $$
    select m.trip_id, m.user_id, m.role, p.email, p.full_name, p.avatar_url, m.joined_at
    from public.trip_members m
    left join public.profiles p on p.id = m.user_id
    where m.trip_id in (select mine.trip_id from public.trip_members mine where mine.user_id = auth.uid())
    order by m.trip_id, m.role = 'owner' desc, m.joined_at;
$$;

-- Why a trip the phone holds is no longer readable: 'deleted' by its owner, 'removed' from it, or 'member'.
create or replace function public.trip_gone_reason(t uuid) returns text
language sql stable security definer set search_path = '' as $$
    select case
        when not exists (select 1 from public.trips where id = t) then 'deleted'
        when exists (select 1 from public.trips where id = t and deleted) then 'deleted'
        when exists (select 1 from public.trip_members m where m.trip_id = t and m.user_id = auth.uid()) then 'member'
        else 'removed'
    end;
$$;

-- Pending invitations now say which role they give.
drop function if exists public.my_pending_invites();
create or replace function public.my_pending_invites()
returns table (id uuid, trip_id uuid, trip_name text, destination text, start_date date, end_date date,
               invited_by_name text, invited_by_email text, created_at timestamptz, role text)
language sql stable security definer set search_path = '' as $$
    select i.id, i.trip_id, t.name, t.destination, t.start_date, t.end_date, p.full_name, p.email, i.created_at, i.role
    from public.trip_invites i
    join public.trips t on t.id = i.trip_id and not t.deleted
    left join public.profiles p on p.id = i.invited_by
    where i.email = public.my_email()
      and not exists (select 1 from public.trip_members m where m.trip_id = i.trip_id and m.user_id = auth.uid())
    order by i.created_at desc;
$$;

revoke execute on all functions in schema public from anon, public;
grant select, insert, update, delete on public.trip_invite_links to authenticated;
grant execute on function public.can_edit_trip(uuid), public.can_edit_trip_media(text), public.accept_invite(uuid),
    public.set_member_role(uuid, uuid, text), public.create_invite_link(uuid, text), public.invite_link_info(text),
    public.join_by_link(text), public.my_trip_people(), public.trip_gone_reason(uuid),
    public.is_trip_member(uuid), public.is_trip_owner(uuid), public.shares_a_trip_with(uuid),
    public.my_email(), public.traveller_on_my_trip(uuid), public.my_pending_invites(),
    public.trip_people(uuid), public.leave_trip(uuid), public.delete_my_account(), public.can_use_trip_media(text)
    to authenticated;
