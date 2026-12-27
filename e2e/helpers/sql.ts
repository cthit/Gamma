import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";

export async function sql(
  postgres: StartedPostgreSqlContainer,
  statement: string,
): Promise<string> {
  const result = await postgres.exec([
    "psql",
    "-U",
    postgres.getUsername(),
    "-d",
    postgres.getDatabase(),
    "-v",
    "ON_ERROR_STOP=1",
    "-tAc",
    statement,
  ]);
  if (result.exitCode !== 0) throw new Error(result.stderr);
  return result.stdout.trim();
}

export const resetQueryCounts = (postgres: StartedPostgreSqlContainer) =>
  sql(
    postgres,
    "CREATE EXTENSION IF NOT EXISTS pg_stat_statements; SELECT pg_stat_statements_reset()",
  );

export async function queryCounts(postgres: StartedPostgreSqlContainer) {
  const rows = await sql(
    postgres,
    `SELECT coalesce(sum(calls),0),
           coalesce(sum(calls) FILTER (WHERE query LIKE '%token_hashes &&%'),0),
           coalesce(sum(calls) FILTER (
             WHERE query ~* '[[:<:]](g_user_approval|g_consent_contact)[[:>:]]'
           ),0)
      FROM pg_stat_statements WHERE dbid = (SELECT oid FROM pg_database WHERE datname=current_database())
      AND query ~* '^[[:space:]]*(select|with|insert|update|delete|merge)[[:space:]]'
      AND query NOT LIKE '%pg_stat_statements%' AND query NOT LIKE '%g_notification_outbox%'
      AND query NOT LIKE '%g_session_cleanup%' AND query NOT LIKE '%g_image_removal%'`,
  );
  const [total, tokenLookups, approvals] = rows.split("|").map(Number);
  return { total, tokenLookups, approvals };
}
