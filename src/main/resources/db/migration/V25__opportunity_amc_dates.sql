-- An Opportunity gets its own AMC (Annual Maintenance Contract) validity dates,
-- so a wrong date can be corrected on the Opportunity without touching the
-- Lead it came from. Until now Opportunities, Customers, exports and the AMC
-- WhatsApp reminders read the dates through the Lead (V23).
-- Existing rows start with their Lead's current dates, so nothing changes for
-- anyone on deploy. Both stay optional.
ALTER TABLE opportunities ADD COLUMN IF NOT EXISTS amc_from_date DATE;
ALTER TABLE opportunities ADD COLUMN IF NOT EXISTS amc_to_date DATE;

UPDATE opportunities o
   SET amc_from_date = l.amc_from_date,
       amc_to_date   = l.amc_to_date
  FROM leads l
 WHERE l.id = o.lead_id
   AND o.amc_from_date IS NULL
   AND o.amc_to_date IS NULL
   AND (l.amc_from_date IS NOT NULL OR l.amc_to_date IS NOT NULL);
