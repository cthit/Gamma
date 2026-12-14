SELECT k.api_key_id, k.pretty_name
FROM g_api_key k
WHERE k.key_type = 'CLIENT'
  AND NOT EXISTS (SELECT 1 FROM g_client_api_key c WHERE c.api_key_id = k.api_key_id)
ORDER BY k.pretty_name, k.api_key_id;
