-- Server-side health facts for the app's Diagnostics screen.
-- One row per table: exists, RLS on, policy count, realtime membership, and a severity if something is wrong.
create or replace function public.tygram_health()
returns jsonb
language plpgsql
stable
set search_path = public, pg_catalog
as $$
declare
    t text;
    tables text[] := array[
        'profiles', 'user_settings', 'threads', 'thread_media', 'thread_likes', 'thread_reposts',
        'thread_polls', 'poll_options', 'poll_votes', 'thread_bookmarks', 'follows', 'blocks',
        'mutes', 'notifications'
    ];
    realtime_tables text[] := array[
        'threads', 'thread_media', 'thread_likes', 'thread_reposts', 'thread_polls',
        'poll_options', 'notifications', 'follows', 'profiles'
    ];
    rls_on boolean;
    table_exists boolean;
    policy_count int;
    in_realtime boolean;
    severity text;
    problem text;
    result jsonb := '[]'::jsonb;
begin
    foreach t in array tables loop
        select c.relrowsecurity into rls_on
          from pg_class c
          join pg_namespace n on n.oid = c.relnamespace
         where n.nspname = 'public' and c.relname = t and c.relkind = 'r';
        table_exists := found;

        select count(*) into policy_count
          from pg_policies
         where schemaname = 'public' and tablename = t;

        in_realtime := exists (
            select 1 from pg_publication_tables
             where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = t
        );

        severity := null;
        problem := null;
        if not table_exists then
            severity := 'fail'; problem := 'table missing: migration not applied';
        elsif not coalesce(rls_on, false) then
            severity := 'fail'; problem := 'RLS disabled: rows are readable by anyone';
        elsif policy_count = 0 then
            severity := 'fail'; problem := 'RLS on but no policies: all reads and writes are blocked';
        elsif t = any(realtime_tables) and not in_realtime then
            severity := 'warn'; problem := 'not in supabase_realtime publication: no live updates';
        end if;

        result := result || jsonb_build_array(jsonb_build_object(
            'table', t,
            'exists', table_exists,
            'rls', coalesce(rls_on, false),
            'policies', policy_count,
            'realtime', in_realtime,
            'severity', severity,
            'problem', problem
        ));
    end loop;
    return result;
end;
$$;

revoke execute on function public.tygram_health() from public, anon;
grant execute on function public.tygram_health() to authenticated;
