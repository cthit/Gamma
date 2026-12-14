import { hasPendingSuggestion } from "@/components/groups/alumni";
import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link, useLocation } from "@tanstack/react-router";
import { ArrowRight, Link2 } from "lucide-react";
import { useRef } from "react";
import { ActionButton } from "@/components/action-button";
import { ConfirmButton } from "@/components/confirm-button";
import { GroupName } from "@/components/groups/group-name";
import { alumniLinksQuery, present, requireAdmin } from "@/components/groups/queries";
import { Page } from "@/components/page";
import {
  AlumniDecision,
  SuperGroupsService,
  type AlumniLink,
  type AlumniLinkGroup,
  type AlumniSuggestion,
} from "@/gen/gamma/web/v1/groups_pb";
import { BusyScope } from "@/lib/busy-scope";
import { ensureQuery } from "@/lib/query";
import { toast } from "@/lib/toast";
import { refreshDirectory } from "@/lib/refresh-directory";

export const Route = createFileRoute("/_app/groups/alumni-links")({
  loader: async ({ context: { queryClient }, ...load }) => {
    await requireAdmin(queryClient, load);
    await ensureQuery(queryClient, load, SuperGroupsService.method.listAlumniLinks, {});
  },
  component: AlumniLinksPage,
});

type Review = (
  alumni: AlumniLinkGroup,
  current: AlumniLinkGroup,
  decision: AlumniDecision,
) => Promise<void>;

function AlumniLinksPage() {
  const filters = useLocation({ select: (location) => location.state.groupFilters });
  const queryClient = useQueryClient();
  const { data } = useSuspenseQuery(alumniLinksQuery());
  const mutation = useMutation(SuperGroupsService.method.reviewAlumniSuggestion);
  const titleRef = useRef<HTMLHeadingElement>(null);
  const pending: AlumniLink[] = [];
  const linked: AlumniLink[] = [];
  const separate: AlumniLink[] = [];
  for (const link of data.links) {
    if (link.status.case === "linked") linked.push(link);
    else if (hasPendingSuggestion(link)) pending.push(link);
    else separate.push(link);
  }

  const review: Review = async (alumni, current, decision) => {
    try {
      await mutation.mutateAsync({
        alumniId: alumni.id,
        version: alumni.version,
        currentId: current.id,
        currentVersion: current.version,
        decision,
      });
    } finally {
      await refreshDirectory(queryClient);
    }
    toast.success(
      decision === AlumniDecision.CONNECT
        ? alumni.prettyName + " is now linked to " + current.prettyName + "."
        : alumni.prettyName + " will stay separate.",
    );
    titleRef.current?.focus({ preventScroll: true });
  };

  return (
    <Page
      title="Alumni links"
      width="narrow"
      back={{ to: "/groups", label: "Groups", search: { ...filters } }}
      description="Link an alumni group to show its past rosters in the current group’s yearbook. Memberships and access stay unchanged."
    >
      <BusyScope>
        <section aria-labelledby="suggestions" className="space-y-2">
          <h2 id="suggestions" ref={titleRef} tabIndex={-1} className="text-base font-semibold">
            Suggestions{" "}
            <span className="text-sm font-normal text-muted-foreground">{pending.length}</span>
          </h2>
          {pending.length > 0 ? (
            <LinkList entries={pending} review={review} />
          ) : (
            <p className="rounded-lg border bg-card p-4 text-sm text-muted-foreground">
              No suggestions right now. Alumni groups can stay separate.
            </p>
          )}
        </section>
        {linked.length > 0 ? (
          <section aria-labelledby="linked" className="space-y-2">
            <h2 id="linked" className="text-base font-semibold">
              Linked yearbooks
            </h2>
            <LinkList entries={linked} review={review} />
          </section>
        ) : null}
        {separate.length > 0 ? (
          <details className="space-y-2">
            <summary className="cursor-pointer rounded-md py-2 font-semibold focus-visible:outline-ring">
              Separate groups ({separate.length})
            </summary>
            <LinkList entries={separate} review={review} />
          </details>
        ) : null}
      </BusyScope>
      <p className="text-sm text-muted-foreground">
        To choose a different group or remove a link, open the alumni group and select{" "}
        <strong>Edit</strong>.
      </p>
    </Page>
  );
}

function LinkList({ entries, review }: { entries: AlumniLink[]; review: Review }) {
  return (
    <ul className="divide-y rounded-xl border bg-card shadow-card">
      {entries.map(({ alumni: source, status }) => {
        const alumni = present(source);
        const suggestion = status.case === "suggestion" ? status.value : undefined;
        const current = status.case === "linked" ? status.value : suggestion?.current;
        return (
          <li key={alumni.id}>
            <article
              aria-label={alumni.prettyName}
              className="flex flex-col gap-3 p-3.5 sm:flex-row sm:items-center sm:justify-between sm:px-4"
            >
              <div className="min-w-0 space-y-1">
                <h3 className="flex flex-wrap items-center gap-x-2 gap-y-1 text-base font-semibold">
                  <YearbookLink group={alumni} />
                  {current ? (
                    <>
                      <span className="sr-only">
                        {suggestion ? "Suggested match" : "Linked to"}
                      </span>
                      {suggestion ? (
                        <ArrowRight className="size-4 text-muted-foreground" aria-hidden />
                      ) : (
                        <Link2 className="size-4 text-muted-foreground" aria-hidden />
                      )}
                      <YearbookLink group={current} />
                    </>
                  ) : null}
                </h3>
                {suggestion ? <Evidence suggestion={suggestion} /> : null}
              </div>
              {suggestion && current ? (
                <div className="flex flex-wrap items-center gap-2 sm:shrink-0">
                  {!suggestion.dismissed ? (
                    <ActionButton
                      variant="ghost"
                      size="sm"
                      action={() => review(alumni, current, AlumniDecision.KEEP_SEPARATE)}
                    >
                      Keep separate
                    </ActionButton>
                  ) : null}
                  <ConfirmButton
                    title={"Connect " + alumni.prettyName + " to " + current.prettyName + "?"}
                    description={
                      "Past rosters will also appear in " +
                      current.prettyName +
                      "’s yearbook. You can remove this link later."
                    }
                    confirm="Connect yearbooks"
                    variant="default"
                    size="sm"
                    action={() => review(alumni, current, AlumniDecision.CONNECT)}
                  >
                    Connect
                  </ConfirmButton>
                </div>
              ) : null}
            </article>
          </li>
        );
      })}
    </ul>
  );
}

function YearbookLink({ group }: { group: AlumniLinkGroup }) {
  return (
    <Link
      to="/super-groups/$id"
      params={{ id: group.id }}
      className="min-w-0 max-w-full text-primary-text hover:underline"
    >
      <GroupName name={group.prettyName} />
    </Link>
  );
}

function Evidence({ suggestion }: { suggestion: AlumniSuggestion }) {
  const { terms, firstYear, lastYear, names } = suggestion;
  const years = firstYear === lastYear ? String(firstYear) : `${firstYear}–${lastYear}`;
  const label = terms === 1 ? "1 past term" : `${terms} past terms`;
  return (
    <p className="text-sm wrap-break-word text-muted-foreground">
      {years} · {label} {names.length === 1 ? "named" : "using the names"} {names.join(", ")}
    </p>
  );
}
