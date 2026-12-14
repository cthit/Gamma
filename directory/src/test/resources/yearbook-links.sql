UPDATE g_super_group SET alumni_of=md5('parent-' || n)::uuid
FROM generate_series(1,10) n
WHERE super_group_id=md5('parent-' || (n+100))::uuid;

ANALYZE;
