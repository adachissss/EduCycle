import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  App,
  Button,
  Card,
  Descriptions,
  Divider,
  Form,
  Modal,
  Popconfirm,
  Radio,
  Space,
  Tag,
  Typography,
} from 'antd';
import { ArrowLeftOutlined, EditOutlined, MessageOutlined, SendOutlined, ShopOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import {
  closeDemand,
  errorCode,
  getDemand,
  listCategories,
  listDemandContacts,
  listMeetingPlaces,
  submitDemand,
  updateDemand,
} from '@educycle/api';
import type { Demand, DemandContactItem } from '@educycle/api';
import {
  DEMAND_STATUS_META,
  EmptyState,
  ErrorState,
  LoadingBlock,
  PageHeader,
  StatusTag,
  AvatarImage,
  formatCentsYuan,
  formatDateTime,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import {
  DemandFormFields,
  attrLabelMap,
  demandToFormValues,
  toDemandRequest,
} from './DemandForm';
import type { DemandFormValues } from './DemandForm';
import { DemandContactDrawer } from './DemandContactDrawer';

/**
 * 求租详情（09 §3.4）：全量信息 + 本人操作（编辑/提交审核/关闭/查看匹配）；
 * 本人 DRAFT 被驳回时顶部红色横幅 reviewReason；他人需求只读 + 商品市场入口。
 */
export function DemandDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { message, modal } = App.useApp();
  const queryClient = useQueryClient();
  const user = useSession((s) => s.user);
  const [editing, setEditing] = useState(false);
  const [editForm] = Form.useForm();
  const [contactOpen, setContactOpen] = useState(false);

  const demandQ = useQuery({
    queryKey: ['demands', 'detail', id],
    queryFn: () => getDemand(id!),
    enabled: !!id,
  });
  const categoriesQ = useQuery({ queryKey: ['categories'], queryFn: listCategories });
  const placesQ = useQuery({ queryKey: ['meeting-places'], queryFn: listMeetingPlaces });

  const d: Demand | undefined = demandQ.data;
  const iAmOwner = !!user && !!d && user.id === d.publisher.id;
  const canEdit = iAmOwner && (d!.status === 'DRAFT' || d!.status === 'ACTIVE');
  const canSubmit = iAmOwner && d!.status === 'DRAFT';
  const canClose = iAmOwner && (d!.status === 'PENDING' || d!.status === 'ACTIVE');
  const canMatch = iAmOwner && d!.status === 'ACTIVE';
  const canContact = !!d && !iAmOwner && d.status === 'ACTIVE';

  // 发布者查看“联系你的人”（任何认证用户；需求结束后仍可回溯）
  const contactsQ = useQuery({
    queryKey: ['demands', 'contacts', id],
    queryFn: () => listDemandContacts(id!),
    enabled: !!id && iAmOwner,
  });

  const openContact = () => {
    if (user?.authStatus !== 'VERIFIED') {
      message.warning('完成校园认证后即可联系求租者');
      navigate('/verification');
      return;
    }
    setContactOpen(true);
  };

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['demands'] });
    void demandQ.refetch();
  };

  const startEdit = () => {
    if (!d) return;
    if (d.status === 'ACTIVE') {
      modal.confirm({
        title: '编辑生效中的需求？',
        content: '修改后需重新审核，生效中状态暂时挂起。',
        okText: '去编辑',
        cancelText: '取消',
        onOk: () => {
          editForm.setFieldsValue(demandToFormValues(d, placesQ.data));
          setEditing(true);
        },
      });
      return;
    }
    editForm.setFieldsValue(demandToFormValues(d, placesQ.data));
    setEditing(true);
  };

  // —— 编辑保存（PATCH：DRAFT 保持草稿，ACTIVE 回 PENDING） ——
  const patchMut = useMutation({
    mutationFn: async () => {
      const v = (await editForm.validateFields().catch((e) => {
        // 定位到第一个未填项（validateFields 不触发 Form 的自动滚动）
        const first = (e as { errorFields?: { name: (string | number)[] }[] })?.errorFields?.[0];
        if (first?.name?.length) editForm.scrollToField(first.name, { block: 'center' });
        throw new Error('FORM_VALIDATION');
      })) as DemandFormValues;
      const category = categoriesQ.data?.find((c) => c.id === v.categoryId);
      return updateDemand(id!, toDemandRequest(v, category, false, placesQ.data));
    },
    onSuccess: (res) => {
      setEditing(false);
      message.success(res.status === 'PENDING' ? '已保存并提交重新审核' : '已保存');
      refresh();
    },
    onError: (err) => {
      if (err instanceof Error && err.message === 'FORM_VALIDATION') {
        message.warning('表单还有未填写的必填项，请检查标红处');
        return;
      }
      const code = errorCode(err);
      if (code === 'CONFLICT' || code === 'DEMAND_NOT_ACTIVE') {
        message.warning('需求状态已变化，请刷新后重试');
        refresh();
      } else {
        message.error(err instanceof Error ? err.message : '保存失败，请重试');
      }
    },
  });

  // —— 提交审核（DRAFT → PENDING，清空驳回原因） ——
  const submitMut = useMutation({
    mutationFn: () => submitDemand(id!),
    onSuccess: () => {
      message.success('已提交审核');
      refresh();
    },
    onError: (err) => {
      if (errorCode(err) === 'DEMAND_NOT_ACTIVE') {
        message.warning('当前状态不可提交审核');
        refresh();
      } else {
        message.error(err instanceof Error ? err.message : '提交失败，请重试');
      }
    },
  });

  // —— 关闭（PENDING/ACTIVE → 已解决 / 已关闭） ——
  const [resolvedChoice, setResolvedChoice] = useState(true);
  const [closeOpen, setCloseOpen] = useState(false);
  const closeMut = useMutation({
    mutationFn: () => closeDemand(id!, resolvedChoice),
    onSuccess: () => {
      message.success(resolvedChoice ? '已标记为已解决' : '已关闭');
      setCloseOpen(false);
      refresh();
    },
    onError: (err) => {
      if (errorCode(err) === 'DEMAND_NOT_ACTIVE') {
        message.warning('当前状态不可关闭');
        refresh();
      } else {
        message.error(err instanceof Error ? err.message : '操作失败，请重试');
      }
    },
  });

  useEffect(() => {
    setEditing(false);
  }, [id]);

  if (demandQ.isLoading) return <LoadingBlock tip="需求加载中" />;
  if (demandQ.isError) {
    const code = errorCode(demandQ.error);
    if (code === 'NOT_FOUND') {
      return (
        <div style={{ maxWidth: 840, margin: '0 auto' }}>
          <EmptyState description="求租需求不存在或已下线">
            <Button type="primary" onClick={() => navigate('/demands')}>
              返回求租墙
            </Button>
          </EmptyState>
        </div>
      );
    }
    return <ErrorState message="加载失败" onRetry={() => void demandQ.refetch()} />;
  }
  if (!d) return null;

  const labels = attrLabelMap(categoriesQ.data, d.categoryId);
  const attrs = Object.entries(d.requiredAttrs ?? {});
  const daysLeft = Math.ceil((new Date(d.expiresAt).getTime() - Date.now()) / 86_400_000);

  return (
    <div style={{ maxWidth: 840, margin: '0 auto' }}>
      {editing ? (
        <>
          <PageHeader
            title={`编辑「${d.title}」`}
            extra={
              <Space>
                <Button icon={<ArrowLeftOutlined />} onClick={() => setEditing(false)}>
                  返回详情
                </Button>
                <Button
                  type="primary"
                  loading={patchMut.isPending}
                  onClick={() => patchMut.mutate()}
                >
                  保存修改
                </Button>
              </Space>
            }
          />
          <DemandFormFields form={editForm} />
        </>
      ) : (
        <>
          <PageHeader
            title={
              <Space size={8} wrap>
                <span>{d.title}</span>
                <StatusTag value={d.status} meta={DEMAND_STATUS_META} />
              </Space>
            }
            extra={
              <Space wrap>
                {canEdit && (
                  <Button icon={<EditOutlined />} onClick={startEdit}>
                    编辑
                  </Button>
                )}
                {canSubmit && (
                  <Popconfirm
                    title="提交审核？"
                    description="提交后进入待审核，通过后开始匹配商品。"
                    onConfirm={() => submitMut.mutate()}
                    okText="提交"
                    cancelText="取消"
                  >
                    <Button type="primary" icon={<SendOutlined />} loading={submitMut.isPending}>
                      提交审核
                    </Button>
                  </Popconfirm>
                )}
                {canMatch && (
                  <Button type="primary" onClick={() => navigate(`/demands/${d.id}/matches`)}>
                    查看匹配
                  </Button>
                )}
                {canContact && (
                  <Button type="primary" icon={<MessageOutlined />} onClick={openContact}>
                    联系 TA
                  </Button>
                )}
                {canClose && (
                  <Button
                    danger
                    onClick={() => {
                      setResolvedChoice(true);
                      setCloseOpen(true);
                    }}
                  >
                    关闭
                  </Button>
                )}
              </Space>
            }
          />

          {iAmOwner && d.status === 'DRAFT' && d.reviewReason && (
            <Alert
              type="error"
              showIcon
              message="审核未通过"
              description={d.reviewReason}
              style={{ marginBottom: 16 }}
            />
          )}
        </>
      )}

      {!editing && (
        <>
          <Card size="small" style={{ marginBottom: 16 }}>
            <Descriptions
              column={1}
              size="small"
              items={[
                { key: 'purpose', label: '用途说明', children: d.purpose || '—' },
                { key: 'category', label: '品类', children: <Tag color="geekblue">{d.categoryName}</Tag> },
                {
                  key: 'dates',
                  label: '起止日期',
                  children: `${d.startDate} ~ ${d.returnDate}`,
                },
                {
                  key: 'budget',
                  label: '最高日租',
                  children: `≤ ${formatCentsYuan(d.maxDailyRentCents)}/天`,
                },
                {
                  key: 'deposit',
                  label: '押金预算',
                  children:
                    d.depositBudgetCents != null
                      ? `≤ ${formatCentsYuan(d.depositBudgetCents)}（软条件，仅提示）`
                      : '未设置',
                },
                {
                  key: 'attrs',
                  label: '必要规格',
                  children:
                    attrs.length > 0 ? (
                      <Space size={[8, 6]} wrap>
                        {attrs.map(([k, v]) => (
                          <Tag key={k}>
                            {labels.get(k) ?? k}: {v}
                          </Tag>
                        ))}
                      </Space>
                    ) : (
                      '未设置'
                    ),
                },
                { key: 'place', label: '面交点偏好', children: d.meetingPlaceName || '未设置' },
                {
                  key: 'expires',
                  label: '有效期',
                  children: (
                    <span style={{ fontSize: 13 }}>
                      {formatDateTime(d.expiresAt)} 过期
                      {d.status === 'ACTIVE' && daysLeft > 0 && (
                        <Typography.Text type="secondary">（剩余 {daysLeft} 天）</Typography.Text>
                      )}
                    </span>
                  ),
                },
              ]}
            />
            <Divider style={{ margin: '12px 0' }} />
            <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
              <AvatarImage fileId={d.publisher?.avatarFileId} size={40} />
              <div>
                <Typography.Link
                  strong
                  onClick={() => d.publisher?.id && navigate(`/users/${d.publisher.id}`)}
                >
                  {d.publisher?.nickname ?? '—'}
                </Typography.Link>
                <div style={{ fontSize: 12, color: '#8c8c8c' }}>
                  发布于 {formatDateTime(d.createdAt)}
                </div>
              </div>
            </div>
          </Card>

          {iAmOwner && (
            <Card
              size="small"
              style={{ marginBottom: 16 }}
              title={<Typography.Text strong>联系你的人</Typography.Text>}
            >
              {contactsQ.isLoading ? (
                <Typography.Text type="secondary">加载中…</Typography.Text>
              ) : (contactsQ.data ?? []).length === 0 ? (
                <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                  还没有人联系你。物主可带上在租商品联系你，其他认证用户也可以先和你沟通。
                </Typography.Text>
              ) : (
                <Space direction="vertical" size={10} style={{ width: '100%' }}>
                  {(contactsQ.data ?? []).map((c) => (
                    <ContactRow key={c.id} c={c} onOpen={() => navigate(`/conversations/${c.conversationId}`)} />
                  ))}
                </Space>
              )}
            </Card>
          )}

          {!iAmOwner && (
            <div style={{ textAlign: 'center' }}>
              <Button icon={<ShopOutlined />} onClick={() => navigate('/items')}>
                去商品市场找更多
              </Button>
            </div>
          )}
        </>
      )}

      <Modal
        title={closeOpen ? `关闭「${d.title}」？` : '关闭求租需求'}
        open={closeOpen}
        onOk={() => closeMut.mutate()}
        onCancel={() => setCloseOpen(false)}
        okText="确认"
        cancelText="取消"
        confirmLoading={closeMut.isPending}
        destroyOnClose
      >
        <Radio.Group
          value={resolvedChoice}
          onChange={(e) => setResolvedChoice(e.target.value)}
          style={{ display: 'flex', flexDirection: 'column', gap: 8 }}
        >
          <Radio value={true}>已满足：标记为已解决</Radio>
          <Radio value={false}>未满足：直接关闭</Radio>
        </Radio.Group>
      </Modal>

      {contactOpen && (
        <DemandContactDrawer open demand={d} onClose={() => setContactOpen(false)} />
      )}
    </div>
  );
}

