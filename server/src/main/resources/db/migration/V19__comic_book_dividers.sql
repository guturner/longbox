-- FEAT-47: dividers standing between the comics in a box, shared by every device on the account. position is the
-- divider's place among everything in the box, dividers included, from 0; each divider takes the room of one comic.
create table container_divider (
    id           uuid        primary key,
    container_id uuid        not null references container (id) on delete cascade,
    title        text        not null default '' check (length(title) <= 12),
    color        text        not null check (color in ('PINK', 'GREEN', 'YELLOW', 'BLUE', 'PURPLE', 'BLACK')),
    position     integer     not null check (position >= 0),
    created_at   timestamptz not null default now()
);
create index container_divider_container_idx on container_divider (container_id);
