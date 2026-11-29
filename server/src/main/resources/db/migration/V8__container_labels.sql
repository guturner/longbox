-- Container personalisation labels (FEAT-25)
alter table container
    add column label_logo          text check (label_logo in ('DC','MARVEL','BATMAN','CONAN','DYNAMITE','TITAN_BOOKS')),
    add column label_text          text,
    add column label_text_position text check (label_text_position in ('NONE','ABOVE','BELOW')),
    add column label_show_in_qr    boolean not null default true;
