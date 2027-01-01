CREATE TABLE IF NOT EXISTS app_user (
    id CHAR(36) PRIMARY KEY,
    username VARCHAR(32) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS account_login (
    id CHAR(36) PRIMARY KEY,
    owner_id CHAR(36) NOT NULL,
    expires_at BIGINT NOT NULL,
    INDEX login_expiry (expires_at),
    FOREIGN KEY (owner_id) REFERENCES app_user(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS chat_conversation (
    id CHAR(36) PRIMARY KEY,
    owner_id CHAR(36) NOT NULL,
    title VARCHAR(100) NOT NULL,
    updated_at BIGINT NOT NULL,
    INDEX recent_conversations (owner_id, updated_at, id),
    FOREIGN KEY (owner_id) REFERENCES app_user(id) ON DELETE CASCADE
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

CREATE TABLE IF NOT EXISTS paper (
    owner_id CHAR(36) NOT NULL,
    id CHAR(64) NOT NULL,
    file_name VARCHAR(200) NOT NULL,
    page_count INT NOT NULL,
    imported_at BIGINT NOT NULL,
    pdf MEDIUMBLOB NOT NULL,
    PRIMARY KEY (owner_id, id),
    FOREIGN KEY (owner_id) REFERENCES app_user(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS paper_page (
    owner_id CHAR(36) NOT NULL,
    paper_id CHAR(64) NOT NULL,
    page_no INT NOT NULL CHECK (page_no > 0),
    content MEDIUMTEXT NOT NULL,
    PRIMARY KEY (owner_id, paper_id, page_no),
    FOREIGN KEY (owner_id, paper_id) REFERENCES paper(owner_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS paper_term (
    owner_id CHAR(36) NOT NULL,
    term VARBINARY(256) NOT NULL,
    paper_id CHAR(64) NOT NULL,
    page_no INT NOT NULL,
    PRIMARY KEY (owner_id, term, paper_id, page_no),
    INDEX terms_by_page (owner_id, paper_id, page_no),
    FOREIGN KEY (owner_id, paper_id, page_no) REFERENCES paper_page(owner_id, paper_id, page_no) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS paper_answer (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id CHAR(36) NOT NULL,
    paper_id CHAR(64) NOT NULL,
    page_no INT NOT NULL,
    question VARCHAR(300) NOT NULL,
    keywords VARCHAR(300) NOT NULL,
    answer TEXT NOT NULL,
    excerpt TEXT NOT NULL,
    answer_mode VARCHAR(12) NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX answers_by_paper (owner_id, paper_id, id),
    INDEX recent_answers (owner_id, id),
    FOREIGN KEY (owner_id, paper_id, page_no) REFERENCES paper_page(owner_id, paper_id, page_no) ON DELETE CASCADE
);

-- An explicitly selected old single-user database must never serve unowned rows.
SELECT owner_id FROM chat_conversation WHERE 1 = 0;
SELECT owner_id FROM paper WHERE 1 = 0;
