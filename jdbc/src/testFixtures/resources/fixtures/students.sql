INSERT INTO g_user (user_id,cid,nick,first_name,last_name,email,language,acceptance_year,version,locked,created_at,updated_at)
SELECT md5('student-' || n)::uuid, 's' || chr(97+((n-1)/676)%26) || chr(97+((n-1)/26)%26) || chr(97+(n-1)%26),
       'Nick' || n, 'First' || (n%120), 'Last' || (n%600),
       's' || n || '@example.org', CASE WHEN n%5 = 0 THEN 'EN' ELSE 'SV' END, 2001+(n-1)/400, 1, n%50 = 0, now(), now()
FROM generate_series(1,10000) n;
