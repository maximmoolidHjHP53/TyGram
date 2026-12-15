create table public.thread_bookmarks (
    user_id uuid references public.profiles(id) on delete cascade not null,
    thread_id uuid references public.threads(id) on delete cascade not null,
    created_at timestamptz default now() not null,
    primary key (user_id, thread_id)
);

alter table public.thread_bookmarks enable row level security;

create policy "Users view own bookmarks"
    on public.thread_bookmarks for select using (auth.uid() = user_id);
create policy "Users bookmark threads"
    on public.thread_bookmarks for insert with check (auth.uid() = user_id);
create policy "Users remove own bookmarks"
    on public.thread_bookmarks for delete using (auth.uid() = user_id);

alter publication supabase_realtime add table public.thread_bookmarks;
