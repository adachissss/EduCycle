import { useState } from 'react';
import { Select } from 'antd';
import { listAdminUsers } from '@educycle/api';
import type { AdminUserListUser } from '@educycle/api';

/** 用户远程搜索选择（昵称/用户名 → 用户 id）。 */
export function UserSearchSelect({
  value,
  onChange,
  placeholder,
  style,
}: {
  value: string | undefined;
  onChange: (v: string | undefined) => void;
  placeholder: string;
  style?: React.CSSProperties;
}) {
  const [options, setOptions] = useState<AdminUserListUser[]>([]);
  const [searching, setSearching] = useState(false);
  return (
    <Select
      showSearch
      allowClear
      placeholder={placeholder}
      style={style ?? { width: 200 }}
      value={value}
      onChange={(v) => onChange(v)}
      options={options.map((u) => ({ value: u.id, label: `${u.nickname}（${u.username}）` }))}
      onSearch={async (kw) => {
        if (!kw.trim()) {
          setOptions([]);
          return;
        }
        setSearching(true);
        try {
          const res = await listAdminUsers({ keyword: kw, page: 0, size: 10 });
          setOptions(res.items);
        } catch {
          setOptions([]);
        } finally {
          setSearching(false);
        }
      }}
      filterOption={false}
      notFoundContent={searching ? '搜索中…' : '输入昵称/用户名搜索'}
    />
  );
}
