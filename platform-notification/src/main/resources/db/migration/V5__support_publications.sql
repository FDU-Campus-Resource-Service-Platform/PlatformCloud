CREATE TABLE support_publications (
    module_code VARCHAR(64) NOT NULL,
    request_id VARCHAR(64) NOT NULL,
    fingerprint CHAR(64) NOT NULL,
    delivered TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (module_code, request_id)
);
