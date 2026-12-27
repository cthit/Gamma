import type { ReactNode } from "react";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import type { ApiKeyDetails } from "@/gen/gamma/web/v1/clients_pb";
import { ScopeBadges } from "./api-key-scopes";
import { KeyValue, KeyValueList } from "./key-value";

export function ApiKeyDetailsCard({
  apiKey,
  actions,
  showName = true,
}: {
  apiKey: ApiKeyDetails;
  actions: ReactNode;
  showName?: boolean;
}) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>Api key details</CardTitle>
      </CardHeader>
      <CardContent>
        <KeyValueList>
          {showName ? <KeyValue name="Pretty name">{apiKey.prettyName}</KeyValue> : null}
          <KeyValue name="Scopes">
            <ScopeBadges scopes={apiKey.scopes} />
          </KeyValue>
          <KeyValue name="Swedish description">{apiKey.svDescription}</KeyValue>
          <KeyValue name="English description">{apiKey.enDescription}</KeyValue>
        </KeyValueList>
      </CardContent>
      <CardFooter>{actions}</CardFooter>
    </Card>
  );
}
