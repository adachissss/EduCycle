import { ReactNode, useEffect, useRef, useState } from 'react';
import { App, Button, Card, Input, Typography } from 'antd';
import { LogoutOutlined, RightOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { getMe, logout, patchMe, uploadFile } from '@educycle/api';
import {
  ACCOUNT_STATUS_META,
  AUTH_STATUS_META,
  AvatarImage,
  compressImage,
  PageHeader,
  ROLE_META,
  StatusTag,
  useErrorHandler,
} from '@educycle/shared';
import { useSession } from '../../store/session';
import { queryClient } from '../../query';

/**
 * 我的资料（01 §3.5）：
 * 用户卡（头像更换 / 用户名只读 / 昵称编辑）、账号状态信息行、轻量退出登录。
 */
export function ProfilePage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const handleApiError = useErrorHandler({ verificationPath: '/verification', sanctionsPath: '/sanctions' });
  const user = useSession((s) => s.user);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const [nickname, setNickname] = useState(user?.nickname ?? '');
  const [avatarFileId, setAvatarFileId] = useState<string | null>(user?.avatarFileId ?? null);
  const [saving, setSaving] = useState(false);

  // 进入页面重取一次 /me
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

  // 头像：上传 purpose=avatar（≤2MB，jpg/png/webp）→ PATCH /me {avatarFileId}
  const onAvatarFile = async (file: File) => {
    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
      message.warning('仅支持 jpg / png / webp 格式图片');
      return;
    }
    if (file.size > 2 * 1024 * 1024) {
      message.warning('头像不能超过 2MB');
      return;
    }
    setSaving(true);
    try {
      const target = await compressImage(file);
      const res = await uploadFile(target, 'avatar');
      await patchMe({ avatarFileId: res.fileId });
      setAvatarFileId(res.fileId);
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
  const roleLabel = user?.role ? ROLE_META[user.role]?.label ?? user.role : '—';

  return (
    <div style={{ maxWidth: 880, margin: '0 auto' }}>
      <PageHeader title="我的资料" />
      <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        {/* 用户信息：头像与昵称/用户名同区 */}
        <Card style={{ borderRadius: 16 }} styles={{ body: { padding: 24 } }}>
          <div style={{ display: 'flex', gap: 20, flexWrap: 'wrap' }}>
            <div
              style={{
                textAlign: 'center',
                cursor: canEdit ? 'pointer' : undefined,
                opacity: saving && canEdit ? 0.7 : undefined,
              }}
              onClick={() => canEdit && fileInputRef.current?.click()}
              title={canEdit ? '点击更换头像（jpg/png/webp，≤2MB）' : '账号已停用，不可修改'}
            >
              <AvatarImage fileId={avatarFileId ?? user?.avatarFileId} size={88} />
              <div
                style={{
                  fontSize: 12,
                  color: canEdit ? '#1677ff' : '#bfbfbf',
                  marginTop: 8,
                  lineHeight: 1,
                }}
              >
                {canEdit ? '更换头像' : '已停用'}
              </div>
            </div>
            <div
              style={{
                flex: 1,
                minWidth: 240,
                display: 'flex',
                flexDirection: 'column',
                gap: 16,
                justifyContent: 'center',
              }}
            >
              <div>
                <div style={{ fontSize: 13, color: '#6b7280', marginBottom: 6 }}>用户名</div>
                <div style={{ fontSize: 15, color: '#1f2937' }}>{user?.username ?? '—'}</div>
              </div>
              <div>
                <div style={{ fontSize: 13, color: '#6b7280', marginBottom: 6 }}>昵称</div>
                <div style={{ display: 'flex', gap: 10, maxWidth: 440 }}>
                  <Input
                    value={nickname}
                    maxLength={32}
                    onChange={(e) => setNickname(e.target.value)}
                    placeholder="1–32 位"
                    disabled={!canEdit}
                    style={{ flex: 1, height: 42 }}
                  />
                  <Button
                    type="primary"
                    loading={saving}
                    disabled={!canEdit}
                    onClick={() => void saveNickname()}
                    style={{ height: 42 }}
                  >
                    保存
                  </Button>
                </div>
              </div>
            </div>
          </div>
          <input
            ref={fileInputRef}
            type="file"
            accept="image/jpeg,image/png,image/webp"
            style={{ display: 'none' }}
            onChange={(e) => {
              const f = e.target.files?.[0];
              e.target.value = '';
              if (f) void onAvatarFile(f);
            }}
          />
        </Card>

        {/* 账号状态：统一信息行 */}
        <Card style={{ borderRadius: 16 }} styles={{ body: { padding: '4px 24px' } }}>
          <StatusRow label="认证状态">
            <StatusTag value={user?.authStatus ?? 'UNVERIFIED'} meta={AUTH_STATUS_META} />
            {user?.authStatus !== 'VERIFIED' && (
              <Typography.Link style={{ marginLeft: 8 }} onClick={() => navigate('/verification')}>
                去认证
              </Typography.Link>
            )}
          </StatusRow>
          <StatusRow label="账号状态">
            <StatusTag value={user?.accountStatus ?? 'ACTIVE'} meta={ACCOUNT_STATUS_META} />
          </StatusRow>
          <StatusRow label="用户角色">
            <span>{roleLabel}</span>
          </StatusRow>
          <StatusRow label="活跃处罚">
            {activeSanctions.length === 0 ? (
              <Typography.Text type="secondary">无</Typography.Text>
            ) : (
              <>
                {activeSanctions.map((s, i) => (
                  <div key={i}>{s.summary}</div>
                ))}
                <Typography.Link onClick={() => navigate('/sanctions')}>查看处罚详情</Typography.Link>
              </>
            )}
          </StatusRow>
          <StatusRow label="公开评价" last>
            <Typography.Link onClick={() => user && navigate(`/users/${user.id}/reviews`)}>
              查看我的评价 <RightOutlined style={{ fontSize: 11 }} />
            </Typography.Link>
          </StatusRow>
        </Card>

        {/* 退出登录：轻量危险操作 */}
        <div>
          <Button type="text" danger icon={<LogoutOutlined />} onClick={() => void doLogout()} style={{ height: 42 }}>
            退出登录
          </Button>
        </div>
      </div>
    </div>
  );
}

/** 信息行：左侧次级文字标签 + 右侧值，统一高度与分隔线。 */
function StatusRow({ label, children, last = false }: { label: string; children: ReactNode; last?: boolean }) {
  return (
    <div
      style={{
        display: 'flex',
        alignItems: 'center',
        minHeight: 48,
        padding: '6px 0',
        borderBottom: last ? 'none' : '1px solid #f0f0f0',
      }}
    >
      <div style={{ width: 96, flexShrink: 0, fontSize: 14, color: '#6b7280' }}>{label}</div>
      <div style={{ flex: 1, fontSize: 14, color: '#1f2937' }}>{children}</div>
    </div>
  );
}
