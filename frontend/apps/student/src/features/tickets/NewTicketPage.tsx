import { useRef, useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import {
  App,
  Button,
  Card,
  Form,
  Input,
  Select,
  Space,
  Typography,
} from "antd";
import { useNavigate } from "react-router-dom";
import { createTicket } from "@educycle/api";
import type { TicketCategory } from "@educycle/api";
import {
  FileUpload,
  PageHeader,
  TICKET_CATEGORIES,
  newId,
} from "@educycle/shared";

export function NewTicketPage() {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const qc = useQueryClient();
  const requestId = useRef(newId());
  const [files, setFiles] = useState<string[]>([]);
  const [uploadBusy, setUploadBusy] = useState(false);
  const mutation = useMutation({
    mutationFn: (v: {
      title: string;
      category: TicketCategory;
      content: string;
      pagePath?: string;
    }) =>
      createTicket({
        ...v,
        title: v.title.trim(),
        content: v.content.trim(),
        pagePath: v.pagePath?.trim(),
        fileIds: files,
        clientRequestId: requestId.current,
      }),
    onSuccess: (t) => {
      void qc.invalidateQueries({ queryKey: ["tickets"] });
      message.success("工单已提交");
      navigate(`/tickets/${t.id}`, { replace: true });
    },
    onError: (err) =>
      message.error(err instanceof Error ? err.message : "提交失败，请重试"),
  });
  return (
    <div style={{ maxWidth: 760, margin: "0 auto" }}>
      <PageHeader
        title="提交反馈工单"
        extra={<Button onClick={() => navigate("/tickets")}>返回列表</Button>}
      />
      <Card>
        <Form
          layout="vertical"
          initialValues={{ category: "BUG" }}
          onFinish={(v) => mutation.mutate(v)}
        >
          <Form.Item
            name="category"
            label="问题类型"
            rules={[{ required: true }]}
          >
            <Select
              options={Object.entries(TICKET_CATEGORIES).map(
                ([value, label]) => ({ value, label }),
              )}
            />
          </Form.Item>
          <Form.Item
            name="title"
            label="标题"
            rules={[
              { required: true, whitespace: true, message: "请填写标题" },
              { max: 80 },
            ]}
          >
            <Input
              maxLength={80}
              showCount
              placeholder="简要描述遇到的问题或建议"
            />
          </Form.Item>
          <Form.Item
            name="content"
            label="详细说明"
            rules={[
              { required: true, whitespace: true, message: "请填写详细说明" },
              { max: 4000 },
            ]}
          >
            <Input.TextArea
              rows={7}
              maxLength={4000}
              showCount
              placeholder={`建议说明：
1. 在哪个页面、进行了什么操作
2. 期望出现什么结果
3. 实际遇到什么问题`}
            />
          </Form.Item>
          <Form.Item
            name="pagePath"
            label="问题页面（选填）"
            extra="填写站内路径，如 /items；不要包含查询参数。"
            rules={[
              { max: 200 },
              {
                validator: (_, value) =>
                  !value || /^\/(?!\/)[^?#\\\s]*$/.test(value.trim())
                    ? Promise.resolve()
                    : Promise.reject(
                        new Error("请填写以 / 开头且不含查询参数的站内路径"),
                      ),
              },
            ]}
          >
            <Input maxLength={200} placeholder="例如 /items" />
          </Form.Item>
          <Form.Item label="问题截图（选填）">
            <FileUpload
              purpose="support_image"
              value={files}
              onChange={setFiles}
              maxCount={5}
              maxMB={5}
              accept="image/jpeg,image/png,image/webp"
              onBusyChange={setUploadBusy}
              tip="最多 5 张，每张不超过 5 MB。截图中请遮挡密码和个人隐私信息。"
            />
          </Form.Item>
          <Space>
            <Button
              type="primary"
              htmlType="submit"
              loading={mutation.isPending}
              disabled={uploadBusy}
            >
              提交工单
            </Button>
            <Typography.Text type="secondary">
              可在工单中查看管理员回复
            </Typography.Text>
          </Space>
        </Form>
      </Card>
    </div>
  );
}
