ALTER TABLE posts
    ADD COLUMN is_announcement BOOLEAN NOT NULL DEFAULT FALSE,
    ADD INDEX idx_posts_search_announcement (is_deleted, is_latest_version, status, is_announcement, created_at, id);
