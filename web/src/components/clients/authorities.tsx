import { ConfirmButton } from "@/components/confirm-button";
import { createConnectQueryKey, useMutation } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { Plus } from "lucide-react";
import { useRef, useState, type ReactNode } from "react";
import { UserPicker } from "@/components/user-picker";
import { Button } from "@/components/ui/button";
import { BusyScope } from "@/lib/busy-scope";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import {
  ClientsService,
  type ClientAuthority,
  type GetClientFormOptionsResponse,
} from "@/gen/gamma/web/v1/clients_pb";
import type { SearchPerson } from "@/gen/gamma/web/v1/search_pb";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { Field, FieldError } from "@/lib/forms";
import { fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { toast } from "@/lib/toast";

type Options = GetClientFormOptionsResponse;

/** Refetches the client, so that its authorities are up to date. */
function useRefreshClient(clientId: string) {
  const queryClient = useQueryClient();
  return () =>
    queryClient.invalidateQueries({
      queryKey: createConnectQueryKey({
        schema: ClientsService.method.getClient,
        input: { id: clientId },
        cardinality: undefined,
      }),
    });
}

/** An authority of a client and who has it, which can be edited in place. */
export function AuthorityCard({
  clientId,
  authority,
  options,
  people,
}: {
  clientId: string;
  authority: ClientAuthority;
  options: Options;
  people: SearchPerson[];
}) {
  const [editing, setEditing] = useState(false);
  const refresh = useRefreshClient(clientId);
  const remove = useMutation(ClientsService.method.deleteClientAuthority);

  if (editing) {
    return (
      <AuthorityForm
        clientId={clientId}
        authority={authority}
        options={options}
        people={people}
        onDone={() => {
          setEditing(false);
        }}
      />
    );
  }

  async function deleteAuthority() {
    await remove.mutateAsync({ client: clientId, name: authority.name });
    await refresh();
    toast.success("Client authority deleted");
  }

  return (
    // Deleting and editing are done one at a time, until the client has loaded again.
    <BusyScope>
      <Card>
        <CardHeader>
          <CardTitle className="break-all">{authority.name}</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-5 sm:grid-cols-3">
          <Members heading="Super groups" empty="No super groups">
            {authority.superGroups.map((superGroup) => (
              <li key={superGroup.id}>
                <Link className="link" to="/super-groups/$id" params={{ id: superGroup.id }}>
                  {superGroup.prettyName}
                </Link>
              </li>
            ))}
          </Members>
          <Members heading="Posts in super groups" empty="No posts">
            {authority.superGroupPosts.flatMap(({ superGroup, post }) =>
              superGroup && post
                ? [
                    <li key={`${superGroup.id}-${post.id}`}>
                      <Link className="link" to="/posts/$id" params={{ id: post.id }}>
                        {post.enName}
                      </Link>{" "}
                      in{" "}
                      <Link className="link" to="/super-groups/$id" params={{ id: superGroup.id }}>
                        {superGroup.prettyName}
                      </Link>
                    </li>,
                  ]
                : [],
            )}
          </Members>
          <Members heading="Users" empty="No users">
            {authority.users.map((user) => (
              <li key={user.id}>
                <Link className="link" to="/users/$id" params={{ id: user.id }}>
                  {user.nick}
                </Link>
              </li>
            ))}
          </Members>
        </CardContent>
        <CardFooter>
          <Button
            variant="secondary"
            onClick={() => {
              setEditing(true);
            }}
          >
            Edit
          </Button>
          <ConfirmButton
            title={<>Delete authority {authority.name}?</>}
            description="Members will lose this authority for the client. This cannot be undone."
            confirm="Delete authority"
            action={deleteAuthority}
          >
            Delete
          </ConfirmButton>
        </CardFooter>
      </Card>
    </BusyScope>
  );
}

function Members({
  heading,
  empty,
  children,
}: {
  heading: string;
  empty: string;
  children: ReactNode[];
}) {
  return (
    <section className="flex min-w-0 flex-col gap-1.5">
      <h3 className="text-eyebrow text-muted-foreground uppercase">{heading}</h3>
      {children.length === 0 ? (
        <p className="text-muted-foreground">{empty}</p>
      ) : (
        <ul className="flex flex-col gap-1 [overflow-wrap:anywhere]">{children}</ul>
      )}
    </section>
  );
}

interface SuperGroupRow {
  key: number;
  superGroupId: string;
}
interface PostRow {
  key: number;
  superGroupId: string;
  postId: string;
}
interface UserRow {
  key: number;
  userId: string | undefined;
}

/**
 * Creates an authority, or with `authority` changes who has it. Rows of super groups, posts in
 * super groups and users can be added and removed.
 */
export function AuthorityForm({
  clientId,
  authority,
  options,
  people,
  onDone,
}: {
  clientId: string;
  authority?: ClientAuthority;
  options: Options;
  people: SearchPerson[];
  onDone?: () => void;
}) {
  const refresh = useRefreshClient(clientId);
  const create = useMutation(ClientsService.method.createClientAuthority, {
    meta: fieldFailuresShownInPlace,
  });
  const update = useMutation(ClientsService.method.setClientAuthorityMembers, {
    meta: fieldFailuresShownInPlace,
  });

  const [name, setName] = useState("");
  // Rows are keyed by their index at first, and by a counter past every index once added.
  const [superGroups, setSuperGroups] = useState<SuperGroupRow[]>(
    () => authority?.superGroups.map((s, key) => ({ key, superGroupId: s.id })) ?? [],
  );
  const [posts, setPosts] = useState<PostRow[]>(
    () =>
      authority?.superGroupPosts.map((p, key) => ({
        key,
        superGroupId: p.superGroup?.id ?? "",
        postId: p.post?.id ?? "",
      })) ?? [],
  );
  const [users, setUsers] = useState<UserRow[]>(
    () => authority?.users.map((u, key) => ({ key, userId: u.id })) ?? [],
  );
  // Who had the authority when the form opened. Gamma refuses to save when someone else has
  // changed it since, rather than undo their change unseen.
  const [loadedMembers] = useState(() =>
    authority
      ? {
          superGroupIds: authority.superGroups.map((s) => s.id),
          superGroupPosts: authority.superGroupPosts.map((p) => ({
            superGroupId: p.superGroup?.id ?? "",
            postId: p.post?.id ?? "",
          })),
          userIds: authority.users.map((u) => u.id),
        }
      : undefined,
  );
  const nextKeyRef = useRef(
    authority
      ? authority.superGroups.length + authority.superGroupPosts.length + authority.users.length
      : 0,
  );
  const errors = fieldErrors<"name" | "members">(authority ? update.error : create.error);

  function newKey() {
    return nextKeyRef.current++;
  }

  /** Empties the form once an authority is created, for the next one. */
  function reset() {
    setName("");
    setSuperGroups([]);
    setPosts([]);
    setUsers([]);
  }

  async function submit() {
    const members = {
      superGroupIds: superGroups.map((row) => row.superGroupId),
      superGroupPosts: posts.map(({ superGroupId, postId }) => ({ superGroupId, postId })),
      userIds: users.map((row) => row.userId ?? ""),
    };
    if (authority) {
      await update.mutateAsync({
        client: clientId,
        name: authority.name,
        members,
        loadedMembers,
      });
      await refresh();
      toast.success("Client authority updated");
    } else {
      await create.mutateAsync({ client: clientId, name, members });
      await refresh();
      toast.success("Client authority created");
    }
  }

  const firstSuperGroup = options.superGroups[0]?.id ?? "";
  const firstPost = options.posts[0]?.id ?? "";

  return (
    <RpcForm onSave={submit} onSaved={authority ? onDone : reset}>
      <Card>
        <CardHeader>
          <CardTitle className="break-all">
            {authority ? `Edit ${authority.name}` : "Create client authority"}
          </CardTitle>
        </CardHeader>
        <CardContent>
          <div className="flex flex-col gap-3">
            {authority ? null : (
              <Field label="Authority name" error={errors.name}>
                {(control) => (
                  <Input
                    {...control}
                    type="text"
                    value={name}
                    onChange={(event) => {
                      setName(event.currentTarget.value);
                    }}
                  />
                )}
              </Field>
            )}

            <h3 className={subheadingClass}>Super groups</h3>
            {superGroups.map((row) => (
              <Row
                key={row.key}
                deleteLabel="Delete super group"
                onDelete={() => {
                  setSuperGroups(superGroups.filter((other) => other.key !== row.key));
                }}
              >
                <SuperGroupSelect
                  label="Super group"
                  options={options}
                  value={row.superGroupId}
                  onChange={(superGroupId) => {
                    setSuperGroups(
                      superGroups.map((other) =>
                        other.key === row.key ? { ...other, superGroupId } : other,
                      ),
                    );
                  }}
                />
              </Row>
            ))}
            <AddButton
              onClick={() => {
                setSuperGroups([...superGroups, { key: newKey(), superGroupId: firstSuperGroup }]);
              }}
            >
              Add super group authority
            </AddButton>

            <h3 className={subheadingClass}>Posts in super groups</h3>
            <p className="-mt-2 text-meta text-muted-foreground">
              Members of the super group&apos;s groups who hold the post.
            </p>
            {posts.map((row) => (
              <Row
                key={row.key}
                deleteLabel="Delete post"
                onDelete={() => {
                  setPosts(posts.filter((other) => other.key !== row.key));
                }}
              >
                <SuperGroupSelect
                  label="Super group of post"
                  options={options}
                  value={row.superGroupId}
                  onChange={(superGroupId) => {
                    setPosts(
                      posts.map((other) =>
                        other.key === row.key ? { ...other, superGroupId } : other,
                      ),
                    );
                  }}
                />
                <NativeSelect
                  aria-label="Post"
                  required
                  value={row.postId}
                  onChange={(event) => {
                    const postId = event.currentTarget.value;
                    setPosts(
                      posts.map((other) => (other.key === row.key ? { ...other, postId } : other)),
                    );
                  }}
                >
                  {options.posts.map((post) => (
                    <NativeSelectOption key={post.id} value={post.id}>
                      {post.enName}
                    </NativeSelectOption>
                  ))}
                </NativeSelect>
              </Row>
            ))}
            <AddButton
              onClick={() => {
                setPosts([
                  ...posts,
                  { key: newKey(), superGroupId: firstSuperGroup, postId: firstPost },
                ]);
              }}
            >
              Add post authority
            </AddButton>

            <h3 className={subheadingClass}>Users</h3>
            {users.map((row) => (
              <Row
                key={row.key}
                deleteLabel="Delete user"
                onDelete={() => {
                  setUsers(users.filter((other) => other.key !== row.key));
                }}
              >
                <UserPicker
                  className="min-w-0 flex-1 basis-64"
                  people={people}
                  required
                  value={row.userId}
                  onChange={(userId) => {
                    setUsers(
                      users.map((other) => (other.key === row.key ? { ...other, userId } : other)),
                    );
                  }}
                />
              </Row>
            ))}
            <AddButton
              onClick={() => {
                setUsers([...users, { key: newKey(), userId: undefined }]);
              }}
            >
              Add user authority
            </AddButton>
            {errors.members ? <FieldError>{errors.members}</FieldError> : null}
          </div>
        </CardContent>
        <CardFooter>
          {authority ? (
            <Button variant="secondary" onClick={onDone}>
              Cancel
            </Button>
          ) : null}
          <Button type="submit">Save</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

/** A part of the authority form, with a rule above it. */
const subheadingClass =
  "mt-2 border-t pt-4 text-sm font-semibold first:mt-0 first:border-t-0 first:pt-0";

function Row({
  deleteLabel,
  onDelete,
  children,
}: {
  deleteLabel: string;
  onDelete: () => void;
  children: ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-center gap-3 [&>[data-slot=native-select-wrapper]]:min-w-48 [&>[data-slot=native-select-wrapper]]:flex-1 [&>[data-slot=native-select-wrapper]]:basis-48">
      {children}
      <Button variant="secondary" size="sm" aria-label={deleteLabel} onClick={onDelete}>
        Delete
      </Button>
    </div>
  );
}

function AddButton({ onClick, children }: { onClick: () => void; children: ReactNode }) {
  return (
    <div>
      <Button variant="secondary" onClick={onClick}>
        <Plus aria-hidden />
        {children}
      </Button>
    </div>
  );
}

function SuperGroupSelect({
  label,
  options,
  value,
  onChange,
}: {
  label: string;
  options: Options;
  value: string;
  onChange: (superGroupId: string) => void;
}) {
  return (
    <NativeSelect
      aria-label={label}
      required
      value={value}
      onChange={(event) => {
        onChange(event.currentTarget.value);
      }}
    >
      {options.superGroups.map((superGroup) => (
        <NativeSelectOption key={superGroup.id} value={superGroup.id}>
          {superGroup.prettyName}
        </NativeSelectOption>
      ))}
    </NativeSelect>
  );
}
