-- Enable RLS on every table
alter table public.profiles enable row level security;
alter table public.user_settings enable row level security;
alter table public.threads enable row level security;
alter table public.thread_media enable row level security;
alter table public.thread_likes enable row level security;
alter table public.thread_reposts enable row level security;
alter table public.follows enable row level security;
alter table public.blocks enable row level security;
alter table public.mutes enable row level security;
alter table public.notifications enable row level security;

-- PROFILES POLICIES
create policy "Public profiles are viewable by everyone"
    on public.profiles for select using (true);
create policy "Users can update own profile"
    on public.profiles for update using (auth.uid() = id);

-- USER SETTINGS POLICIES (Strictly private to owner)
create policy "Users can view own settings"
    on public.user_settings for select using (auth.uid() = user_id);
create policy "Users can update own settings"
    on public.user_settings for update using (auth.uid() = user_id);

-- THREADS POLICIES (Respects private profiles & blocks)
create policy "Threads are viewable unless author is private or blocked"
    on public.threads for select using (
        not exists (
            select 1 from public.blocks
            where (blocker_id = threads.author_id and blocked_id = auth.uid())
               or (blocker_id = auth.uid() and blocked_id = threads.author_id)
        )
        and (
            author_id = auth.uid()
            or exists (select 1 from public.profiles where id = threads.author_id and is_private = false)
            or exists (select 1 from public.follows where follower_id = auth.uid() and following_id = threads.author_id and status = 'accepted')
        )
    );

create policy "Authenticated users can create threads"
    on public.threads for insert with check (auth.uid() = author_id);
create policy "Users can update own threads"
    on public.threads for update using (auth.uid() = author_id);
create policy "Users can delete own threads"
    on public.threads for delete using (auth.uid() = author_id);

-- THREAD MEDIA POLICIES
create policy "Thread media is publicly viewable"
    on public.thread_media for select using (true);
create policy "Authors can attach media to own threads"
    on public.thread_media for insert with check (
        exists (select 1 from public.threads where id = thread_id and author_id = auth.uid())
    );

-- LIKES & REPOSTS POLICIES
create policy "Likes are viewable by everyone" on public.thread_likes for select using (true);
create policy "Users can like threads" on public.thread_likes for insert with check (auth.uid() = user_id);
create policy "Users can unlike threads" on public.thread_likes for delete using (auth.uid() = user_id);

create policy "Reposts are viewable by everyone" on public.thread_reposts for select using (true);
create policy "Users can repost threads" on public.thread_reposts for insert with check (auth.uid() = user_id);
create policy "Users can undo repost" on public.thread_reposts for delete using (auth.uid() = user_id);

-- FOLLOWS, BLOCKS, MUTES POLICIES
create policy "Follows are viewable by everyone" on public.follows for select using (true);
create policy "Users can follow others" on public.follows for insert with check (auth.uid() = follower_id);
create policy "Users can unfollow" on public.follows for delete using (auth.uid() = follower_id);

create policy "Users manage own blocks" on public.blocks for all using (auth.uid() = blocker_id);
create policy "Users manage own mutes" on public.mutes for all using (auth.uid() = muter_id);

-- NOTIFICATIONS POLICIES
create policy "Users view own notifications" on public.notifications for select using (auth.uid() = recipient_id);
create policy "Users update own notifications" on public.notifications for update using (auth.uid() = recipient_id);

-- STORAGE BUCKETS (Avatars & Thread Media)
insert into storage.buckets (id, name, public) values ('avatars', 'avatars', true) on conflict do nothing;
insert into storage.buckets (id, name, public) values ('thread-media', 'thread-media', true) on conflict do nothing;

create policy "Public read access for avatars" on storage.objects for select using (bucket_id = 'avatars');
create policy "Users upload own avatar" on storage.objects for insert with check (bucket_id = 'avatars' and auth.uid()::text = (storage.foldername(name))[1]);

create policy "Public read access for thread media" on storage.objects for select using (bucket_id = 'thread-media');
create policy "Users upload own thread media" on storage.objects for insert with check (bucket_id = 'thread-media' and auth.uid()::text = (storage.foldername(name))[1]);
