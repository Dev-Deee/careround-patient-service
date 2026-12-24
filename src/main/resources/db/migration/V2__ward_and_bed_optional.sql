-- A discharged patient has neither. Databases from before Phase 10c still refuse that; on every other one this changes nothing.
ALTER TABLE patients ALTER COLUMN ward_id DROP NOT NULL;
ALTER TABLE patients ALTER COLUMN bed_number DROP NOT NULL;
