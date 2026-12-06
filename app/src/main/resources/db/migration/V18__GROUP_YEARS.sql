-- Groups get their year as data instead of a hand-written suffix on the name.
--
-- A group has no year, one year (year_start) or two consecutive years (year_start and
-- year_end = year_start + 1, a term such as 24/25). The name shown to people is built from the
-- base name and the years: "RevisIT 24/25", "hookit 23", "Kandidatmiddagen".
--
-- Existing names are split where the suffix is unambiguous:
--   "RevisIT 24/25"        -> RevisIT,         2024-2025
--   "styrIT 2024/2025"     -> styrIT,          2024-2025
--   "digIT2025"            -> digIT,           2025
--   "NollKIT'25"           -> NollKIT,         2025
--   "hookit23"             -> hookit,          2023
--   "Kaffeansvariga 22"    -> Kaffeansvariga,  2022
--   "Jubileumsmiddag 2021" -> Jubileumsmiddag, 2021
--   "Kandidatmiddagen", "8-bIT" -> unchanged, no year
-- A name is left as it is when the suffix is not a plausible year (three or five digits, a
-- two-year span that is not consecutive, a year in the future), or when nothing would remain of
-- the name. Admins can fix those by hand.

ALTER TABLE g_group
    ADD COLUMN year_start SMALLINT,
    ADD COLUMN year_end   SMALLINT,
    ADD CONSTRAINT g_group_years_check CHECK (
        (year_start IS NULL AND year_end IS NULL)
        -- "IS NOT NULL" keeps the check from evaluating to NULL (which would pass) when only
        -- year_end is set.
        OR (year_start IS NOT NULL AND year_start BETWEEN 1990 AND 2200
            AND (year_end IS NULL OR year_end = year_start + 1))
    );

WITH matched AS (
    SELECT group_id,
           -- The base must end in something other than a digit or separator, so "digIT2025"
           -- splits as digIT + 2025 and never as digIT20 + 25.
           regexp_match(btrim(pretty_name),
                        '^(.*[^0-9[:space:]''’_/-])[[:space:]''’_-]*([0-9]{4}|[0-9]{2})[[:space:]]*/[[:space:]]*([0-9]{4}|[0-9]{2})$') AS span,
           regexp_match(btrim(pretty_name),
                        '^(.*[^0-9[:space:]''’_/-])[[:space:]''’_-]*([0-9]{4}|[0-9]{2})$') AS single
    FROM g_group
),
years AS (
    SELECT group_id,
           btrim(coalesce(span[1], single[1])) AS base,
           CASE
               WHEN span IS NOT NULL THEN CASE WHEN length(span[2]) = 2 THEN 2000 + span[2]::int ELSE span[2]::int END
               WHEN single IS NOT NULL THEN CASE WHEN length(single[2]) = 2 THEN 2000 + single[2]::int ELSE single[2]::int END
           END AS start_year,
           CASE
               WHEN span IS NOT NULL THEN CASE WHEN length(span[3]) = 2 THEN 2000 + span[3]::int ELSE span[3]::int END
           END AS end_year
    FROM matched
    WHERE span IS NOT NULL OR single IS NOT NULL
)
UPDATE g_group g
SET pretty_name = y.base,
    year_start  = y.start_year,
    year_end    = y.end_year
FROM years y
WHERE g.group_id = y.group_id
  -- A pretty name must keep at least two characters.
  AND length(y.base) >= 2
  AND y.start_year BETWEEN 1990 AND extract(YEAR FROM now())::int + 2
  AND (y.end_year IS NULL OR y.end_year = y.start_year + 1);
