import { Form } from 'antd';
import { SaveOutlined, SendOutlined } from '@ant-design/icons';
import { useMutation, useQuery } from '@tanstack/react-query';
import { App, Button, Space } from 'antd';
import { useNavigate } from 'react-router-dom';
import { createDemand, errorCode, listCategories, listMeetingPlaces } from '@educycle/api';
import { PageHeader } from '@educycle/shared';
import { DemandFormFields, toDemandRequest } from './DemandForm';
import type { DemandFormValues } from './DemandForm';

/**
 * 发布求租（09 §3.2）：保存草稿（submit=false）/ 提交审核（submit=true）。
 * 错误分支：VERIFICATION_REQUIRED → 认证入口；RATE_LIMITED 5 次/天；字段错误内联定位。
 */
export function DemandFormPage() {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const [form] = Form.useForm();
  const categoriesQ = useQuery({ queryKey: ['categories'], queryFn: listCategories });
  const placesQ = useQuery({ queryKey: ['meeting-places'], queryFn: listMeetingPlaces, staleTime: 10 * 60_000 });

  const submitMut = useMutation({
    mutationFn: async (submit: boolean) => {
      const v = (await form.validateFields().catch((e) => {
        // 定位到第一个未填项（validateFields 不触发 Form 的自动滚动）
        const first = (e as { errorFields?: { name: (string | number)[] }[] })?.errorFields?.[0];
        if (first?.name?.length) form.scrollToField(first.name, { block: 'center' });
        throw new Error('FORM_VALIDATION');
      })) as DemandFormValues;
      const category = categoriesQ.data?.find((c) => c.id === v.categoryId);
      return createDemand(toDemandRequest(v, category, submit, placesQ.data));
    },
    onSuccess: (res) => {
      message.success(res.status === 'PENDING' ? '已提交审核' : '已保存草稿');
      navigate('/my/demands', { state: { tab: res.status === 'PENDING' ? 'PENDING' : 'DRAFT' } });
    },
    onError: (err) => {
      if (err instanceof Error && err.message === 'FORM_VALIDATION') {
        message.warning('表单还有未填写的必填项，请检查标红处');
        return;
      }
      const code = errorCode(err);
      if (code === 'VERIFICATION_REQUIRED') {
        message.warning('完成校园认证后即可发布求租');
        navigate('/verification');
      } else if (code === 'RATE_LIMITED') {
        message.warning('每天最多发布 5 次求租，请稍后再试');
      } else {
        message.error(err instanceof Error ? err.message : '保存失败，请重试');
      }
    },
  });

  return (
    <div style={{ maxWidth: 840, margin: '0 auto' }}>
      <PageHeader title="发布求租" />
      <DemandFormFields form={form} />
      <Space>
        <Button icon={<SaveOutlined />} loading={submitMut.isPending} onClick={() => submitMut.mutate(false)}>
          保存草稿
        </Button>
        <Button type="primary" icon={<SendOutlined />} loading={submitMut.isPending} onClick={() => submitMut.mutate(true)}>
          提交审核
        </Button>
      </Space>
    </div>
  );
}
