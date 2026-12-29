-- 每份 M2 申请保留唯一回执，只有 CONFIRMED 参与时段排他。
CREATE TABLE seat_classroom_occupancies (
    application_id VARCHAR(36) PRIMARY KEY,
    room_id BIGINT NOT NULL,
    starts_at DATETIME NOT NULL,
    ends_at DATETIME NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_classroom_occupancy_interval CHECK (starts_at < ends_at),
    CONSTRAINT ck_classroom_occupancy_outcome CHECK (outcome IN ('CONFIRMED','CONFLICT','EXPIRED'))
) ENGINE=InnoDB;

CREATE INDEX idx_classroom_room_interval ON seat_classroom_occupancies(room_id, outcome, starts_at, ends_at);
