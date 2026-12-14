create table public.thread_polls (
    thread_id uuid references public.threads(id) on delete cascade primary key,
    question text not null check (char_length(question) <= 200),
    is_multiple_choice boolean default false not null,
    is_quiz boolean default false not null,
    correct_option_index int,
    total_votes int default 0 not null,
    expires_at timestamptz,
    created_at timestamptz default now() not null
);

create table public.poll_options (
    id uuid default uuid_generate_v4() primary key,
    thread_id uuid references public.thread_polls(thread_id) on delete cascade not null,
    option_index int not null,
    label text not null check (char_length(label) >= 1 and char_length(label) <= 100),
    votes_count int default 0 not null,
    unique (thread_id, option_index)
);

create table public.poll_votes (
    user_id uuid references public.profiles(id) on delete cascade not null,
    thread_id uuid references public.thread_polls(thread_id) on delete cascade not null,
    option_id uuid references public.poll_options(id) on delete cascade not null,
    created_at timestamptz default now() not null,
    primary key (user_id, thread_id, option_id)
);

alter table public.thread_polls enable row level security;
alter table public.poll_options enable row level security;
alter table public.poll_votes enable row level security;

create policy "Polls viewable by everyone" on public.thread_polls for select using (true);
create policy "Authors create polls" on public.thread_polls for insert with check (
    exists (select 1 from public.threads where id = thread_id and author_id = auth.uid())
);
create policy "Poll options viewable by everyone" on public.poll_options for select using (true);
create policy "Authors create poll options" on public.poll_options for insert with check (
    exists (select 1 from public.threads where id = thread_id and author_id = auth.uid())
);
create policy "Poll votes viewable by everyone" on public.poll_votes for select using (true);
create policy "Users cast own votes" on public.poll_votes for insert with check (auth.uid() = user_id);
create policy "Users retract own votes" on public.poll_votes for delete using (auth.uid() = user_id);

create or replace function public.handle_poll_vote()
returns trigger as $$
begin
    if (TG_OP = 'INSERT') then
        update public.poll_options set votes_count = votes_count + 1 where id = new.option_id;
        update public.thread_polls set total_votes = total_votes + 1 where thread_id = new.thread_id;
    elsif (TG_OP = 'DELETE') then
        update public.poll_options set votes_count = greatest(votes_count - 1, 0) where id = old.option_id;
        update public.thread_polls set total_votes = greatest(total_votes - 1, 0) where thread_id = old.thread_id;
    end if;
    return null;
end;
$$ language plpgsql security definer;

create trigger on_poll_vote_change
    after insert or delete on public.poll_votes
    for each row execute procedure public.handle_poll_vote();
