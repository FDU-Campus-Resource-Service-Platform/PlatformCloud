-- 即使释放先于占用到达，也保留释放凭据，阻止旧请求重新占用。
CREATE TABLE seat_classroom_releases (
    application_id VARCHAR(36) PRIMARY KEY,
    room_id BIGINT NOT NULL,
    starts_at DATETIME NOT NULL,
    ends_at DATETIME NOT NULL,
    released_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (starts_at < ends_at)
) ENGINE=InnoDB;
