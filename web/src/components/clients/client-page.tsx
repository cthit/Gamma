import { create } from "@bufbuild/protobuf";
import { createConnectQueryKey, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate } from "@tanstack/react-router";
import { Page } from "@/components/page";
import { PrivateEmail } from "@/components/private-fields";
import { ConfirmButton } from "@/components/confirm-button";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import {
  ClientCredentialsSchema,
  ClientsService,
  type ClientCredentials,
  type ClientDetails,
} from "@/gen/gamma/web/v1/clients_pb";
import { SearchPersonSchema, SearchService, type SearchPerson } from "@/gen/gamma/web/v1/search_pb";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { useSecretMutation } from "@/lib/secret-mutation";
import { shownPage } from "@/lib/toast";
import { ApiKeyDetailsCard } from "./api-key-details";
import { AuthorityCard, AuthorityForm } from "./authorities";
import { Copyable } from "./copyable";
import { ClientCredentialsCard } from "./credentials";
import { KeyValue, KeyValueList } from "./key-value";
import { useKeepOnPage, useOneTimeCredentials } from "./one-time-credentials";
import { forgetClientLists } from "./queries";

/** A client with its credentials (once), details, api key, authorities and approvals. */
export function ClientPage({ id }: { id: string }) {
  const { client } = useSuspenseQuery(ClientsService.method.getClient, { id }).data;
  const options = useSuspenseQuery(ClientsService.method.getClientFormOptions, {}).data;
  const index = useSuspenseQuery(SearchService.method.getSearchIndex, {}).data;
  const [credentials, setCredentials] = useOneTimeCredentials<ClientCredentials>(id);

  if (!client) {
    return null;
  }

  const people = withAuthorityUsers(index.people, client);
  const back = client.ownedByMe
    ? { to: "/my-clients", label: "Your clients" }
    : client.owner
      ? { to: "/user-clients", label: "User clients" }
      : { to: "/clients", label: "Official clients" };

  return (
    <Page title={client.prettyName} back={back} width="narrow">
      {credentials ? (
        <ClientCredentialsCard key={credentials.clientSecret} credentials={credentials} />
      ) : null}
      {/* Resetting and deleting are done one at a time, until the new secret is shown or the
      page has left. */}
      <BusyScope>
        <ClientDetailsCard client={client} onReset={setCredentials} />
      </BusyScope>
      {client.apiKey ? (
        <ApiKeyDetailsCard
          apiKey={client.apiKey}
          actions={
            <Button asChild variant="secondary">
              <Link to="/api-keys/$id" params={{ id: client.apiKey.id }}>
                More details
              </Link>
            </Button>
          }
        />
      ) : null}
      {client.authorities.map((authority) => (
        <AuthorityCard
          key={authority.name}
          clientId={client.id}
          authority={authority}
          options={options}
          people={people}
        />
      ))}
      <AuthorityForm clientId={client.id} options={options} people={people} />
      <Card>
        <CardHeader>
          <CardTitle>User approvals</CardTitle>
        </CardHeader>
        {client.approvals.length === 0 ? (
          <CardContent>
            <p className="text-muted-foreground">No users have approved this client yet</p>
          </CardContent>
        ) : (
          <ul className="divide-y">
            {client.approvals.map((user) => (
              <li key={user.id} className="flex min-h-11 items-center px-5 py-2 sm:px-6">
                <Link className="link" to="/users/$id" params={{ id: user.id }}>
                  {user.fullName}
                </Link>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </Page>
  );
}

function ClientDetailsCard({
  client,
  onReset,
}: {
  client: ClientDetails;
  onReset: (credentials: ClientCredentials) => void;
}) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  // The answer holds the new secret, which is shown once (see lib/secret-mutation.ts).
  const reset = useSecretMutation(ClientsService.method.resetClientSecret);
  const remove = useMutation(ClientsService.method.deleteClient);
  // The old secret is revoked as the reset is made: the user stays until the new one is shown.
  const { keep, deliver } = useKeepOnPage();

  async function resetSecret({ shown }: ActionContext) {
    const page = shownPage();
    const { clientSecret } = await keep(reset, { id: client.id });
    deliver(shown(), onReset, {
      key: client.id,
      path: page,
      value: create(ClientCredentialsSchema, { clientSecret }),
      what: "client secret",
    });
  }

  async function deleteClient({ leadTo }: ActionContext) {
    await remove.mutateAsync({ id: client.id });
    forgetClientLists(queryClient);
    await leadTo(() => navigate({ to: client.ownedByMe ? "/my-clients" : "/clients" }));
    queryClient.removeQueries({
      queryKey: createConnectQueryKey({
        schema: ClientsService.method.getClient,
        input: { id: client.id },
        cardinality: undefined,
      }),
    });
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Client details</CardTitle>
      </CardHeader>
      <CardContent>
        <KeyValueList>
          <KeyValue name="Swedish description">{client.svDescription}</KeyValue>
          <KeyValue name="English description">{client.enDescription}</KeyValue>
          <KeyValue name="Client id">
            <Copyable value={client.clientId} label="client id" />
          </KeyValue>
          <KeyValue name="Redirect">
            <span className="font-mono text-[0.8125rem]">{client.redirectUrl}</span>
          </KeyValue>
          <KeyValue name="Super group restrictions">
            {client.restrictions.length === 0 ? (
              <span className="text-muted-foreground">This client has no restrictions.</span>
            ) : (
              client.restrictions.map((superGroup, i) => (
                <span key={superGroup.id}>
                  {i > 0 ? ", " : null}
                  <Link className="link" to="/super-groups/$id" params={{ id: superGroup.id }}>
                    {superGroup.prettyName}
                  </Link>
                </span>
              ))
            )}
          </KeyValue>
          {client.owner ? (
            <KeyValue name="Owned by">
              <Link className="link" to="/users/$id" params={{ id: client.owner.userId }}>
                {client.owner.nick}
              </Link>
              {client.owner.email ? (
                <>
                  <span aria-hidden className="text-muted-foreground">
                    {" · "}
                  </span>
                  <PrivateEmail email={client.owner.email} mailto={client.owner.mailto} />
                </>
              ) : null}
            </KeyValue>
          ) : null}
        </KeyValueList>
      </CardContent>
      <CardFooter>
        <ConfirmButton
          title={<>Reset the client secret for {client.prettyName}?</>}
          description="The current client secret stops working immediately. Copy the replacement before leaving this page and update any application that uses it."
          confirm="Generate new client secret"
          action={resetSecret}
        >
          Reset client secret
        </ConfirmButton>
        <ConfirmButton
          title={<>Delete client {client.prettyName}?</>}
          description="Applications using this client will no longer be able to sign in through Gamma. This cannot be undone."
          confirm="Delete client"
          action={deleteClient}
        >
          Delete
        </ConfirmButton>
      </CardFooter>
    </Card>
  );
}

/**
 * Everyone the user picker can choose from: the people the user can see, and the people who
 * already have an authority, so that their rows show who they are.
 */
function withAuthorityUsers(people: SearchPerson[], client: ClientDetails): SearchPerson[] {
  const known = new Set(people.map((person) => person.id));
  const extra: SearchPerson[] = [];
  for (const user of client.authorities.flatMap((authority) => authority.users)) {
    if (!known.has(user.id)) {
      known.add(user.id);
      extra.push(
        create(SearchPersonSchema, { id: user.id, nick: user.nick, firstName: user.fullName }),
      );
    }
  }
  return extra.length === 0 ? people : [...people, ...extra];
}
