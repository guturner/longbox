-- FIX-93: scans the catalog can't match, linked to their comic by hand.

-- A barcode the account has linked to a catalog issue itself. It files every copy with that barcode, now and on later
-- scans, ahead of the catalog: the catalog didn't recognise it, usually because its barcode for the issue is mistyped
-- or missing. owned_cover_name is what the barcode says about the cover and printing, worked out when it was linked.
create table barcode_link (
    user_id          uuid        not null references app_user (id) on delete cascade,
    code             text        not null check (code ~ '^[0-9]{12}([0-9]{5})?$'),
    issue_id         bigint      not null references catalog_issue (id),
    owned_cover_name text,
    created_at       timestamptz not null default now(),
    primary key (user_id, code)
);

-- A copy filed through one of those links. Its scanned_code stays the barcode actually scanned.
alter table collection_entry add column linked_by_hand boolean not null default false;
