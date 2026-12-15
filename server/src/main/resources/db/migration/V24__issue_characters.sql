-- FEAT-49: who appears in each issue, as ComicVine credits them ([{"id":1699,"name":"Batman","source":"comicvine"}]).
-- Null for rows looked up before FEAT-49, which the background refresh asks ComicVine about again while it
-- answers the characters job; an empty array is a real "nobody".
alter table integration_issue_details add column characters jsonb;
