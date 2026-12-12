-- eBay sellers whose listings Price Check shows first (FEAT-42). Per account, so every device
-- shares one list; position keeps the order the user gave.
create table preferred_seller (
    user_id    uuid        not null references app_user (id) on delete cascade,
    username   text        not null,
    position   int         not null,
    created_at timestamptz not null default now(),
    primary key (user_id, position)
);

-- eBay usernames aren't case-sensitive, so "MyComicShop" and "mycomicshop" are the same seller.
create unique index preferred_seller_username_idx on preferred_seller (user_id, lower(username));
