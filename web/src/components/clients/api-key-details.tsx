import type { ReactNode } from "react";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import type { ApiKeyDetails } from "@/gen/gamma/web/v1/clients_pb";
import { KeyValue, KeyValueList } from "./key-value";

/** An api key's details. Its name is left out where it is the page's title (`showName={false}`). */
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
          <KeyValue name="Type">
            <span className="font-mono text-[0.8125rem]">{apiKey.keyType}</span>
          </KeyValue>
          <KeyValue name="Swedish description">{apiKey.svDescription}</KeyValue>
          <KeyValue name="English description">{apiKey.enDescription}</KeyValue>
        </KeyValueList>
      </CardContent>
      <CardFooter>{actions}</CardFooter>
    </Card>
  );
}
