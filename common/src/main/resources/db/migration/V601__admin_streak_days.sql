-- An admin's Accepted submissions earn Streak Days from now on: the Streak is the admin's alone and
-- no one else compares against it. Until now StreakListener dropped them, so this backfills the
-- days they would have earned. Terms are defined in GLOSSARY.md; the UTC day boundary is ADR 0001.
--
-- One Streak Day per admin user per day with an Accepted admin submission. A day already counted is
-- left alone, as StreakService does live: a Repaired Day stays repaired and its Repair stays spent.
-- NOT EXISTS rather than ON CONFLICT, which the H2 test database does not parse.
--
-- No user_streaks rows: Repair Progress advances only on live Streak Days, so none is handed out
-- for these, as V189's backfill handed out none.
--
-- created_at is a TIMESTAMP without zone, written as the backend JVM's local wall time; on the
-- production containers that is UTC, so the cast yields the UTC date (V189 has the details).
INSERT INTO streak_days (user_id, streak_date)
SELECT DISTINCT s.user_id, CAST(s.created_at AS DATE)
FROM submissions s
WHERE s.status = 'ACCEPTED'
  AND s.admin_submission = TRUE
  AND NOT EXISTS (
      SELECT 1 FROM streak_days d
      WHERE d.user_id = s.user_id
        AND d.streak_date = CAST(s.created_at AS DATE));
