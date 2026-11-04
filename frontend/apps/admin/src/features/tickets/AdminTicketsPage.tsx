import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Button, Input, Result, Select, Space, Table, Tag } from "antd";
import { useNavigate } from "react-router-dom";
import { listTickets } from "@educycle/api";
import type {
  SupportTicket,
  TicketCategory,
  TicketStatus,
} from "@educycle/api";
import {
  ErrorState,
  PageHeader,
  TicketStatusTag,
  TICKET_STATUSES,
  TICKET_CATEGORIES,
  formatDateTime,
} from "@educycle/shared";
import { useSession } from "../../store/session";

export function AdminTicketsPage() {
  const role = useSession((s) => s.user?.role);
  const navigate = useNavigate();
  const [status, setStatus] = useState<TicketStatus>();
  const [category, setCategory] = useState<TicketCategory>();
  const [keyword, setKeyword] = useState("");
  const [page, setPage] = useState(0);
  const q = useQuery({
    queryKey: ["tickets", "admin", status, category, keyword, page],
    queryFn: () =>
      listTickets({ status, category, keyword, page, size: 20 }, true),
    enabled: role === "ADMIN",
  });
  if (role !== "ADMIN")
    return <Result status="403" title="仅管理员可查看反馈工单" />;
  return (
    <div>
      <PageHeader
        title="反馈工单"
        extra={<Button onClick={() => void q.refetch()}>刷新</Button>}
      />
      <Space wrap style={{ marginBottom: 16 }}>
        <Select
          aria-label="工单状态"
          allowClear
          placeholder="全部状态"
          value={status}
          onChange={(v) => {
            setStatus(v);
            setPage(0);
          }}
          options={Object.entries(TICKET_STATUSES).map(([value, label]) => ({
            value,
            label,
          }))}
          style={{ width: 150 }}
        />
        <Select
          aria-label="工单类型"
          allowClear
          placeholder="全部类型"
          value={category}
          onChange={(v) => {
            setCategory(v);
            setPage(0);
          }}
          options={Object.entries(TICKET_CATEGORIES).map(([value, label]) => ({
            value,
            label,
          }))}
          style={{ width: 150 }}
        />
        <Input.Search
          allowClear
          placeholder="搜索工单标题"
          maxLength={80}
          onSearch={(v) => {
            setKeyword(v.trim());
            setPage(0);
          }}
          style={{ width: 240 }}
        />
      </Space>
      {q.isError ? (
        <ErrorState message="工单加载失败" onRetry={() => void q.refetch()} />
      ) : (
        <Table<SupportTicket>
          rowKey="id"
          loading={q.isLoading}
          dataSource={q.data?.items ?? []}
          scroll={{ x: 850 }}
          columns={[
            { title: "编号", dataIndex: "id", width: 75 },
            {
              title: "标题",
              dataIndex: "title",
              render: (v: string, r) => (
                <Button
                  type="link"
                  style={{
                    padding: 0,
                    maxWidth: 320,
                    overflow: "hidden",
                    textOverflow: "ellipsis",
                  }}
                  onClick={() => navigate(`/admin/tickets/${r.id}`)}
                >
                  {v}
                </Button>
              ),
            },
            {
              title: "类型",
              dataIndex: "category",
              render: (v: TicketCategory) => <Tag>{TICKET_CATEGORIES[v]}</Tag>,
              width: 110,
            },
            { title: "提交者", dataIndex: "userNickname", width: 130 },
            {
              title: "状态",
              dataIndex: "status",
              render: (v: TicketStatus) => <TicketStatusTag status={v} />,
              width: 100,
            },
            {
              title: "更新时间",
              dataIndex: "updatedAt",
              render: (v: string) => formatDateTime(v),
              width: 170,
            },
            {
              title: "操作",
              render: (_, r) => (
                <Button
                  size="small"
                  onClick={() => navigate(`/admin/tickets/${r.id}`)}
                >
                  查看处理
                </Button>
              ),
              width: 100,
            },
          ]}
          pagination={{
            current: page + 1,
            pageSize: 20,
            total: q.data?.total ?? 0,
            showSizeChanger: false,
            onChange: (p) => setPage(p - 1),
          }}
        />
      )}
    </div>
  );
}
