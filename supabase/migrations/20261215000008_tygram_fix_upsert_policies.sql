-- Upserts (on_conflict=id) need INSERT policies, otherwise profile and settings saves fail silently.
create policy "Users insert own profile"
    on public.profiles for insert with check (auth.uid() = id);
create policy "Users insert own settings"
    on public.user_settings for insert with check (auth.uid() = user_id);
