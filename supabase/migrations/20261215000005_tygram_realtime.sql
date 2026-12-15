-- Enable Supabase Realtime (postgres_changes) across all live social tables
alter publication supabase_realtime add table public.threads;
alter publication supabase_realtime add table public.thread_media;
alter publication supabase_realtime add table public.thread_likes;
alter publication supabase_realtime add table public.thread_reposts;
alter publication supabase_realtime add table public.thread_polls;
alter publication supabase_realtime add table public.poll_options;
alter publication supabase_realtime add table public.notifications;
alter publication supabase_realtime add table public.profiles;
