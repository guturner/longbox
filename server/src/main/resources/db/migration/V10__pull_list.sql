-- The pull list belongs to the account, so every device shows the same one (FIX-70)

-- One row per entry. entry_key is what makes an entry distinct (one per publisher, one per series
-- and issue range); entry is the entry itself as contract JSON, so new optional fields need no migration.
create table pull_list_entry (
    user_id    uuid        not null references app_user (id) on delete cascade,
    entry_key  text        not null,
    entry      text        not null,
    created_at timestamptz not null default now(),
    primary key (user_id, entry_key)
);

-- Comics marked picked up or skipped for a release week.
create table pull_list_mark (
    user_id       uuid   not null references app_user (id) on delete cascade,
    week_start    date   not null,
    comic_book_id bigint not null,
    kind          text   not null check (kind in ('PICKED_UP', 'SKIPPED')),
    primary key (user_id, week_start, comic_book_id, kind)
);
