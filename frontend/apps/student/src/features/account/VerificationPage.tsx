import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { App, Alert, Button, Card, Descriptions, Form, Input, Result, Space, Typography } from 'antd';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { getMyVerification, submitVerification } from '@educycle/api';
import { errorCode, isApiError } from '@educycle/api';
import { FileImage, FileUpload, LoadingBlock, PageHeader, useErrorHandler, useRhfInput } from '@educycle/shared';
import { formatDateTime } from '@educycle/shared';

const schema = z.object({
  fullName: z.string().min(1, '请输入姓名').max(32, '姓名至多 32 位'),
  studentNo: z.string().min(1, '请输入学号').max(32, '学号至多 32 位'),
  proofFileId: z.string().min(1, '请上传证明图'),
});

type FormValues = z.infer<typeof schema>;

/**
 * 校园认证（01 §3.6）：按 status 渲染四种视图。
 * 学号一律展示接口返回的脱敏值（studentNoMasked），不展示完整学号。
 */
export function VerificationPage() {
  const { message } = App.useApp();
  const queryClient = useQueryClient();
  const handleApiError = useErrorHandler({ verificationPath: '/verification', sanctionsPath: '/sanctions' });

  const { data, isLoading, isError, error, refetch, isRefetching } = useQuery({
    queryKey: ['verification', 'me'],
    queryFn: getMyVerification,
  });

  const [submitting, setSubmitting] = useState(false);
  const {
    control,
    handleSubmit,
    setValue,
    watch,
    formState: { errors },
  } = useForm<FormValues>({
    resolver: zodResolver(schema),
    defaultValues: { fullName: '', studentNo: '', proofFileId: '' },
  });
  const proofFileId = watch('proofFileId');
  const fullName = useRhfInput(control, 'fullName');
  const studentNo = useRhfInput(control, 'studentNo');

  const onSubmit = async (values: FormValues) => {
    setSubmitting(true);
    try {
      await submitVerification({
        fullName: values.fullName,
        studentNo: values.studentNo,
        proofFileId: values.proofFileId,
      });
      message.success('认证材料已提交，等待审核');
      await queryClient.invalidateQueries({ queryKey: ['verification', 'me'] });
    } catch (err) {
      const code = errorCode(err);
      if (code === 'CONFLICT') {
        message.info(isApiError(err) ? err.message : '账号已认证');
        await queryClient.invalidateQueries({ queryKey: ['verification', 'me'] });
      } else if (code === 'RATE_LIMITED') {
        message.warning('每日提交次数限制（3 次/天），请明日再试');
      } else if (code === 'VALIDATION_ERROR') {
        message.error(isApiError(err) ? err.message : '输入有误，请检查');
      } else {
        handleApiError(err);
      }
    } finally {
      setSubmitting(false);
    }
  };

  if (isLoading) return <LoadingBlock />;
  if (isError) {
    return (
      <PageHeader title="校园认证">
        <Button onClick={() => void refetch()}>重试</Button>
      </PageHeader>
    );
  }

  const v = data!;

  // 提交表单（UNVERIFIED / REJECTED 共用；REJECTED 附驳回原因横幅）
  const renderForm = () => (
    <Card title="提交认证" size="small">
      {v.status === 'REJECTED' && (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 16 }}
          message="上次提交被驳回"
          description={`驳回原因：${v.reason ?? '—'}`}
        />
      )}
      <Form layout="vertical" requiredMark={false} onFinish={(f) => void handleSubmit(onSubmit)(f)}>
        <Form.Item label="姓名" validateStatus={errors.fullName ? 'error' : undefined} help={errors.fullName?.message}>
          <Input placeholder="真实姓名" maxLength={32} {...fullName} />
        </Form.Item>
        <Form.Item label="学号" validateStatus={errors.studentNo ? 'error' : undefined} help={errors.studentNo?.message}>
          <Input placeholder="学号" maxLength={32} {...studentNo} />
        </Form.Item>
        <Form.Item
          label="证明图（学生证 / 校园卡 / 学信网学籍证明截图）"
          validateStatus={errors.proofFileId ? 'error' : undefined}
          help={errors.proofFileId?.message ?? '支持学生证、校园卡或学信网学籍证明截图，提交后由平台审核'}
        >
          <FileUpload
            purpose="verification_proof"
            maxCount={1}
            maxMB={5}
            accept="image/jpeg,image/png,image/webp"
            value={v.proofFileId && v.status === 'REJECTED' ? [v.proofFileId] : []}
            onChange={(ids) => setValue('proofFileId', ids[0] ?? '', { shouldValidate: true })}
          />
        </Form.Item>
        <Button type="primary" htmlType="submit" block loading={submitting}>
          {v.status === 'REJECTED' ? '重新提交' : '提交认证'}
        </Button>
      </Form>
    </Card>
  );

  return (
    <div style={{ maxWidth: 720, margin: '0 auto' }}>
      <PageHeader title="校园认证" />
      <Space direction="vertical" size={16} style={{ width: '100%' }}>
        {v.status === 'UNVERIFIED' && renderForm()}

        {v.status === 'PENDING' && (
          <Card size="small">
            <Result
              status="info"
              title="认证审核中"
              subTitle="审核结果将通过通知提醒"
              extra={<Button loading={isRefetching} onClick={() => void refetch()}>刷新状态</Button>}
            />
            <Descriptions column={1} size="small" labelStyle={{ width: 88 }}>
              <Descriptions.Item label="姓名">{v.fullName ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="学号">{v.studentNoMasked ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="提交时间">{formatDateTime(v.submittedAt)}</Descriptions.Item>
            </Descriptions>
            {v.proofFileId && (
              <div style={{ marginTop: 12 }}>
                <FileImage fileId={v.proofFileId} width={140} height={140} alt="认证证明" />
              </div>
            )}
          </Card>
        )}

        {v.status === 'VERIFIED' && (
          <Card size="small">
            <Result status="success" title="已通过校园认证" />
            <Descriptions column={1} size="small" labelStyle={{ width: 88 }}>
              <Descriptions.Item label="姓名">{v.fullName ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="学号">{v.studentNoMasked ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="提交时间">{formatDateTime(v.submittedAt)}</Descriptions.Item>
              <Descriptions.Item label="审核时间">{formatDateTime(v.reviewedAt)}</Descriptions.Item>
            </Descriptions>
          </Card>
        )}

        {v.status === 'REJECTED' && renderForm()}
      </Space>
    </div>
  );
}
