import { AutoComplete } from 'antd';

/** 面交点候选（平台维护）；与接口的 MeetingPlace 结构兼容。 */
export interface PlaceOption {
  id: string;
  name: string;
  area?: string | null;
}

/** 自定义地点最大长度（与后端一致）。 */
export const PLACE_TEXT_MAX = 40;

/** 候选展示文案：名称（区域）。 */
export function placeOptionLabel(place: PlaceOption): string {
  return place.area ? `${place.name}（${place.area}）` : place.name;
}

/**
 * 提交解析：输入与平台候选名称一致视为选中面交点，否则按自定义地点提交。
 * 返回可直接并入接口请求体的字段。
 */
export function placeInputPayload(
  input: string,
  options: PlaceOption[],
): { meetingPlaceId?: string; meetingPlaceText?: string } {
  const text = input.trim();
  if (!text) return {};
  const hit = options.find((p) => placeOptionLabel(p) === text || p.name === text);
  return hit ? { meetingPlaceId: hit.id } : { meetingPlaceText: text };
}

/** 回显：优先按 id 匹配平台候选，其次用接口返回的展示名（可能为自定义地点）。 */
export function placeInputValue(
  place: { id?: string | null; display?: string | null },
  options: PlaceOption[],
): string {
  const hit = place.id ? options.find((p) => p.id === place.id) : undefined;
  return hit ? placeOptionLabel(hit) : (place.display ?? '');
}

/**
 * 面交地点输入（受控字符串）：可从平台面交点下拉选择，也可直接输入自定义地点。
 * 提交前用 `placeInputPayload` 解析为 meetingPlaceId 或 meetingPlaceText。
 */
export function PlaceInput({
  value,
  onChange,
  options,
  placeholder,
  allowClear = true,
  loading,
  disabled,
}: {
  value?: string;
  onChange?: (value: string) => void;
  options: PlaceOption[];
  placeholder?: string;
  allowClear?: boolean;
  loading?: boolean;
  disabled?: boolean;
}) {
  return (
    <AutoComplete
      value={value}
      onChange={(v) => onChange?.(String(v ?? '').slice(0, PLACE_TEXT_MAX))}
      options={options.map((p) => ({ value: placeOptionLabel(p), label: placeOptionLabel(p) }))}
      placeholder={placeholder}
      allowClear={allowClear}
      disabled={disabled}
      style={{ width: '100%' }}
      filterOption={(input, option) =>
        String(option?.value ?? '')
          .toLowerCase()
          .includes(input.trim().toLowerCase())
      }
      notFoundContent={loading ? '加载中…' : '可直接输入自定义地点'}
    />
  );
}
