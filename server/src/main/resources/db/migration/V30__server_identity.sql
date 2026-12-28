-- FIX-103: which Longbox this is, whatever address it's reached at. An app that's given a new address asks for this, to
-- know whether it's the same server by another name or a different one. One row: the server makes it the first time it's asked.
create table server_identity (
    only_row boolean primary key default true check (only_row),
    id       uuid not null
);
