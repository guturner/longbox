-- FIX-101: 1970s-80s newsstand books print a 2-digit periodical add-on (the issue's month) where direct-market
-- books print a 5-digit one, so a scanned code is 12 digits, 12 + 2, or 12 + 5.
alter table collection_entry drop constraint collection_entry_scanned_code_check;
alter table collection_entry add constraint collection_entry_scanned_code_check
    check (scanned_code ~ '^[0-9]{12}([0-9]{2}|[0-9]{5})?$');

alter table barcode_link drop constraint barcode_link_code_check;
alter table barcode_link add constraint barcode_link_code_check
    check (code ~ '^[0-9]{12}([0-9]{2}|[0-9]{5})?$');
