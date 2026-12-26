-- FEAT-52: a scan's catalog lookup can be paused, resumed or stopped from the Tasks screen.
-- QUEUED is looked up when it's due, as before. PAUSED is held until resumed. STOPPED is never looked up again unless
-- it's scanned again, or unlinked from the comic it was linked to by hand.
alter table collection_entry add column lookup_state text not null default 'QUEUED'
    check (lookup_state in ('QUEUED', 'PAUSED', 'STOPPED'));
