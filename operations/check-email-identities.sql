SELECT array_agg(cid ORDER BY cid) AS conflicting_accounts
FROM g_user
GROUP BY upper(email COLLATE "C")
HAVING count(*) > 1
ORDER BY min(cid);
