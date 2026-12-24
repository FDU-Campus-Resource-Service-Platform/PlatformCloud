CREATE TABLE classroom_bookings (
    id VARCHAR(36) PRIMARY KEY,
    applicant_id BIGINT NOT NULL,
    room_id BIGINT NOT NULL,
    purpose VARCHAR(300) NOT NULL,
    starts_at DATETIME NOT NULL,
    ends_at DATETIME NOT NULL,
    status VARCHAR(32) NOT NULL,
    first_reviewer BIGINT,
    first_comment VARCHAR(300),
    first_reviewed_at DATETIME,
    final_reviewer BIGINT,
    final_comment VARCHAR(300),
    final_reviewed_at DATETIME,
    CHECK (starts_at < ends_at)
) ENGINE=InnoDB;
CREATE INDEX idx_classroom_expiry ON classroom_bookings(status, starts_at);
CREATE INDEX idx_classroom_owner ON classroom_bookings(applicant_id, starts_at, id);
