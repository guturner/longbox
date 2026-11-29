-- Persistent sort order for containers and collection entries (FEAT-26)

-- Container ordering: sort_order is unique per user, 1-based
alter table container add column sort_order int;
update container c
set sort_order = (
    select count(*) + 1
    from container c2
    where c2.user_id = c.user_id
      and (c2.created_at, c2.id) < (c.created_at, c.id)
);
alter table container alter column sort_order set not null;
create unique index container_user_sort_order_idx on container (user_id, sort_order);

-- Entry ordering: sort_order is unique per (user, container), null for unassigned entries
alter table collection_entry add column sort_order int;
update collection_entry e
set sort_order = (
    select count(*) + 1
    from collection_entry e2
    where e2.user_id = e.user_id
      and e2.container_id is not distinct from e.container_id
      and (e2.added_at, e2.id) < (e.added_at, e.id)
);
create index collection_entry_sort_order_idx on collection_entry (user_id, container_id, sort_order);
