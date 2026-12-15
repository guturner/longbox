-- FIX-99: the order the whole library shows in, the same on every device (a box keeps its own, on container.entry_sort).
-- Saved as container.entry_sort is ("TITLE asc,ISSUE_NUMBER desc"). No row means the default order.
create table library_sort (
    user_id    uuid        primary key references app_user (id) on delete cascade,
    entry_sort text        not null,
    updated_at timestamptz not null default now()
);
