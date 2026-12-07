-- Travelogue: a profile people fill in themselves (name, phone, photo), kept apart from what Google
-- sends at sign-in so a later sign-in never overwrites it. Run after 0002. It is safe to run again.

alter table public.profiles add column if not exists display_name text not null default '';
alter table public.profiles add column if not exists phone text not null default '';
alter table public.profiles add column if not exists photo_url text not null default '';

alter table public.profiles drop constraint if exists profiles_display_name_check;
alter table public.profiles add constraint profiles_display_name_check check (char_length(display_name) <= 60);
alter table public.profiles drop constraint if exists profiles_phone_check;
alter table public.profiles add constraint profiles_phone_check check (char_length(phone) <= 24 and phone ~ '^[0-9+() .-]*$');
alter table public.profiles drop constraint if exists profiles_photo_url_check;
alter table public.profiles add constraint profiles_photo_url_check check (photo_url = '' or photo_url like 'https://%');

-- People change only their own name, phone and photo; email and the Google values come from sign-in.
revoke update on public.profiles from authenticated;
grant update (display_name, phone, photo_url) on public.profiles to authenticated;

-- The name and photo others see: what the person chose, else Google's.
create or replace function public.shown_name(p public.profiles) returns text
language sql immutable set search_path = '' as $$
    select coalesce(nullif(p.display_name, ''), nullif(p.full_name, ''), p.email);
$$;
create or replace function public.shown_photo(p public.profiles) returns text
language sql immutable set search_path = '' as $$
    select coalesce(nullif(p.photo_url, ''), p.avatar_url);
$$;

-- ---------------------------------------------------------------------------------------------
-- Profile photos: a public bucket (like Google profile pictures), each person writes only their folder
-- ---------------------------------------------------------------------------------------------

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('avatars', 'avatars', true, 1048576, array['image/webp', 'image/jpeg', 'image/png'])
on conflict (id) do update set public = true, file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "own avatar read" on storage.objects;
create policy "own avatar read" on storage.objects for select to authenticated
    using (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "own avatar add" on storage.objects;
create policy "own avatar add" on storage.objects for insert to authenticated
    with check (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "own avatar replace" on storage.objects;
create policy "own avatar replace" on storage.objects for update to authenticated
    using (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text)
    with check (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "own avatar remove" on storage.objects;
create policy "own avatar remove" on storage.objects for delete to authenticated
    using (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text);

-- ---------------------------------------------------------------------------------------------
-- Lookups now use the chosen name and photo; trip mates also see the phone number
-- ---------------------------------------------------------------------------------------------

drop function if exists public.my_trip_people();
create function public.my_trip_people()
returns table (trip_id uuid, user_id uuid, role text, email text, full_name text, avatar_url text,
               phone text, joined_at timestamptz)
language sql stable security definer set search_path = '' as $$
    select m.trip_id, m.user_id, m.role, p.email, public.shown_name(p), public.shown_photo(p), p.phone, m.joined_at
    from public.trip_members m
    left join public.profiles p on p.id = m.user_id
    where m.trip_id in (select mine.trip_id from public.trip_members mine where mine.user_id = auth.uid())
    order by m.trip_id, m.role = 'owner' desc, m.joined_at;
$$;

drop function if exists public.trip_people(uuid);
create function public.trip_people(t uuid)
returns table (user_id uuid, role text, email text, full_name text, avatar_url text, phone text, joined_at timestamptz)
language sql stable security definer set search_path = '' as $$
    select m.user_id, m.role, p.email, public.shown_name(p), public.shown_photo(p), p.phone, m.joined_at
    from public.trip_members m left join public.profiles p on p.id = m.user_id
    where m.trip_id = t and public.is_trip_member(t)
    order by m.role = 'owner' desc, m.joined_at;
$$;

create or replace function public.invite_link_info(link text)
returns table (trip_id uuid, trip_name text, destination text, start_date date, end_date date,
               role text, invited_by_name text, already_member boolean)
language sql stable security definer set search_path = '' as $$
    select l.trip_id, t.name, t.destination, t.start_date, t.end_date, l.role, public.shown_name(p),
           exists (select 1 from public.trip_members m where m.trip_id = l.trip_id and m.user_id = auth.uid())
    from public.trip_invite_links l
    join public.trips t on t.id = l.trip_id and not t.deleted
    left join public.profiles p on p.id = l.created_by
    where l.code = lower(trim(link)) and l.expires_at > now();
$$;

create or replace function public.my_pending_invites()
returns table (id uuid, trip_id uuid, trip_name text, destination text, start_date date, end_date date,
               invited_by_name text, invited_by_email text, created_at timestamptz, role text)
language sql stable security definer set search_path = '' as $$
    select i.id, i.trip_id, t.name, t.destination, t.start_date, t.end_date, public.shown_name(p), p.email, i.created_at, i.role
    from public.trip_invites i
    join public.trips t on t.id = i.trip_id and not t.deleted
    left join public.profiles p on p.id = i.invited_by
    where i.email = public.my_email()
      and not exists (select 1 from public.trip_members m where m.trip_id = i.trip_id and m.user_id = auth.uid())
    order by i.created_at desc;
$$;

revoke execute on all functions in schema public from anon, public;
grant execute on function public.shown_name(public.profiles), public.shown_photo(public.profiles),
    public.my_trip_people(), public.trip_people(uuid), public.invite_link_info(text), public.my_pending_invites()
    to authenticated;
