-- Auto-create profile and user_settings on new auth signup
create or replace function public.handle_new_user()
returns trigger as $$
begin
    insert into public.profiles (id, username, display_name)
    values (
        new.id,
        coalesce(new.raw_user_meta_data->>'username', 'user_' || substr(new.id::text, 1, 8)),
        coalesce(new.raw_user_meta_data->>'display_name', 'TyGram User')
    );
    insert into public.user_settings (user_id) values (new.id);
    return new;
end;
$$ language plpgsql security definer;

create trigger on_auth_user_created
    after insert on auth.users
    for each row execute procedure public.handle_new_user();

-- Atomic Like Counter + Notification Trigger
create or replace function public.handle_thread_like()
returns trigger as $$
declare
    thread_owner uuid;
begin
    if (TG_OP = 'INSERT') then
        update public.threads set likes_count = likes_count + 1 where id = new.thread_id returning author_id into thread_owner;
        if thread_owner is not null and thread_owner <> new.user_id then
            insert into public.notifications (recipient_id, actor_id, type, thread_id)
            values (thread_owner, new.user_id, 'like', new.thread_id);
        end if;
    elsif (TG_OP = 'DELETE') then
        update public.threads set likes_count = greatest(likes_count - 1, 0) where id = old.thread_id;
    end if;
    return null;
end;
$$ language plpgsql security definer;

create trigger on_thread_like_change
    after insert or delete on public.thread_likes
    for each row execute procedure public.handle_thread_like();

-- Atomic Reply Counter + Notification Trigger
create or replace function public.handle_thread_reply()
returns trigger as $$
declare
    parent_owner uuid;
begin
    if (TG_OP = 'INSERT') then
        update public.profiles set threads_count = threads_count + 1 where id = new.author_id;
        if new.parent_id is not null then
            update public.threads set replies_count = replies_count + 1 where id = new.parent_id returning author_id into parent_owner;
            if parent_owner is not null and parent_owner <> new.author_id then
                insert into public.notifications (recipient_id, actor_id, type, thread_id)
                values (parent_owner, new.author_id, 'reply', new.id);
            end if;
        end if;
    elsif (TG_OP = 'DELETE') then
        update public.profiles set threads_count = greatest(threads_count - 1, 0) where id = old.author_id;
        if old.parent_id is not null then
            update public.threads set replies_count = greatest(replies_count - 1, 0) where id = old.parent_id;
        end if;
    end if;
    return null;
end;
$$ language plpgsql security definer;

create trigger on_thread_reply_change
    after insert or delete on public.threads
    for each row execute procedure public.handle_thread_reply();
