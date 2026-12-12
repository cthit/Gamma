import { TriangleAlert } from "lucide-react";
import { useEffect, useRef, type ReactNode } from "react";
import { Callout } from "@/components/sign-in-card";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import type { ApiKeyCredentials, ClientCredentials } from "@/gen/gamma/web/v1/clients_pb";
import { PrivateCode } from "@/components/private-fields";
import { KeyValue, KeyValueList } from "./key-value";

function CredentialsCard({ notice, children }: { notice: string; children: ReactNode }) {
  const headingRef = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    headingRef.current?.focus({ preventScroll: true });
    headingRef.current?.scrollIntoView({ block: "center" });
  }, []);
  return (
    <Card>
      <CardHeader>
        <CardTitle ref={headingRef} tabIndex={-1} className="outline-none">
          Credentials
        </CardTitle>
      </CardHeader>
      <CardContent>
        <Callout tone="warning" className="flex items-start gap-2">
          <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
          <span>{notice}</span>
        </Callout>
        {children}
      </CardContent>
    </Card>
  );
}

function ApiKeyUsage({ apiKeyId, token }: { apiKeyId: string; token: string }) {
  return (
    <div className="flex flex-col gap-2">
      <p>
        Authorization header for the{" "}
        <a className="link" href="https://github.com/cthit/Gamma/wiki/Client-API">
          Client API
        </a>
      </p>
      <PrivateCode
        value={`Authorization: pre-shared ${apiKeyId}:${token}`}
        label="authorization header"
      />
    </div>
  );
}

export function ClientCredentialsCard({ credentials }: { credentials: ClientCredentials }) {
  const apiKey = credentials.apiKey;
  return (
    <CredentialsCard notice="Save these credentials now. You can only access them on this page.">
      <KeyValueList>
        <KeyValue name="Client secret">
          <PrivateCode value={credentials.clientSecret} label="client secret" />
        </KeyValue>
        {apiKey ? (
          <KeyValue name="API key">
            <PrivateCode value={apiKey.token} label="API key" />
          </KeyValue>
        ) : null}
      </KeyValueList>
      {apiKey ? <ApiKeyUsage apiKeyId={apiKey.apiKeyId} token={apiKey.token} /> : null}
    </CredentialsCard>
  );
}

export function ApiKeyCredentialsCard({ credentials }: { credentials: ApiKeyCredentials }) {
  return (
    <CredentialsCard notice="Save this API key now. You can only access it on this page.">
      <KeyValueList>
        <KeyValue name="API key">
          <PrivateCode value={credentials.token} label="API key" />
        </KeyValue>
      </KeyValueList>
      <ApiKeyUsage apiKeyId={credentials.apiKeyId} token={credentials.token} />
    </CredentialsCard>
  );
}
