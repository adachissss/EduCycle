import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import {
  Button,
  Card,
  Empty,
  List,
  Pagination,
  Select,
  Space,
  Tag,
  Typography,
} from "antd";
import { PlusOutlined, ReloadOutlined } from "@ant-design/icons";
import { useNavigate } from "react-router-dom";
import { listTickets } from "@educycle/api";
import type { TicketStatus } from "@educycle/api";
import {
  ErrorState,
  LoadingBlock,
  PageHeader,
  TicketStatusTag,
  TICKET_STATUSES,
  TICKET_CATEGORIES,
  formatDateTime,
} from "@educycle/shared";

export function TicketsPage() {
  const navigate = useNavigate();
  const [status, setStatus] = useState<TicketStatus>();
  const [page, setPage] = useState(0);
  const q = useQuery({
    queryKey: ["tickets", status, page],
    queryFn: () => listTickets({ status, page, size: 20 }),
  });
  return (
    <div style={{ maxWidth: 880, margin: "0 auto" }}>
      <PageHeader
        title="反馈与工单"
        extra={
          <>
            <Button icon={<ReloadOutlined />} onClick={() => void q.refetch()}>
              刷新
            </Button>
            <Button
              type="primary"
              icon={<PlusOutlined />}
              onClick={() => navigate("/tickets/new")}
            >
              提交工单
            </Button>
          </>
        }
      >
        <Typography.Paragraph type="secondary" style={{ marginTop: 10 }}>
          遇到平台 Bug 或有改进建议，可以在这里反馈并查看处理进度。
        </Typography.Paragraph>
      </PageHeader>
      <Select
        aria-label="工单状态"
        allowClear
        placeholder="全部状态"
        value={status}
        onChange={(s) => {
          setStatus(s);
          setPage(0);
        }}
        options={Object.entries(TICKET_STATUSES).map(([value, label]) => ({
          value,
          label,
        }))}
        style={{ width: 150, marginBottom: 16 }}
      />
      {q.isLoading ? (
        <LoadingBlock />
      ) : q.isError ? (
        <ErrorState message="工单加载失败" onRetry={() => void q.refetch()} />
      ) : (
        <Card>
          <List
            dataSource={q.data?.items ?? []}
            locale={{ emptyText: <Empty description="暂无反馈工单" /> }}
            renderItem={(t) => (
              <List.Item>
                <div style={{ width: "100%" }}>
                  <Space wrap>
                    <TicketStatusTag status={t.status} />
                    <Tag>{TICKET_CATEGORIES[t.category]}</Tag>
                    <Typography.Text type="secondary">#{t.id}</Typography.Text>
                  </Space>
                  <div style={{ margin: "10px 0" }}>
                    <Typography.Link
                      onClick={() => navigate(`/tickets/${t.id}`)}
                      style={{ fontSize: 16, overflowWrap: "anywhere" }}
                    >
                      {t.title}
                    </Typography.Link>
                  </div>
                  <Typography.Text type="secondary">
                    更新于 {formatDateTime(t.updatedAt)} · {t.messageCount}{" "}
                    条记录
                  </Typography.Text>
                </div>
              </List.Item>
            )}
          />
          <Pagination
            current={page + 1}
            total={q.data?.total ?? 0}
            pageSize={20}
            showSizeChanger={false}
            hideOnSinglePage
            onChange={(p) => setPage(p - 1)}
            style={{ marginTop: 16 }}
          />
        </Card>
      )}
    </div>
  );
}
