import { useState } from "react";
import {
  Alert,
  Button,
  Card,
  Form,
  Input,
  Pagination,
  Popconfirm,
  Select,
  Space,
  Tag,
  Typography,
} from "antd";
import type {
  SupportTicket,
  SupportMessage,
  TicketReply,
  TicketStatus,
} from "@educycle/api";
import { EvidenceList } from "./EvidenceList";
import { FileUpload } from "./FileUpload";
import { formatDateTime } from "../format";

export const TICKET_CATEGORIES = {
  BUG: "平台 Bug",
  SUGGESTION: "功能建议",
  OTHER: "其他问题",
};
export const TICKET_STATUSES = {
  OPEN: "待处理",
  IN_PROGRESS: "处理中",
  RESOLVED: "已解决",
  CLOSED: "已关闭",
};
const colors = {
  OPEN: "orange",
  IN_PROGRESS: "blue",
  RESOLVED: "green",
  CLOSED: "default",
};
export const TicketStatusTag = ({ status }: { status: TicketStatus }) => (
  <Tag color={colors[status]}>{TICKET_STATUSES[status]}</Tag>
);

interface Props {
  ticket: SupportTicket;
  messages: SupportMessage[];
  page: number;
  total: number;
  admin?: boolean;
  busy: boolean;
  onPage: (page: number) => void;
  onReply: (reply: TicketReply) => Promise<void>;
  onClose?: () => void;
}
export function TicketConversation({
  ticket,
  messages,
  page,
  total,
  admin = false,
  busy,
  onPage,
  onReply,
  onClose,
}: Props) {
  const [form] = Form.useForm<{ content: string; status?: TicketStatus }>();
  const [files, setFiles] = useState<string[]>([]);
  const [uploadBusy, setUploadBusy] = useState(false);
  const [uploadKey, setUploadKey] = useState(0);
  const submit = async (values: { content: string; status?: TicketStatus }) => {
    try {
      await onReply({
        content: values.content.trim(),
        fileIds: files,
        version: ticket.version,
        ...(admin && values.status ? { status: values.status } : {}),
      });
      form.resetFields();
      setFiles([]);
      setUploadKey((k) => k + 1);
    } catch {
      /* 错误由页面统一提示，保留正文与截图。 */
    }
  };
  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      <Card>
        <Space wrap>
          <TicketStatusTag status={ticket.status} />
          <Tag>{TICKET_CATEGORIES[ticket.category]}</Tag>
          <Typography.Text type="secondary">工单 #{ticket.id}</Typography.Text>
        </Space>
        <Typography.Title level={4} style={{ overflowWrap: "anywhere" }}>
          {ticket.title}
        </Typography.Title>
        <Typography.Text type="secondary">
          {admin ? `${ticket.userNickname} · ` : ""}
          {formatDateTime(ticket.createdAt)} 提交
        </Typography.Text>
        {ticket.pagePath && (
          <div style={{ marginTop: 8, overflowWrap: "anywhere" }}>
            问题页面：{ticket.pagePath}
          </div>
        )}
      </Card>
      <Card title="沟通记录">
        <Space direction="vertical" size={20} style={{ width: "100%" }}>
          {messages.map((m) => (
            <div
              key={m.id}
              style={{
                padding: 16,
                borderRadius: 10,
                background: m.adminReply ? "#f0f7ff" : "#fafafa",
                border: "1px solid #f0f0f0",
              }}
            >
              <Space wrap>
                <Typography.Text strong>
                  {m.adminReply ? "平台管理员" : ticket.userNickname}
                </Typography.Text>
                <Typography.Text type="secondary">
                  {formatDateTime(m.createdAt)}
                </Typography.Text>
                {m.status && <TicketStatusTag status={m.status} />}
              </Space>
              <Typography.Paragraph
                style={{
                  whiteSpace: "pre-wrap",
                  overflowWrap: "anywhere",
                  marginTop: 12,
                }}
              >
                {m.content}
              </Typography.Paragraph>
              {m.fileIds.length > 0 && (
                <EvidenceList
                  fileIds={m.fileIds}
                  namePrefix={`ticket-${ticket.id}`}
                />
              )}
            </div>
          ))}
          <Pagination
            current={page + 1}
            total={total}
            pageSize={20}
            showSizeChanger={false}
            hideOnSinglePage
            onChange={(p) => onPage(p - 1)}
          />
        </Space>
      </Card>
      {ticket.status === "CLOSED" ? (
        <Alert
          type="info"
          showIcon
          message="工单已关闭。如有新的问题，请另行提交工单。"
        />
      ) : (
        <Card title={admin ? "回复与处理" : "补充信息"}>
          {!admin && ticket.status === "RESOLVED" && (
            <Alert
              type="success"
              showIcon
              message="问题已标记解决。仍有问题可以继续补充，工单会重新进入处理中。"
              style={{ marginBottom: 16 }}
            />
          )}
          <Form form={form} layout="vertical" onFinish={submit}>
            <Form.Item
              name="content"
              label={admin ? "回复内容" : "补充说明"}
              rules={[
                { required: true, whitespace: true, message: "请填写说明" },
                { max: 4000 },
              ]}
            >
              <Input.TextArea
                rows={4}
                maxLength={4000}
                showCount
                placeholder={
                  admin
                    ? "说明处理进展、解决办法或需要用户补充的信息"
                    : "补充操作步骤、遇到的现象或最新情况"
                }
              />
            </Form.Item>
            <Form.Item label="截图（选填）">
              <FileUpload
                key={uploadKey}
                purpose="support_image"
                value={files}
                onChange={setFiles}
                maxCount={5}
                maxMB={5}
                accept="image/jpeg,image/png,image/webp"
                onBusyChange={setUploadBusy}
              />
            </Form.Item>
            {admin && (
              <Form.Item name="status" label="处理状态">
                <Select
                  allowClear
                  placeholder="保持当前状态"
                  options={Object.entries(TICKET_STATUSES)
                    .filter(([k]) => k !== "OPEN")
                    .map(([value, label]) => ({ value, label }))}
                />
              </Form.Item>
            )}
            <Space wrap>
              <Button
                type="primary"
                htmlType="submit"
                loading={busy}
                disabled={uploadBusy}
              >
                {admin ? "发送回复" : "提交补充"}
              </Button>
              {!admin && (
                <Popconfirm
                  title="确认关闭工单？"
                  description="关闭后无法继续补充，如有新问题可另建工单。"
                  onConfirm={onClose}
                >
                  <Button disabled={busy}>关闭工单</Button>
                </Popconfirm>
              )}
            </Space>
          </Form>
        </Card>
      )}
    </Space>
  );
}
