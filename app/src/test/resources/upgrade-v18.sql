INSERT INTO g_user (user_id,cid,password,nick,first_name,last_name,email,language,acceptance_year,version,locked,created_at,updated_at)
VALUES
 (md5('student')::uuid,'alice','{bcrypt}$old','Al','Alice','Andersson','alice@example.org','SV',2022,7,false,now(),now()),
 (md5('owner')::uuid,'bruno',NULL,'Bee','Bruno','Berg','bruno@example.org','EN',2020,4,true,now(),now());

INSERT INTO g_user_avatar_uri(user_id,avatar_uri,created_at,updated_at,version)
VALUES (md5('student')::uuid,'student/avatar.jpg',now(),now(),2);

INSERT INTO user_entities(id,name) VALUES ('entity',md5('student')::uuid::text);
INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,backup_eligible,backup_state,label)
VALUES ('key','entity','test',false,false,'Existing key');

INSERT INTO g_text(text_id,sv,en)
VALUES (md5('parent')::uuid,'Förening','Society'),(md5('chair')::uuid,'Ordförande','Chair'),
       (md5('client')::uuid,'Delad','Shared');

INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES ('committee',now());
INSERT INTO g_super_group(super_group_id,e_name,pretty_name,super_group_type_name,created_at,updated_at,description,version)
VALUES (md5('parent')::uuid,'board','Board','committee',now(),now(),md5('parent')::uuid,4);
INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,year_start,year_end,created_at,updated_at,version)
VALUES (md5('term')::uuid,'board-24','Board',md5('parent')::uuid,2024,2025,now(),now(),3);
INSERT INTO g_group_images_uri(group_id,banner_uri,version,created_at,updated_at)
VALUES (md5('term')::uuid,'board/banner.jpg',2,now(),now());
INSERT INTO g_post(post_id,post_name,post_order,email_prefix,version,created_at,updated_at)
VALUES (md5('chair')::uuid,md5('chair')::uuid,1,'chair',1,now(),now());
INSERT INTO g_membership(user_id,group_id,post_id,created_at)
SELECT user_id,md5('term')::uuid,md5('chair')::uuid,now() FROM g_user;

INSERT INTO g_client (client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official,created_by)
VALUES (md5('client')::uuid,'GAMMALEGACYCLIENT1234567890123','{bcrypt}$test','https://example.org/callback','Demo',now(),md5('client')::uuid,false,md5('owner')::uuid);
INSERT INTO g_client_scope(client_uid,scope,created_at)
VALUES (md5('client')::uuid,'PROFILE',now()), (md5('client')::uuid,'EMAIL',now());
INSERT INTO g_client_restriction(client_uid,restriction_id,created_at)
VALUES (md5('client')::uuid,md5('restriction')::uuid,now());
INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at)
VALUES (md5('client')::uuid,md5('parent')::uuid,now());
INSERT INTO g_api_key (api_key_id,pretty_name,token,key_type,created_at,updated_at,description)
VALUES (md5('key')::uuid,'Demo','{bcrypt}$test','CLIENT',now(),now(),md5('client')::uuid);
INSERT INTO g_client_api_key (client_uid,api_key_id,created_at)
VALUES (md5('client')::uuid,md5('key')::uuid,now());
INSERT INTO g_user_approval(user_id,client_uid,created_at)
VALUES (md5('student')::uuid,md5('client')::uuid,now());
INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
VALUES (md5('request')::uuid,md5('student')::uuid,md5('former')::uuid,'alice','Former','APPROVAL_REVOKED',now());
