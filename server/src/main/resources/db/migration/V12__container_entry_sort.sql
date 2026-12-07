-- How each container's comics are ordered, saved for the account so every device shows the same
-- order (FIX-64). Levels as "FIELD asc|desc", comma separated, e.g. "TITLE asc,ISSUE_NUMBER asc";
-- null for the default order.
alter table container add column entry_sort text;
