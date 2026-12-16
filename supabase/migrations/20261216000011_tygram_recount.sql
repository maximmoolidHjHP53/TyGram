-- Recount post and reply totals from the rows themselves, so profile and post counters match what the app shows.
update public.profiles p
   set threads_count = (select count(*) from public.threads t where t.author_id = p.id);

update public.threads t
   set replies_count = (select count(*) from public.threads r where r.parent_id = t.id);
