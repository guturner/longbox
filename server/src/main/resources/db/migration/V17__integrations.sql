-- FEAT-45: ComicVine integration, and catalogs that can be switched in integrations.yml.

-- Metron records each issue's and arc's ComicVine id. cross_refs_at says when it was read: rows cached before
-- FEAT-45 have none yet, so the next lookup fetches the issue again rather than taking "no ComicVine id" as an answer.
alter table catalog_issue add column cv_id bigint, add column cross_refs_at timestamptz;
alter table catalog_arc add column cv_id bigint, add column cross_refs_at timestamptz;

-- A saved catalog arc's id is only unique within its catalog: every arc saved so far is Metron's.
alter table user_story_arc add column catalog_source text not null default 'metron'
    check (catalog_source ~ '^[a-z][a-z0-9-]{0,31}$');
drop index user_story_arc_catalog_idx;
create unique index user_story_arc_catalog_idx on user_story_arc (user_id, catalog_source, catalog_id) where catalog_id is not null;

-- What a provider other than the catalog knows about the catalog's issues (summary, story arcs), keyed by the
-- catalog's issue id. Both null: the provider has nothing for the issue, so it isn't asked again until it expires.
create table integration_issue_details (
    source      text        not null,
    issue_id    bigint      not null,
    summary     text,
    story_arcs  jsonb,
    fetched_at  timestamptz not null default now(),
    primary key (source, issue_id)
);

-- Story arcs from a provider other than Metron (whose arcs stay in catalog_arc), as StoryArcDto JSON.
create table integration_story_arc (
    source     text        not null,
    arc_id     bigint      not null,
    payload    jsonb       not null,
    fetched_at timestamptz not null default now(),
    primary key (source, arc_id)
);
