-- FEAT-40: requests Longbox meant to send to each outside API, a minute at a time, for the API Monitor and for
-- estimating usage of providers that don't report their own. The server's, not any user's: the keys are shared.
-- minute is epoch minutes. Kept for eight days (the monitor's week, and a day before it for the longest window).
create table api_usage (
    provider text    not null,
    resource text    not null,
    minute   bigint  not null,
    outcome  text    not null check (outcome in ('SUCCEEDED', 'RATE_LIMITED', 'FAILED', 'HELD_BACK')),
    requests integer not null check (requests > 0),
    primary key (provider, resource, minute, outcome)
);

create index api_usage_minute on api_usage (minute);
