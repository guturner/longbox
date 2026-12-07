-- Boxes now hold at most 150 comics (short box) or 300 (long box), and a full box takes no more
-- (FIX-72). Boxes filled past those limits before they were enforced keep their first comics, by
-- when they were added; the rest move to a new long box named "Overflow". If one Overflow box isn't
-- enough, "Overflow 2", "Overflow 3"… follow. A name the user already gave a long box is skipped.
-- Stacks have no limit and are left alone.
do $$
declare
    account   record;
    extra     record;
    box_id    uuid;
    room      int;
    suffix    int;
    box_name  text;
    next_slot int;
begin
    for account in
        select distinct ranked.user_id
        from (
            select c.user_id,
                   row_number() over (partition by c.id order by e.added_at, e.id) as position,
                   case c.kind when 'SHORT_BOX' then 150 else 300 end as capacity
            from collection_entry e
            join container c on c.id = e.container_id
            where c.kind in ('SHORT_BOX', 'LONG_BOX')
        ) ranked
        where ranked.position > ranked.capacity
    loop
        room := 0;
        suffix := 1;

        -- The extra comics, box by box in shelf order, oldest first within each box.
        for extra in
            select ranked.id
            from (
                select e.id, e.added_at, c.sort_order, c.created_at, c.id as container_id,
                       row_number() over (partition by c.id order by e.added_at, e.id) as position,
                       case c.kind when 'SHORT_BOX' then 150 else 300 end as capacity
                from collection_entry e
                join container c on c.id = e.container_id
                where c.user_id = account.user_id and c.kind in ('SHORT_BOX', 'LONG_BOX')
            ) ranked
            where ranked.position > ranked.capacity
            order by ranked.sort_order, ranked.created_at, ranked.container_id, ranked.added_at, ranked.id
        loop
            if room = 0 then
                -- The next free name: (user_id, name, kind) is unique.
                loop
                    box_name := case when suffix = 1 then 'Overflow' else 'Overflow ' || suffix end;
                    suffix := suffix + 1;
                    exit when not exists (
                        select 1 from container where user_id = account.user_id and kind = 'LONG_BOX' and name = box_name
                    );
                end loop;

                -- The first empty shelf slot, as a new container takes (sort_order is the 1-based slot).
                select min(s) into next_slot
                from generate_series(1, (select count(*) + 1 from container where user_id = account.user_id)) s
                where not exists (select 1 from container where user_id = account.user_id and sort_order = s);

                box_id := gen_random_uuid();
                insert into container (id, user_id, name, kind, sort_order)
                values (box_id, account.user_id, box_name, 'LONG_BOX', next_slot);
                room := 300;
            end if;

            -- Status stays as it is: IN_BOX for a box, and a scan still awaiting lookup stays queued.
            update collection_entry set container_id = box_id where id = extra.id;
            room := room - 1;
        end loop;
    end loop;
end $$;
