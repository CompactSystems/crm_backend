-- An Opportunity gets its own assigned employee. Until now its owner was read
-- from its Lead; from now on the Opportunity is the owner of its own
-- assignment, so an Admin can reassign it without touching the Lead.
-- Existing rows start with the employee currently assigned to their Lead
-- (nothing changes for anyone on deploy). Nullable like leads.assigned_employee_id;
-- ON DELETE SET NULL mirrors the other employee references (see V22).
ALTER TABLE opportunities
    ADD COLUMN IF NOT EXISTS assigned_employee_id BIGINT NULL REFERENCES employees (id) ON DELETE SET NULL;

UPDATE opportunities o
   SET assigned_employee_id = l.assigned_employee_id
  FROM leads l
 WHERE l.id = o.lead_id
   AND o.assigned_employee_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_opportunities_assigned_employee_id ON opportunities (assigned_employee_id);
