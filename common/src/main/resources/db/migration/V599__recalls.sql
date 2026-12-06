-- A Recall (ADR 0016): a few questions from a problem's Recall Set, answered in one sitting. The
-- questions picked are kept in order; each answer is stored as it is given, so a Recall left
-- halfway still informs the next pick. Confirming a Confidence ends it and makes its one Review.
CREATE TABLE recalls (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      BIGINT        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    problem_id   BIGINT        NOT NULL REFERENCES problems(id) ON DELETE CASCADE,
    started_at   TIMESTAMP     NOT NULL,
    finished_at  TIMESTAMP,
    -- The Recall Question ids picked, in the order asked, comma-separated.
    question_ids VARCHAR(1000) NOT NULL
);

CREATE INDEX idx_recalls_user_problem ON recalls(user_id, problem_id, started_at);

CREATE TABLE recall_answers (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    recall_id   BIGINT       NOT NULL REFERENCES recalls(id) ON DELETE CASCADE,
    question_id VARCHAR(100) NOT NULL,
    choice_id   VARCHAR(100) NOT NULL,
    correct     BOOLEAN      NOT NULL,
    answered_at TIMESTAMP    NOT NULL,
    CONSTRAINT recall_answers_once UNIQUE (recall_id, question_id)
);

ALTER TABLE reviews ADD CONSTRAINT reviews_recall_id_fkey
    FOREIGN KEY (recall_id) REFERENCES recalls(id) ON DELETE CASCADE;
