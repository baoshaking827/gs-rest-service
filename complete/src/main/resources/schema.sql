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

CREATE TABLE IF NOT EXISTS paper (
    id CHAR(64) PRIMARY KEY,
    file_name VARCHAR(200) NOT NULL,
    page_count INT NOT NULL,
    imported_at BIGINT NOT NULL,
    pdf MEDIUMBLOB NOT NULL
);

CREATE TABLE IF NOT EXISTS paper_page (
    paper_id CHAR(64) NOT NULL,
    page_no INT NOT NULL CHECK (page_no > 0),
    content MEDIUMTEXT NOT NULL,
    PRIMARY KEY (paper_id, page_no),
    FOREIGN KEY (paper_id) REFERENCES paper(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS paper_term (
    term VARBINARY(256) NOT NULL,
    paper_id CHAR(64) NOT NULL,
    page_no INT NOT NULL,
    PRIMARY KEY (term, paper_id, page_no),
    INDEX terms_by_page (paper_id, page_no),
    FOREIGN KEY (paper_id, page_no) REFERENCES paper_page(paper_id, page_no) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS paper_answer (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    paper_id CHAR(64) NOT NULL,
    page_no INT NOT NULL,
    question VARCHAR(300) NOT NULL,
    keywords VARCHAR(300) NOT NULL,
    answer TEXT NOT NULL,
    excerpt TEXT NOT NULL,
    answer_mode VARCHAR(12) NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX answers_by_paper (paper_id, id),
    FOREIGN KEY (paper_id, page_no) REFERENCES paper_page(paper_id, page_no) ON DELETE CASCADE
);
