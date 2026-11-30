# Supabase setup for partner sharing

Run this once in the Supabase SQL editor, then put the project URL and the anon (publishable) key
into `app/src/main/java/com/nur/calendar/Sync.kt` (`SyncConfig.BASE_URL` and `SyncConfig.ANON_KEY`).

```sql
create table if not exists public.shares (
  code text primary key,
  data jsonb not null,
  updated_at timestamptz not null default now()
);

-- No policies on purpose: the table can only be reached through the functions below.
alter table public.shares enable row level security;

create or replace function public.put_share(p_code text, p_data jsonb)
returns void language plpgsql security definer set search_path = public as $$
begin
  if length(p_code) < 12 then raise exception 'code too short'; end if;
  insert into public.shares(code, data, updated_at) values (p_code, p_data, now())
  on conflict (code) do update set data = excluded.data, updated_at = now();
end $$;

create or replace function public.get_share(p_code text)
returns jsonb language plpgsql security definer set search_path = public as $$
begin
  if length(p_code) < 12 then return null; end if;
  return (select jsonb_build_object('data', data, 'updated_at', updated_at)
          from public.shares where code = p_code);
end $$;

create or replace function public.delete_share(p_code text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if length(p_code) >= 12 then delete from public.shares where code = p_code; end if;
end $$;

revoke all on function public.put_share(text, jsonb) from public;
revoke all on function public.get_share(text) from public;
revoke all on function public.delete_share(text) from public;
grant execute on function public.put_share(text, jsonb) to anon;
grant execute on function public.get_share(text) to anon;
grant execute on function public.delete_share(text) to anon;
```
