import { App, Button, Card, Descriptions, Input, Space, Typography } from 'antd';
import { CheckOutlined, LoginOutlined } from '@ant-design/icons';
import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { getMe, isApiError, logout, patchMe } from '@educycle/api';
import {
  ACCOUNT_STATUS_META,
  AUTH_STATUS_META,
  AvatarImage,
  EmptyState,
  FileUpload,
  PageHeader,
  ROLE_META,
  StatusTag,
  useErrorHandler,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import { queryClient } from '../../query';

/**
 * 我的资料（01 §3.5）：
 * 用户卡（头像/用户名/昵称编辑）、状态区（认证/账号/角色/活跃处罚）、退出登录。
 */
export function ProfilePage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const handleApiError = useErrorHandler({ verificationPath: '/verification', sanctionsPath: '/sanctions' });
  const user = useSession((s) => s.user);

  const [nickname, setNickname] = useState(user?.nickname ?? '');
  const [avatarFileId, setAvatarFileId] = useState<string | null>(user?.avatarFileId ?? null);
  const [saving, setSaving] = useState(false);

  // 进入页面重取一次 /me（01 §3.5）
  const refetchMe = async () => {
    try {
      const me = await getMe();
      useSession.getState().setUser(me);
    } catch (err) {
      handleApiError(err);
    }
  };
  useEffect(() => {
    void refetchMe();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const canEdit = user?.accountStatus === 'ACTIVE' || user?.accountStatus === 'SUSPENDED';

  const saveNickname = async () => {
    const next = nickname.trim();
    if (!next) {
      message.warning('昵称不能为空');
      return;
    }
    setSaving(true);
    try {
      await patchMe({ nickname: next });
      message.success('昵称已更新');
      await refetchMe();
    } catch (err) {
      handleApiError(err);
    } finally {
      setSaving(false);
    }
  };

  // 头像：先上传 purpose=avatar，成功后 PATCH /me {avatarFileId}
  const onAvatarUploaded = async (fileIds: string[]) => {
    if (fileIds.length === 0) {
      setAvatarFileId(null);
      return;
    }
    const fileId = fileIds[0];
    setSaving(true);
    try {
      await patchMe({ avatarFileId: fileId });
      setAvatarFileId(fileId);
      message.success('头像已更新');
      await refetchMe();
    } catch (err) {
      handleApiError(err);
    } finally {
      setSaving(false);
    }
  };

  const doLogout = async () => {
    const tokens = useSession.getState().tokens;
    try {
      await logout(tokens?.refreshToken);
    } catch {
      // 失败不阻塞
    }
    queryClient.clear();
    useSession.getState().reset();
    message.success('已退出登录');
    navigate('/login', { replace: true });
  };

  const activeSanctions = user?.activeSanctions ?? [];

  return (
    <div style={{ maxWidth: 720, margin: '0 auto' }}>
      <PageHeader title="我的资料" />
      <Space direction="vertical" size={16} style={{ width: '100%' }}>
        <Card title="用户信息" size="small">
          <div style={{ display: 'flex', gap: 20, flexWrap: 'wrap' }}>
            <div style={{ textAlign: 'center' }}>
              <AvatarImage fileId={avatarFileId ?? user?.avatarFileId} size={80} />
              <div style={{ marginTop: 12 }}>
                <FileUpload
                  purpose="avatar"
                  maxCount={1}
                  maxMB={2}
                  accept="image/jpeg,image/png,image/webp"
                  value={avatarFileId ? [avatarFileId] : []}
                  onChange={(ids) => void onAvatarUploaded(ids)}
                  tip="最多 1 张，≤2MB，jpg/png/webp"
                />
              </div>
            </div>
            <div style={{ flex: 1, minWidth: 240 }}>
              <Descriptions column={1} size="small" labelStyle={{ width: 88 }}>
                <Descriptions.Item label="用户名">
                  <Typography.Text>{user?.username ?? '—'}</Typography.Text>
                </Descriptions.Item>
                <Descriptions.Item label="昵称">
                  <Space.Compact style={{ width: '100%', maxWidth: 320 }}>
                    <Input value={nickname} maxLength={32} onChange={(e) => setNickname(e.target.value)} placeholder="1–32 位" />
                    <Button type="primary" loading={saving} disabled={!canEdit} onClick={() => void saveNickname()}>
                      保存
                    </Button>
                  </Space.Compact>
                </Descriptions.Item>
              </Descriptions>
            </div>
          </div>
        </Card>

        <Card title="账号状态" size="small">
          <Descriptions column={1} size="small" labelStyle={{ width: 88 }}>
            <Descriptions.Item label="认证状态">
              <Space>
                <StatusTag value={user?.authStatus ?? 'UNVERIFIED'} meta={AUTH_STATUS_META} />
                {user?.authStatus !== 'VERIFIED' && (
                  <Typography.Link onClick={() => navigate('/verification')}>去认证</Typography.Link>
                )}
              </Space>
            </Descriptions.Item>
            <Descriptions.Item label="账号状态">
              <StatusTag value={user?.accountStatus ?? 'ACTIVE'} meta={ACCOUNT_STATUS_META} />
            </Descriptions.Item>
            <Descriptions.Item label="角色">
              <StatusTag value={user?.role ?? 'STUDENT'} meta={ROLE_META} />
            </Descriptions.Item>
            <Descriptions.Item label="活跃处罚">
              {activeSanctions.length === 0 ? (
                <Typography.Text type="secondary">无</Typography.Text>
              ) : (
                <Space direction="vertical" size={0}>
                  {activeSanctions.map((s, i) => (
                    <Typography.Text key={i} type="secondary">
                      {s.summary}
                    </Typography.Text>
                  ))}
                  <Typography.Link onClick={() => navigate('/sanctions')}>查看处罚详情</Typography.Link>
                </Space>
              )}
            </Descriptions.Item>
            <Descriptions.Item label="公开评价">
              <Typography.Link onClick={() => user && navigate(`/users/${user.id}/reviews`)}>我的公开评价</Typography.Link>
            </Descriptions.Item>
          </Descriptions>
        </Card>

        <Card size="small">
          <Button danger block icon={<LoginOutlined />} onClick={() => void doLogout()}>
            退出登录
          </Button>
        </Card>
      </Space>
    </div>
  );
}
