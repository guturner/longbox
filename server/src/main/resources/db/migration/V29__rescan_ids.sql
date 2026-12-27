-- DEBT-5: V2 keeps a scan's client-generated id on the entry it created. A scan of a comic already in the library
-- creates none: it adds a copy, or retries a failed lookup. Its id is kept here, so a replay isn't one more copy.
create table collection_rescan (
    user_id uuid not null references app_user (id) on delete cascade,
    client_mutation_id text not null,
    entry_id uuid not null references collection_entry (id) on delete cascade,
    is_copy boolean not null,
    primary key (user_id, client_mutation_id)
);
create index collection_rescan_entry_idx on collection_rescan (entry_id);
