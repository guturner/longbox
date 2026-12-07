-- Shelves hold 6 containers instead of 3 (FEAT-34). Renumber every container's 1-based slot so it
-- stays on the same shelf, in the same place: shelf n now starts at slot 6(n - 1) + 1.
-- Done in two steps through negative numbers, so no row ever takes a slot another row still holds
-- (container_user_sort_order_idx is unique and checked row by row).
update container
set sort_order = -(((sort_order - 1) / 3) * 6 + (sort_order - 1) % 3 + 1)
where sort_order > 0;

update container
set sort_order = -sort_order
where sort_order < 0;
