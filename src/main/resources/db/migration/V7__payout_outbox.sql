CREATE TABLE payout_outbox_event (
    id bigint unsigned NOT NULL AUTO_INCREMENT,
    event_id char(36) NOT NULL,
    event_type varchar(80) NOT NULL,
    business_key varchar(120) NOT NULL,
    payload json NOT NULL,
    created_at datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    published_at datetime(3) DEFAULT NULL,
    attempt_count int unsigned NOT NULL DEFAULT 0,
    last_error varchar(500) DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_payout_outbox_event_id (event_id),
    UNIQUE KEY uq_payout_outbox_business (event_type, business_key),
    KEY ix_payout_outbox_pending (published_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
