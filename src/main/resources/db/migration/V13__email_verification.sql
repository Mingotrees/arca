-- Signup email verification: backfill existing users as verified so no current account is locked out.
ALTER TABLE users
    ADD COLUMN email_verified_at DATETIME(6) NULL AFTER deleted_at;

UPDATE users
SET email_verified_at = UTC_TIMESTAMP(6)
WHERE email_verified_at IS NULL;

-- Only SHA-256 digests are persisted; raw verification tokens and delivery URLs must never be stored.
CREATE TABLE email_verification_tokens (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    used_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    CONSTRAINT uk_email_verification_hash UNIQUE (token_hash),
    INDEX idx_email_verification_user (user_id, used_at, revoked_at),
    INDEX idx_email_verification_expiry (expires_at),
    CONSTRAINT fk_email_verification_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
