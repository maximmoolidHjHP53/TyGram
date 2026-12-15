-- Trigger for Follows & Mutual "Follow Back" Detection
create or replace function public.handle_new_follow_notification()
returns trigger as $$
begin
    if (TG_OP = 'INSERT') then
        update public.profiles set followers_count = followers_count + 1 where id = new.following_id;
        update public.profiles set following_count = following_count + 1 where id = new.follower_id;

        if new.follower_id <> new.following_id then
            insert into public.notifications (recipient_id, actor_id, type)
            values (new.following_id, new.follower_id, 'follow');
        end if;
    elsif (TG_OP = 'DELETE') then
        update public.profiles set followers_count = greatest(followers_count - 1, 0) where id = old.following_id;
        update public.profiles set following_count = greatest(following_count - 1, 0) where id = old.follower_id;
    end if;
    return null;
end;
$$ language plpgsql security definer;

drop trigger if exists on_follow_change on public.follows;
create trigger on_follow_change
    after insert or delete on public.follows
    for each row execute procedure public.handle_new_follow_notification();

-- Trigger for Reposts Counter + Notification
create or replace function public.handle_thread_repost_notification()
returns trigger as $$
declare
    thread_owner uuid;
begin
    if (TG_OP = 'INSERT') then
        update public.threads set reposts_count = reposts_count + 1 where id = new.thread_id returning author_id into thread_owner;
        if thread_owner is not null and thread_owner <> new.user_id then
            insert into public.notifications (recipient_id, actor_id, type, thread_id)
            values (thread_owner, new.user_id, 'repost', new.thread_id);
        end if;
    elsif (TG_OP = 'DELETE') then
        update public.threads set reposts_count = greatest(reposts_count - 1, 0) where id = old.thread_id;
    end if;
    return null;
end;
$$ language plpgsql security definer;

drop trigger if exists on_thread_repost_change on public.thread_reposts;
create trigger on_thread_repost_change
    after insert or delete on public.thread_reposts
    for each row execute procedure public.handle_thread_repost_notification();
