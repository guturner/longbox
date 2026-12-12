-- FEAT-46: the user's own name for an arc on their list, to sort and search by. The arc keeps the catalog's name.
alter table user_story_arc add column alias text check (alias is null or length(alias) between 1 and 100);

-- The catalog arcs of a user's comics go on their list by themselves (FEAT-46). One the user took off it is noted
-- here, so it isn't added back; saving it again from the catalog clears the note.
create table dismissed_story_arc (
    user_id        uuid        not null references app_user (id) on delete cascade,
    catalog_source text        not null,
    catalog_id     bigint      not null,
    dismissed_at   timestamptz not null default now(),
    primary key (user_id, catalog_source, catalog_id)
);
