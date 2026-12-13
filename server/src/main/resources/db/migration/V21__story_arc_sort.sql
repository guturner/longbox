-- FIX-98: the order the user's arcs list shows in, the same on every device. No row means the default (by alias, A to Z).
create table story_arc_sort (
    user_id    uuid        primary key references app_user (id) on delete cascade,
    field      text        not null check (field in ('NAME', 'ALIAS')),
    ascending  boolean     not null,
    updated_at timestamptz not null default now()
);
