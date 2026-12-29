CREATE TABLE IF NOT EXISTS chat_conversation (
    id CHAR(36) PRIMARY KEY,
    title VARCHAR(100) NOT NULL,
    updated_at BIGINT NOT NULL,
    INDEX recent_conversations (updated_at, id)
);

CREATE TABLE IF NOT EXISTS chat_turn (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id CHAR(36) NOT NULL,
    question TEXT NOT NULL,
    answer MEDIUMTEXT NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX conversation_turns (conversation_id, id),
    FOREIGN KEY (conversation_id) REFERENCES chat_conversation(id) ON DELETE CASCADE
);
