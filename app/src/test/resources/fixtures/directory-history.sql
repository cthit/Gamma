INSERT INTO g_user_avatar_uri (user_id,avatar_uri,created_at,updated_at,version)
SELECT user_id,user_id || '/file.jpg',now(),now(),1 FROM g_user WHERE cid LIKE 's%' AND acceptance_year >= 2016;

INSERT INTO g_super_group_type(super_group_type_name,created_at)
VALUES ('committee',now()),('society',now()),('alumni',now());

INSERT INTO g_text(text_id,sv,en)
SELECT md5('description-' || n)::uuid,'Beskrivning ' || n,'Description ' || n FROM generate_series(1,110) n;

INSERT INTO g_super_group(super_group_id,e_name,pretty_name,super_group_type_name,created_at,updated_at,description,version)
SELECT md5('parent-' || n)::uuid,'parent-' || n,'Parent ' || n,
       CASE WHEN n>100 THEN 'alumni' WHEN n>60 THEN 'society' ELSE 'committee' END,
       now(),now(),md5('description-' || n)::uuid,1
FROM generate_series(1,110) n;

INSERT INTO g_text(text_id,sv,en)
SELECT md5('position-' || n)::uuid,'Post ' || n,'Position ' || n FROM generate_series(1,40) n;

INSERT INTO g_post(post_id,post_name,post_order,email_prefix,version,created_at,updated_at)
SELECT md5('post-' || n)::uuid,md5('position-' || n)::uuid,n,'post-' || n,1,now(),now()
FROM generate_series(1,40) n;

INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,year_start,year_end,created_at,updated_at,version)
SELECT md5('term-' || p || '-' || y)::uuid,'group-' || p || '-' || y,'Group ' || p,
       md5('parent-' || (CASE WHEN p<=10 AND y<2016 THEN p+100 ELSE p END))::uuid,
       y,CASE WHEN p%2 = 0 THEN y+1 END,make_date(y,7,1),now(),1
FROM generate_series(1,100) p CROSS JOIN generate_series(2006,2025) y;

INSERT INTO g_group_images_uri(group_id,avatar_uri,banner_uri,version,created_at,updated_at)
SELECT group_id,group_id || '/avatar.jpg',group_id || '/banner.jpg',1,now(),now()
FROM g_group WHERE year_start >= 2023;

INSERT INTO g_membership(user_id,group_id,post_id,unofficial_post_name,created_at)
SELECT md5('student-' || ((y-2002-(p+seat)%4)*400+1+(p*17+seat*31+y*3)%400))::uuid,
       md5('term-' || p || '-' || y)::uuid,
       md5('post-' || (CASE WHEN seat<=3 THEN seat ELSE 4+(seat+p)%37 END))::uuid,
       CASE WHEN seat%4=0 THEN 'Alias ' || seat END,make_date(y,7,1)
FROM generate_series(1,100) p CROSS JOIN generate_series(2006,2025) y CROSS JOIN generate_series(1,12) seat;
