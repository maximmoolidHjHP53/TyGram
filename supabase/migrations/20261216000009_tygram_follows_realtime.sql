-- Follow state (drives the Follow / Follow back button) must update live, not only after restart.
do $$
begin
    alter publication supabase_realtime add table public.follows;
exception when duplicate_object then null;
end $$;
