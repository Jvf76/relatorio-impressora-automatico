ALTER TABLE store ADD COLUMN send_minute integer NOT NULL DEFAULT 0 CHECK(send_minute BETWEEN 0 AND 59);
