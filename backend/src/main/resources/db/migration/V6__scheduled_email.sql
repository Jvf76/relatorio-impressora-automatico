ALTER TABLE collection_schedule ADD COLUMN auto_recipient varchar(254);
ALTER TABLE collection_batch ADD COLUMN auto_send boolean NOT NULL DEFAULT false,
 ADD COLUMN mail_error varchar(60);
