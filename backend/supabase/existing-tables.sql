-- Runs the LifeLine backend on the existing VORTEX tables.
--
--   boxes        -> households   (view over boxes, plus added columns)
--   alert_events -> alerts       (view over alert_events, plus added columns)
--   buttons      -> unchanged, used to translate button presses to event names
--   alert_state  -> unchanged, kept up to date by a trigger
--   new: resources, assignments, users, audit_log (nothing existing can hold these)
--
-- Additive: no table, column or row is dropped. Use this INSTEAD OF schema.sql on Supabase.
-- Run once, as the postgres role.

begin;

------------------------------------------------------------------ boxes -> households
alter table public.boxes
  add column landmark text not null default '',
  add column lat double precision,
  add column lon double precision,
  add column contact2_name text not null default '',
  add column dependency text not null default 'UNKNOWN',
  add column can_walk boolean not null default false,
  add column backup_hours double precision,
  add column next_dialysis_due timestamptz,
  add column consent boolean not null default false,
  add column verified boolean not null default true,
  add column password_hash text,
  add column must_change_password boolean not null default true,
  add column failed_logins integer not null default 0,
  add column locked_until timestamptz;

create function public.lifeline_dependency(equipment text) returns text
language sql immutable set search_path = '' as $$
  select case equipment
    when 'Ventilator' then 'VENTILATOR' when 'Wheelchair' then 'WHEELCHAIR'
    when 'Oxygen Cylinder' then 'OXYGEN' when 'Dialysis Machine' then 'DIALYSIS'
    else 'UNKNOWN' end
$$;

create function public.lifeline_equipment(dependency text) returns text
language sql immutable set search_path = '' as $$
  select case dependency
    when 'VENTILATOR' then 'Ventilator' when 'WHEELCHAIR' then 'Wheelchair'
    when 'OXYGEN' then 'Oxygen Cylinder' when 'DIALYSIS' then 'Dialysis Machine' end
$$;

-- "Inverter, 3 hours" -> 3, "No backup" -> 0, anything without a duration -> null (unknown)
create function public.lifeline_backup_hours(description text) returns double precision
language sql immutable set search_path = '' as $$
  select case
    when description ~* '^\s*no backup\s*$' then 0
    else substring(description from '(?i)([0-9]+(?:\.[0-9]+)?)\s*hours?')::double precision end
$$;

update public.boxes set
  dependency = public.lifeline_dependency(home_equipment_used),
  backup_hours = public.lifeline_backup_hours(home_equipment_power_backup),
  location = coalesce(location, ''),
  contact_no_2 = coalesce(contact_no_2, ''),
  additional_info = coalesce(additional_info, '');

-- Keeps the old columns and the new ones in agreement, whichever side is edited.
create function public.lifeline_box_fields() returns trigger
language plpgsql set search_path = '' as $$
begin
  new.location := coalesce(new.location, '');
  new.contact_no_2 := coalesce(new.contact_no_2, '');
  new.additional_info := coalesce(new.additional_info, '');
  if tg_op = 'INSERT' then
    if new.dependency = 'UNKNOWN' then new.dependency := public.lifeline_dependency(new.home_equipment_used);
    else new.home_equipment_used := public.lifeline_equipment(new.dependency);
    end if;
    new.backup_hours := coalesce(new.backup_hours, public.lifeline_backup_hours(new.home_equipment_power_backup));
  else
    if new.dependency is distinct from old.dependency then
      new.home_equipment_used := public.lifeline_equipment(new.dependency);
    elsif new.home_equipment_used is distinct from old.home_equipment_used then
      new.dependency := public.lifeline_dependency(new.home_equipment_used);
    end if;
    if new.home_equipment_power_backup is distinct from old.home_equipment_power_backup
       and new.backup_hours is not distinct from old.backup_hours then
      new.backup_hours := public.lifeline_backup_hours(new.home_equipment_power_backup);
    end if;
  end if;
  return new;
end $$;

create trigger boxes_lifeline_fields before insert or update on public.boxes
  for each row execute function public.lifeline_box_fields();

create view public.households with (security_invoker = true) as
  select box_id, location as address, additional_info as floor, landmark, lat, lon,
         name as contact1_name, contact_no_1 as contact1_phone, contact2_name, contact_no_2 as contact2_phone,
         dependency, can_walk, backup_hours, next_dialysis_due, consent, verified, updated_at,
         password_hash, must_change_password, failed_logins, locked_until
  from public.boxes;

-- boxes requires these two; a quick-help request arrives without them.
alter view public.households alter column contact1_name set default '';
alter view public.households alter column contact1_phone set default '';

