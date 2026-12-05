ALTER TABLE collection_schedule
 ADD COLUMN monthly_day integer CHECK(monthly_day BETWEEN 1 AND 31),
 ADD COLUMN monthly_hour integer CHECK(monthly_hour BETWEEN 0 AND 23),
 ADD COLUMN monthly_minute integer CHECK(monthly_minute BETWEEN 0 AND 59),
 ADD COLUMN monthly_period date,
 ADD CONSTRAINT schedule_monthly_complete CHECK (
 (monthly_day IS NULL AND monthly_hour IS NULL AND monthly_minute IS NULL AND monthly_period IS NULL)
 OR (monthly_day IS NOT NULL AND monthly_hour IS NOT NULL AND monthly_minute IS NOT NULL AND monthly_period IS NOT NULL)
 );
CREATE UNIQUE INDEX schedule_monthly_once ON collection_schedule(store_id,monthly_period)
 WHERE monthly_period IS NOT NULL AND status <> 'CANCELLED';