const CONTACT_STATUS: Record<DemandContactItem['status'], { label: string; color: string }> = {
  OPEN: { label: '已联系', color: 'blue' },
  ORDERED: { label: '已成交', color: 'green' },
  CLOSED: { label: '已结束', color: 'default' },
};

/** 发布者视角的联系人行：联系人、商品（可能为空）、时间、状态 + 进入会话。 */
function ContactRow({ c, onOpen }: { c: DemandContactItem; onOpen: () => void }) {
  const meta = CONTACT_STATUS[c.status];
  return (
    <div
      onClick={onOpen}
      style={{
        display: 'flex',
        alignItems: 'center',
        gap: 10,
        flexWrap: 'wrap',
        background: '#fafafa',
        borderRadius: 10,
        padding: 10,
        cursor: 'pointer',
      }}
    >
      <AvatarImage fileId={c.owner?.avatarFileId} size={32} />
      <div style={{ minWidth: 0, flex: 1 }}>
        <div style={{ fontSize: 13 }}>
          <Typography.Text strong>{c.owner?.nickname ?? '—'}</Typography.Text>
          <Typography.Text type="secondary"> · {c.item?.title ?? '未选商品（先沟通）'}</Typography.Text>
        </div>
        <div style={{ fontSize: 12, color: '#8c8c8c' }}>
          {c.item?.dailyRentCents != null ? `${formatCentsYuan(c.item.dailyRentCents)}/天 · ` : ''}
          {formatDateTime(c.createdAt)}
        </div>
      </div>
      <Tag color={meta.color} style={{ marginInlineEnd: 0 }}>
        {meta.label}
      </Tag>
      <Typography.Link style={{ fontSize: 13 }}>进入会话 →</Typography.Link>
    </div>
  );
}
