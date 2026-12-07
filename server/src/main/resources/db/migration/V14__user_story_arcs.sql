-- The account's list of story arcs (FEAT-33), the same on every device: Metron arcs the user saved
-- (catalog_id set) and arcs of their own. Both keep Metron's fields (name, description, image),
-- plus an optional colour for the badge on their comics.
create table user_story_arc (
    id          uuid        primary key,
    user_id     uuid        not null references app_user (id) on delete cascade,
    name        text        not null,
    description text,
    image_url   text,
    color       text        check (color in ('VIOLET', 'BLUE', 'GREEN', 'YELLOW', 'ORANGE', 'RED', 'PINK')),
    catalog_id  bigint,
    created_at  timestamptz not null default now()
);
create index user_story_arc_user_idx on user_story_arc (user_id);

-- A Metron arc goes on the list once, and two arcs of the user's own can't share a name.
create unique index user_story_arc_catalog_idx on user_story_arc (user_id, catalog_id) where catalog_id is not null;
create unique index user_story_arc_name_idx on user_story_arc (user_id, lower(name)) where catalog_id is null;

-- Comics the user attached an arc to by hand. Deleting the arc or the comic takes the row with it.
create table entry_story_arc (
    entry_id uuid not null references collection_entry (id) on delete cascade,
    arc_id   uuid not null references user_story_arc (id) on delete cascade,
    primary key (entry_id, arc_id)
);
create index entry_story_arc_arc_idx on entry_story_arc (arc_id);
