-- Enable UUID extension
create extension if not exists "uuid-ossp";

-- 1. PROFILES TABLE
create table public.profiles (
    id uuid references auth.users(id) on delete cascade primary key,
    username text unique not null check (char_length(username) >= 3 and username ~ '^[a-zA-Z0-9_.]+$'),
    display_name text not null check (char_length(display_name) >= 1),
    bio text default '' check (char_length(bio) <= 160),
    website_url text default '',
    avatar_url text default '',
    is_verified boolean default false not null,
    is_private boolean default false not null,
    followers_count int default 0 not null,
    following_count int default 0 not null,
    threads_count int default 0 not null,
    created_at timestamptz default now() not null,
    updated_at timestamptz default now() not null
);

-- 2. USER SETTINGS TABLE (Privacy, Notifications, Feed Preferences)
create table public.user_settings (
    user_id uuid references public.profiles(id) on delete cascade primary key,
    push_likes boolean default true not null,
    push_replies boolean default true not null,
    push_reposts boolean default true not null,
    push_follows boolean default true not null,
    push_mentions boolean default true not null,
    who_can_reply text default 'everyone' check (who_can_reply in ('everyone', 'following', 'mentioned')),
    hide_like_counts boolean default false not null,
    sensitive_content_filter text default 'standard' check (sensitive_content_filter in ('less', 'standard', 'more')),
    updated_at timestamptz default now() not null
);

-- 3. THREADS TABLE (Supports root posts, nested replies, and quote threads)
create table public.threads (
    id uuid default uuid_generate_v4() primary key,
    author_id uuid references public.profiles(id) on delete cascade not null,
    parent_id uuid references public.threads(id) on delete cascade,
    root_id uuid references public.threads(id) on delete cascade,
    quote_thread_id uuid references public.threads(id) on delete set null,
    content text not null check (char_length(content) <= 500),
    reply_policy text default 'everyone' check (reply_policy in ('everyone', 'following', 'mentioned')),
    replies_count int default 0 not null,
    reposts_count int default 0 not null,
    likes_count int default 0 not null,
    quotes_count int default 0 not null,
    is_pinned boolean default false not null,
    created_at timestamptz default now() not null,
    updated_at timestamptz default now() not null
);

-- 4. THREAD MEDIA TABLE (Carousel images/videos processed by C++ engine)
create table public.thread_media (
    id uuid default uuid_generate_v4() primary key,
    thread_id uuid references public.threads(id) on delete cascade not null,
    media_url text not null,
    media_type text not null check (media_type in ('image', 'video', 'gif')),
    width int,
    height int,
    alt_text text default '',
    position int default 0 not null,
    created_at timestamptz default now() not null
);

-- 5. SOCIAL INTERACTIONS: LIKES, REPOSTS, FOLLOWS, BLOCKS, MUTES
create table public.thread_likes (
    user_id uuid references public.profiles(id) on delete cascade not null,
    thread_id uuid references public.threads(id) on delete cascade not null,
    created_at timestamptz default now() not null,
    primary key (user_id, thread_id)
);

create table public.thread_reposts (
    user_id uuid references public.profiles(id) on delete cascade not null,
    thread_id uuid references public.threads(id) on delete cascade not null,
    created_at timestamptz default now() not null,
    primary key (user_id, thread_id)
);

create table public.follows (
    follower_id uuid references public.profiles(id) on delete cascade not null,
    following_id uuid references public.profiles(id) on delete cascade not null,
    status text default 'accepted' check (status in ('pending', 'accepted')),
    created_at timestamptz default now() not null,
    primary key (follower_id, following_id),
    check (follower_id <> following_id)
);

create table public.blocks (
    blocker_id uuid references public.profiles(id) on delete cascade not null,
    blocked_id uuid references public.profiles(id) on delete cascade not null,
    created_at timestamptz default now() not null,
    primary key (blocker_id, blocked_id),
    check (blocker_id <> blocked_id)
);

create table public.mutes (
    muter_id uuid references public.profiles(id) on delete cascade not null,
    muted_id uuid references public.profiles(id) on delete cascade not null,
    created_at timestamptz default now() not null,
    primary key (muter_id, muted_id),
    check (muter_id <> muted_id)
);

-- 6. INBOX / NOTIFICATIONS TABLE
create table public.notifications (
    id uuid default uuid_generate_v4() primary key,
    recipient_id uuid references public.profiles(id) on delete cascade not null,
    actor_id uuid references public.profiles(id) on delete cascade not null,
    type text not null check (type in ('like', 'reply', 'repost', 'quote', 'follow', 'mention')),
    thread_id uuid references public.threads(id) on delete cascade,
    is_read boolean default false not null,
    created_at timestamptz default now() not null
);

-- 7. PERFORMANCE INDEXES (For instant 120fps feed loading)
create index idx_threads_created_at on public.threads(created_at desc);
create index idx_threads_author_id on public.threads(author_id, created_at desc);
create index idx_threads_parent_id on public.threads(parent_id, created_at asc);
create index idx_notifications_recipient on public.notifications(recipient_id, created_at desc);
create index idx_follows_following on public.follows(following_id);
