-- Reviews move back out of the submissions table into one of their own (ADR 0016, reversing
-- V175): a Review comes from exactly one source, a submission (one Review per submission, so
-- re-rating replaces it) or a Recall. recall_id gets its foreign key with the Recall table.
CREATE TABLE reviews (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    problem_id    BIGINT       NOT NULL REFERENCES problems(id) ON DELETE CASCADE,
    submission_id BIGINT       UNIQUE REFERENCES submissions(id) ON DELETE CASCADE,
    recall_id     BIGINT       UNIQUE,
    confidence    VARCHAR(10)  NOT NULL,
    notes         VARCHAR(500),
    reviewed_at   TIMESTAMP    NOT NULL,
    CONSTRAINT reviews_one_source CHECK ((submission_id IS NULL) <> (recall_id IS NULL))
);

-- Replay: a (user, problem)'s Reviews in rating order. Stats, Streak and heatmap: a user's Reviews.
CREATE INDEX idx_reviews_user_problem_reviewed ON reviews(user_id, problem_id, reviewed_at);
CREATE INDEX idx_reviews_user_reviewed ON reviews(user_id, reviewed_at);

INSERT INTO reviews (user_id, problem_id, submission_id, confidence, notes, reviewed_at)
SELECT user_id, problem_id, id, confidence, notes, COALESCE(reviewed_at, created_at)
FROM submissions
WHERE confidence IS NOT NULL;

-- notes stays: a submission keeps its own note, rated or not.
DROP INDEX idx_submissions_review_replay;
ALTER TABLE submissions DROP COLUMN confidence;
ALTER TABLE submissions DROP COLUMN reviewed_at;
