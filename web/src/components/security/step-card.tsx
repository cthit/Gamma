import type { ReactNode } from "react";
import { Page } from "@/components/page";
import { SignInCard } from "@/components/sign-in-card";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { BusyScope } from "@/lib/busy-scope";
import { RpcForm } from "@/lib/rpc-form";

/**
 * A step of changing how the user signs in, such as saving a recovery key. From the sign in and
 * security page it is a page of its own, with a link back. While setting up sign-in, it is the
 * sign-in card. With `onSave`, the card is a form that saves with it (see RpcForm). Either way,
 * the card is a busy scope: its save and its actions are done one at a time (see lib/busy.ts).
 */
export function StepCard({
  title,
  children,
  actions,
  standalone = false,
  onSave,
}: {
  title: ReactNode;
  children: ReactNode;
  actions?: ReactNode;
  standalone?: boolean;
  onSave?: (() => Promise<unknown>) | undefined;
}) {
  const card = standalone ? (
    <SignInCard
      wide
      footer={actions ? <div className="flex flex-wrap justify-end gap-3">{actions}</div> : null}
    >
      <h2 className="text-heading">{title}</h2>
      {children}
    </SignInCard>
  ) : (
    <Page title={title} width="narrow" back={{ to: "/me/security", label: "Sign in and security" }}>
      <Card>
        <CardContent>{children}</CardContent>
        {actions ? <CardFooter>{actions}</CardFooter> : null}
      </Card>
    </Page>
  );
  return onSave ? (
    <RpcForm className="contents" onSave={onSave}>
      {card}
    </RpcForm>
  ) : (
    <BusyScope>{card}</BusyScope>
  );
}
