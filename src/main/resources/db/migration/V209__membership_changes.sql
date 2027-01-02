-- The saga for leaving, removing and archiving: settlement confirms the zero balance before the change happens
-- (R11, L4; design 2027-01-01-move-group of the sharewise repository, section 7).

-- A change settlement is asked about. Deleted when it ends, so a late or repeated answer finds nothing.
CREATE TABLE membership_changes (
    id                 UUID        PRIMARY KEY,
    group_id           UUID        NOT NULL REFERENCES groups (id),
    change             VARCHAR(30) NOT NULL,
    -- who leaves or is removed; null for an archive
    member_id          UUID,
    requested_by       UUID        NOT NULL,
    -- what settlement was asked about; once it says these are booked, their approvals are deleted
    booking_references UUID[]      NOT NULL,
    started_at         TIMESTAMPTZ NOT NULL,
    -- one change per person, and one archive (member_id null) per group
    CONSTRAINT uq_membership_changes_group_member UNIQUE NULLS NOT DISTINCT (group_id, member_id)
);

-- The approval list: bookings whose check was answered and that settlement may not have booked yet.
CREATE TABLE expense_approvals (
    booking_reference UUID   PRIMARY KEY,
    group_id          UUID   NOT NULL REFERENCES groups (id),
    -- the payer and the participants
    people            UUID[] NOT NULL
);

CREATE INDEX ix_expense_approvals_group ON expense_approvals (group_id);

-- Bookings that expense gave up before their check arrived here: such a check must not write an approval any more.
CREATE TABLE rejected_bookings (
    booking_reference UUID PRIMARY KEY
);

-- The balance flag is not read or written any more. Its columns stay for one release, so this one can be rolled back.
ALTER TABLE memberships ALTER COLUMN has_zero_balance SET DEFAULT TRUE;
