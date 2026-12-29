CREATE TABLE identity_organizations (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    parent_id BIGINT NULL,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_organization_code UNIQUE (code),
    CONSTRAINT fk_organization_parent FOREIGN KEY (parent_id) REFERENCES identity_organizations (id)
);

CREATE TABLE identity_user_organizations (
    user_id BIGINT NOT NULL,
    organization_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, organization_id),
    CONSTRAINT fk_membership_user FOREIGN KEY (user_id) REFERENCES identity_users (id),
    CONSTRAINT fk_membership_org FOREIGN KEY (organization_id) REFERENCES identity_organizations (id)
);
CREATE INDEX idx_memberships_org ON identity_user_organizations (organization_id, user_id);
