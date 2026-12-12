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