------------------------------------------------------------- alert_events -> alerts
alter table public.alert_events
  alter column button_id drop not null,          -- power cuts and check-ins have no button
  alter column seq set default 0,
  add column event text check (event in ('VENTILATOR','DIALYSIS','OXYGEN','WHEELCHAIR','EVACUATE','CANCEL','POWER_OFF','POWER_ON','CHECKIN')),
  add column msg_no bigint,
  add column pressed_at timestamptz,
  add column route text not null default 'lora',
  add column lat double precision,
  add column lon double precision,
  add column live boolean not null default false,
  add column mains boolean,
  add column outage_s integer not null default 0,
  add column box_batt integer,
  add column remote_batt integer,
  add column age_s integer not null default 0,
  add column status text not null default 'New' check (status in ('New','Assigned','Reached','Closed')),
  add column withdrawn boolean not null default false,
  add column created_at timestamptz not null default now(),
  add column priority_override text;

create unique index alert_events_box_msg_key on public.alert_events (box_id, msg_no);

create function public.lifeline_event_fields() returns trigger
language plpgsql set search_path = '' as $$
begin
  if new.event is null then
    select case b.name
      when 'OXYGEN CYLINDER' then 'OXYGEN' when 'WHEELCHAIR PATIENT' then 'WHEELCHAIR' else b.name end
      into new.event from public.buttons b where b.id = new.button_id;
  elsif new.button_id is null then
    select b.id into new.button_id from public.buttons b
      where b.name = case new.event
        when 'OXYGEN' then 'OXYGEN CYLINDER' when 'WHEELCHAIR' then 'WHEELCHAIR PATIENT' else new.event end;
  end if;
  if new.event is null then raise exception 'alert_events needs a known button_id or event'; end if;
  -- Rows written directly (not through the backend) have no message number; negatives never clash with a device's.
  new.msg_no := coalesce(new.msg_no, -new.id);
  new.pressed_at := coalesce(new.pressed_at, new.received_at);
  -- An alert from a box nobody registered must still be saved; it shows as unverified.
  insert into public.boxes (box_id, name, contact_no_1, verified)
    values (new.box_id, '', '', false) on conflict (box_id) do nothing;
  return new;
end $$;

create trigger alert_events_lifeline_fields before insert on public.alert_events
  for each row execute function public.lifeline_event_fields();

create view public.alerts with (security_invoker = true) as
  select id, box_id, msg_no, event, pressed_at, received_at, route, lat, lon, live, mains,
         outage_s, box_batt, remote_batt, age_s, status, withdrawn, created_at, priority_override
  from public.alert_events
  where not is_duplicate;

------------------------------------------------------------------------- new tables
create table public.resources (
  id bigint generated by default as identity primary key,
  type text not null, location text not null default '', available integer not null default 1
);
create table public.assignments (
  id bigint generated by default as identity primary key,
  alert_id bigint not null references public.alert_events(id),
  resource_id bigint not null references public.resources(id),
  status text not null default 'Assigned',
  created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create table public.users (
  id bigint generated by default as identity primary key,
  username text unique not null, role text not null default 'responder', password_hash text not null,
  active boolean not null default true, failed_logins integer not null default 0, locked_until timestamptz
);
create table public.audit_log (
  id bigint generated by default as identity primary key,
  actor text not null, action text not null, target text not null, time timestamptz not null default now()
);
alter table public.resources enable row level security;
alter table public.assignments enable row level security;
alter table public.users enable row level security;
alter table public.audit_log enable row level security;

-- Only the backend talks to these; the public API roles get nothing.
revoke all on public.households, public.alerts, public.resources, public.assignments, public.users, public.audit_log
  from anon, authenticated;

--------------------------------------------------------- keep alert_state up to date
create function public.lifeline_refresh_alert_state() returns trigger
language plpgsql set search_path = '' as $$
begin
  -- A CANCEL written directly to the table withdraws the latest open request, as the API does.
  if tg_op = 'INSERT' and new.event = 'CANCEL' and new.msg_no = -new.id and not new.is_duplicate then
    update public.alert_events set withdrawn = true where id = (
      select id from public.alert_events
      where box_id = new.box_id and not withdrawn and not is_duplicate and status <> 'Closed'
        and event in ('VENTILATOR','DIALYSIS','OXYGEN','WHEELCHAIR','EVACUATE')
      order by received_at desc, id desc limit 1);
  end if;
  update public.alert_state s set
    ventilator = x.ventilator, dialysis = x.dialysis, oxygen = x.oxygen,
    wheelchair = x.wheelchair, evacuate = x.evacuate, updated_at = now()
  from (
    select coalesce(bool_or(event = 'VENTILATOR'), false) as ventilator,
           coalesce(bool_or(event = 'DIALYSIS'), false) as dialysis,
           coalesce(bool_or(event = 'OXYGEN'), false) as oxygen,
           coalesce(bool_or(event = 'WHEELCHAIR'), false) as wheelchair,
           coalesce(bool_or(event = 'EVACUATE'), false) as evacuate
    from public.alert_events
    where box_id = new.box_id and not withdrawn and not is_duplicate and status <> 'Closed'
  ) x
  where s.box_id = new.box_id;
  return null;
end $$;

create trigger alert_events_lifeline_state after insert or update of status, withdrawn on public.alert_events
  for each row execute function public.lifeline_refresh_alert_state();

commit;
