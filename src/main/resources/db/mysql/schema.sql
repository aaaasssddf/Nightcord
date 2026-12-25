CREATE TABLE IF NOT EXISTS sites (
    id VARCHAR(36) PRIMARY KEY NOT NULL,
    site_key VARCHAR(100) NOT NULL UNIQUE,
    name VARCHAR(200) NOT NULL,
    created_at BIGINT NOT NULL,
    CHECK (char_length(trim(site_key)) BETWEEN 1 AND 100),
    CHECK (char_length(trim(name)) BETWEEN 1 AND 200)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE IF NOT EXISTS pages (
    id VARCHAR(36) PRIMARY KEY NOT NULL,
    site_id VARCHAR(36) NOT NULL,
    external_id VARCHAR(200) NOT NULL,
    title VARCHAR(300) NOT NULL DEFAULT '',
    canonical_url VARCHAR(2048) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    CONSTRAINT uq_pages_site_external UNIQUE (site_id, external_id),
    FOREIGN KEY (site_id) REFERENCES sites(id) ON DELETE RESTRICT,
    CHECK (char_length(trim(external_id)) BETWEEN 1 AND 200),
    CHECK (updated_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 首次浏览可能早于第一条评论，计数不依赖评论区是否已创建。
CREATE TABLE IF NOT EXISTS page_views (
    site_key VARCHAR(100) NOT NULL,
    article_id VARCHAR(200) NOT NULL,
    pv BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (site_key, article_id),
    CHECK (char_length(trim(site_key)) BETWEEN 1 AND 100),
    CHECK (char_length(trim(article_id)) BETWEEN 1 AND 200),
    CHECK (pv >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE IF NOT EXISTS users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(254),
    nickname VARCHAR(100) NOT NULL,
    website VARCHAR(2048),
    user_role VARCHAR(16) NOT NULL DEFAULT 'USER',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    auth_version BIGINT NOT NULL DEFAULT 0,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    CHECK (char_length(trim(email)) BETWEEN 1 AND 254),
    CHECK (char_length(trim(nickname)) BETWEEN 1 AND 100),
    CHECK (user_role IN ('USER', 'ADMIN')),
    CHECK (auth_version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 用签发方和用户标识的组合摘要作为索引键，避免直接索引包含多字节字符的长网址。
CREATE TABLE IF NOT EXISTS external_identities (
    identity_key VARCHAR(64) PRIMARY KEY NOT NULL,
    issuer VARCHAR(1024) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    user_id BIGINT NOT NULL UNIQUE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE IF NOT EXISTS user_avatars (
    user_id BIGINT PRIMARY KEY NOT NULL,
    avatar_key VARCHAR(36) NOT NULL UNIQUE,
    image_data MEDIUMBLOB NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE IF NOT EXISTS user_sessions (
    token_hash VARCHAR(64) PRIMARY KEY NOT NULL,
    user_id BIGINT NOT NULL,
    auth_version BIGINT NOT NULL,
    created_at BIGINT NOT NULL,
    expires_at BIGINT NOT NULL,
    KEY idx_user_sessions_user (user_id),
    KEY idx_user_sessions_expiry (expires_at),
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE IF NOT EXISTS comments (
    id VARCHAR(36) PRIMARY KEY NOT NULL,
    page_id VARCHAR(36) NOT NULL,
    user_id BIGINT,
    parent_id VARCHAR(36),
    root_id VARCHAR(36),
    nickname VARCHAR(100) NOT NULL,
    email VARCHAR(254),
    website VARCHAR(2048),
    content TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    pinned BOOLEAN NOT NULL DEFAULT FALSE,
    upload_token_hash VARCHAR(64),
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_comments_page_id UNIQUE (page_id, id),
    FOREIGN KEY (page_id) REFERENCES pages(id) ON DELETE RESTRICT,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE SET NULL,
    FOREIGN KEY (page_id, parent_id) REFERENCES comments(page_id, id) ON DELETE RESTRICT,
    FOREIGN KEY (page_id, root_id) REFERENCES comments(page_id, id) ON DELETE RESTRICT,
    CHECK (char_length(trim(nickname)) BETWEEN 1 AND 100),
    CHECK (char_length(trim(content)) BETWEEN 1 AND 10000),
    CONSTRAINT ck_comment_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'SPAM', 'DELETED')),
    CHECK ((parent_id IS NULL AND root_id IS NULL) OR
           (parent_id IS NOT NULL AND root_id IS NOT NULL)),
    CHECK (parent_id IS NULL OR parent_id <> id),
    CHECK (root_id IS NULL OR root_id <> id),
    CHECK (version >= 0),
    KEY idx_comments_page_status_time (page_id, status, created_at, id),
    KEY idx_comments_page_parent (page_id, parent_id),
    KEY idx_comments_page_root (page_id, root_id),
    KEY idx_comments_status_time (status, created_at, id),
    CHECK (updated_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;


CREATE TABLE IF NOT EXISTS guest_avatars (
    comment_id VARCHAR(36) PRIMARY KEY NOT NULL,
    image_data MEDIUMBLOB NOT NULL,
    FOREIGN KEY (comment_id) REFERENCES comments(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE IF NOT EXISTS comment_numbers (
    public_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    comment_id VARCHAR(36) NOT NULL UNIQUE,
    FOREIGN KEY (comment_id) REFERENCES comments(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

INSERT INTO comment_numbers (comment_id)
SELECT c.id FROM comments c
LEFT JOIN comment_numbers n ON n.comment_id = c.id
WHERE n.comment_id IS NULL
ORDER BY c.created_at, c.id;

CREATE TABLE IF NOT EXISTS attachments (
    id VARCHAR(36) PRIMARY KEY NOT NULL,
    comment_id VARCHAR(36) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    media_type VARCHAR(100) NOT NULL,
    byte_size BIGINT NOT NULL,
    created_at BIGINT NOT NULL,
    FOREIGN KEY (comment_id) REFERENCES comments(id) ON DELETE RESTRICT,
    CHECK (byte_size > 0),
    KEY idx_attachments_comment (comment_id, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE IF NOT EXISTS comment_imports (
    site_id VARCHAR(36) NOT NULL,
    source VARCHAR(64) NOT NULL,
    external_id VARCHAR(200) NOT NULL,
    comment_id VARCHAR(36) NOT NULL UNIQUE,
    fingerprint VARCHAR(64) NOT NULL,
    PRIMARY KEY (site_id, source, external_id),
    FOREIGN KEY (site_id) REFERENCES sites(id) ON DELETE RESTRICT,
    FOREIGN KEY (comment_id) REFERENCES comments(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
