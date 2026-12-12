CREATE TABLE IF NOT EXISTS notification (
 event_id VARCHAR(36) PRIMARY KEY,
 owner_id VARCHAR(255) NOT NULL,
 reference VARCHAR(36) NOT NULL,
 status VARCHAR(10) NOT NULL,
 reason VARCHAR(1000) NOT NULL,
 occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS notification_owner ON notification(owner_id, occurred_at);
