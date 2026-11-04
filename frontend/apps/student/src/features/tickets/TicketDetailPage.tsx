import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { App, Button, Result } from "antd";
import { useNavigate, useParams } from "react-router-dom";
import {
  closeTicket,
  getTicket,
  getTicketMessages,
  replyTicket,
} from "@educycle/api";
import type { SupportTicket, TicketReply } from "@educycle/api";
import {
  ErrorState,
  LoadingBlock,
  PageHeader,
  TicketConversation,
} from "@educycle/shared";

export function TicketDetailPage() {
  const { id = "" } = useParams();
  const navigate = useNavigate();
  const { message } = App.useApp();
  const qc = useQueryClient();
  const permitted = true;
  const [page, setPage] = useState(0);
  const key = ["ticket", "student", id];
  const q = useQuery({
    queryKey: key,
    queryFn: () => getTicket(id, false),
    enabled: permitted,
  });
  const thread = useQuery({
    queryKey: [...key, "messages", page],
    queryFn: () => getTicketMessages(id, page, false),
    enabled: permitted,
  });
  const refresh = () => {
    void q.refetch();
    void thread.refetch();
  };
  const updated = (t: SupportTicket) => {
    qc.setQueryData(key, t);
    setPage(Math.max(0, Math.floor((t.messageCount - 1) / 20)));
    void qc.invalidateQueries({ queryKey: [...key, "messages"] });
    void qc.invalidateQueries({ queryKey: ["tickets"] });
  };
  const failed = (err: unknown) => {
    message.error(err instanceof Error ? err.message : "操作失败");
    refresh();
  };
  const reply = useMutation({
    mutationFn: (r: TicketReply) => replyTicket(id, r, false),
    onSuccess: (t) => {
      updated(t);
      message.success("回复已发送");
    },
    onError: failed,
  });
  const close = useMutation({
    mutationFn: () => closeTicket(id, q.data!.version),
    onSuccess: (t) => {
      updated(t);
      message.success("工单已关闭");
    },
    onError: failed,
  });
  if (!permitted) return <Result status="403" title="仅管理员可查看反馈工单" />;
  return (
    <div style={{ maxWidth: 960, margin: "0 auto" }}>
      <PageHeader
        title="工单详情"
        extra={
          <>
            <Button onClick={() => navigate("/tickets")}>返回列表</Button>
            <Button onClick={refresh}>刷新</Button>
          </>
        }
      />
      {q.isLoading || thread.isLoading ? (
        <LoadingBlock />
      ) : q.isError || thread.isError ? (
        <ErrorState message="工单加载失败或无权查看" onRetry={refresh} />
      ) : (
        q.data && (
          <TicketConversation
            key={id}
            ticket={q.data}
            messages={thread.data?.items ?? []}
            total={thread.data?.total ?? 0}
            page={page}
            onPage={setPage}
            admin={false}
            busy={reply.isPending || close.isPending}
            onReply={async (r) => {
              await reply.mutateAsync(r);
            }}
            onClose={() => close.mutate()}
          />
        )
      )}
    </div>
  );
}
