-- Unnamed containers name themselves from the first and last titles inside (FEAT-37). auto_named marks
-- a container whose name is worked out rather than typed: it's replaced each time the container is
-- resorted, and kept when the user names the container themselves.
alter table container add column auto_named boolean not null default false;

-- Names stay unique per kind only when the user typed them: two boxes of Batman are both BATMA, and two
-- new unnamed boxes are both "New Short Box". The original constraint was declared inline, so find it.
DO $$
DECLARE
    con_name TEXT;
BEGIN
    SELECT conname INTO con_name
    FROM pg_constraint
    WHERE conrelid = 'container'::regclass AND contype = 'u'
      AND pg_get_constraintdef(oid) = 'UNIQUE (user_id, name, kind)';
    IF con_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE container DROP CONSTRAINT %I', con_name);
    END IF;
END $$;

create unique index container_user_name_kind_idx on container (user_id, name, kind) where not auto_named;
