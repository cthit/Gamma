import { TriangleAlert } from "lucide-react";
import { useEffect, useRef, type ReactNode } from "react";
import { Callout } from "@/components/sign-in-card";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import type { ApiKeyCredentials, ClientCredentials } from "@/gen/gamma/web/v1/clients_pb";
import { Copyable } from "./copyable";
import { KeyValue, KeyValueList } from "./key-value";

function CredentialsCard({ notice, children }: { notice: string; children: ReactNode }) {
  const headingRef = useRef<HTMLHeadingElement>(null);
  // The card appears at the top of the page after creating or resetting, so bring it into view.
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
    <>
      <p>
        Read more here about how to use Client API here:
        <br />
        <a className="link" href="https://github.com/cthit/Gamma/wiki/Client-API">
          github.com/cthit/Gamma/wiki/Client-API
        </a>
      </p>
      <div className="flex flex-col gap-2">
        <p>To authorize when doing API requests, simply add this header:</p>
        <Copyable
          value={`Authorization: pre-shared ${apiKeyId}:${token}`}
          label="authorization header"
        />
      </div>
    </>
  );
}

export function ClientCredentialsCard({ credentials }: { credentials: ClientCredentials }) {
  const apiKey = credentials.apiKey;
  return (
    <CredentialsCard notice="These are the credentials for your client. They will not be shown again.">
      <KeyValueList>
        <KeyValue name="Client secret">
          <Copyable value={credentials.clientSecret} label="client secret" />
        </KeyValue>
        {apiKey ? (
          <KeyValue name="Api key">
            <Copyable value={apiKey.token} label="api key" />
          </KeyValue>
        ) : null}
      </KeyValueList>
      {apiKey ? <ApiKeyUsage apiKeyId={apiKey.apiKeyId} token={apiKey.token} /> : null}
    </CredentialsCard>
  );
}

export function ApiKeyCredentialsCard({ credentials }: { credentials: ApiKeyCredentials }) {
  return (
    <CredentialsCard notice="These are the credentials for your api key. They will not be shown again.">
      <KeyValueList>
        <KeyValue name="Api key">
          <Copyable value={credentials.token} label="api key" />
        </KeyValue>
      </KeyValueList>
      <ApiKeyUsage apiKeyId={credentials.apiKeyId} token={credentials.token} />
    </CredentialsCard>
  );
}
