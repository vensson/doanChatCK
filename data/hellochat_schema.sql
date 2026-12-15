-- HelloChat MySQL / MariaDB Schema
CREATE DATABASE IF NOT EXISTS hellochat_db
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE hellochat_db;

CREATE TABLE IF NOT EXISTS users (
    user_id VARCHAR(32) NOT NULL PRIMARY KEY,
    display_name VARCHAR(80) NOT NULL,
    password_hash VARCHAR(200) NOT NULL,
    created_at BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS friends (
    user_id VARCHAR(32) NOT NULL,
    friend_id VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (user_id, friend_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS friend_requests (
    sender_id VARCHAR(32) NOT NULL,
    receiver_id VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (sender_id, receiver_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS blocked_users (
    blocker_id VARCHAR(32) NOT NULL,
    blocked_id VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (blocker_id, blocked_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS chat_groups (
    group_id VARCHAR(32) NOT NULL PRIMARY KEY,
    group_name VARCHAR(120) NOT NULL,
    creator_id VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS group_members (
    group_id VARCHAR(32) NOT NULL,
    user_id VARCHAR(32) NOT NULL,
    PRIMARY KEY (group_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS messages (
    msg_id VARCHAR(64) NOT NULL PRIMARY KEY,
    conversation_type VARCHAR(16) NOT NULL,
    group_id VARCHAR(32) NULL,
    sender_id VARCHAR(32) NOT NULL,
    sender_name VARCHAR(80) NOT NULL,
    receiver_id VARCHAR(32) NULL,
    msg_type VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    file_name VARCHAR(255) NULL,
    file_size BIGINT NOT NULL DEFAULT 0,
    recalled TINYINT(1) NOT NULL DEFAULT 0,
    timestamp_ms BIGINT NOT NULL,
    INDEX idx_msg_direct (sender_id, receiver_id, timestamp_ms),
    INDEX idx_msg_group (group_id, timestamp_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

