CREATE TABLE collection_batch (
 id uuid PRIMARY KEY, created_at timestamptz NOT NULL DEFAULT now(), deadline timestamptz NOT NULL,
 requested_by varchar(100) NOT NULL, status varchar(24) NOT NULL DEFAULT 'COLLECTING',
 recipient varchar(254), send_started_at timestamptz, sent_at timestamptz, pdf bytea,
 CHECK (status IN ('COLLECTING','READY','QUEUED','SENDING','SENT','UNKNOWN'))
);
CREATE TABLE collection_task (
 id uuid PRIMARY KEY, batch_id uuid NOT NULL REFERENCES collection_batch(id),
 store_id uuid NOT NULL REFERENCES store(id), collector_id uuid REFERENCES collector(id),
 store_name varchar(120) NOT NULL, model varchar(80) NOT NULL, serial varchar(100) NOT NULL,
 status varchar(24) NOT NULL, error_code varchar(60), lease_until timestamptz,
 report_id uuid REFERENCES report(id), UNIQUE(batch_id,store_id),
 CHECK (status IN ('WAITING','COLLECTING','DONE','FAILED','UNAVAILABLE','UNSUPPORTED','EXPIRED'))
);
CREATE INDEX task_pending_collector ON collection_task(collector_id,status);
CREATE INDEX batch_time ON collection_batch(created_at DESC);
