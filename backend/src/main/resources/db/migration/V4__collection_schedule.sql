CREATE TABLE collection_schedule (
 id uuid PRIMARY KEY, store_id uuid NOT NULL REFERENCES store(id),
 run_at timestamptz NOT NULL, requested_by varchar(100) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 status varchar(16) NOT NULL DEFAULT 'SCHEDULED',
 batch_id uuid REFERENCES collection_batch(id),
 CHECK(status IN ('SCHEDULED','DISPATCHED','MISSED','CANCELLED'))
);
CREATE UNIQUE INDEX schedule_one_pending_store ON collection_schedule(store_id) WHERE status='SCHEDULED';
CREATE INDEX schedule_due ON collection_schedule(run_at) WHERE status='SCHEDULED';
