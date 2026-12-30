-- FEAT-55: comics can be added by title and number, so one from before barcodes has no scanned code.
alter table collection_entry alter column scanned_code drop not null;

-- Without a barcode there's nothing to look up, so such a copy has to know its comic from the start.
alter table collection_entry add constraint collection_entry_known_check
    check (scanned_code is not null or (issue_id is not null and status not in ('PENDING', 'LOOKUP_FAILED')));

-- Adding the same issue this way again is another copy of it, as scanning the same barcode again is.
create unique index collection_entry_no_barcode_idx on collection_entry (user_id, issue_id) where scanned_code is null;
