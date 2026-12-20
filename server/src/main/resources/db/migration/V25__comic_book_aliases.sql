-- FEAT-48: the user's own title and issue number for an issue, to sort and search their copies by, as an arc's
-- alias is for the arc (V18). One per issue, on every copy of it; the catalog's title and number stay as they are.
-- A row with neither part isn't kept: taking both off deletes it.
create table comic_book_alias (
    user_id            uuid        not null references app_user (id) on delete cascade,
    issue_id           bigint      not null,
    title_alias        text        check (title_alias is null or length(title_alias) between 1 and 100),
    issue_number_alias text        check (issue_number_alias is null or length(issue_number_alias) between 1 and 20),
    updated_at         timestamptz not null default now(),
    primary key (user_id, issue_id),
    check (title_alias is not null or issue_number_alias is not null)
);
