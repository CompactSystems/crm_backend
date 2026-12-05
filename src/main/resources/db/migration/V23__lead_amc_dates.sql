-- AMC (Annual Maintenance Contract) validity period on Leads: two optional
-- calendar dates. Existing rows stay NULL. Opportunities and Customers read
-- them through their linked Lead, so nothing is added to those tables.
ALTER TABLE leads ADD COLUMN IF NOT EXISTS amc_from_date DATE;
ALTER TABLE leads ADD COLUMN IF NOT EXISTS amc_to_date DATE;
