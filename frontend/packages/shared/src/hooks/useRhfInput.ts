import { useController, type Control, type FieldPathValue, type FieldValues, type Path } from 'react-hook-form';

/**
 * antd 输入控件 × react-hook-form 适配器。
 *
 * antd Input 的 ref 是命令式句柄（无 .value），而 RHF 7.90 的 register
 * 从 ref.value 取字段值，组合使用会拿到 undefined（表现为误报 Required）。
 * 受控组件统一经 useController 显式传值，绕开 ref 取值。
 */
export function useRhfInput<T extends FieldValues, K extends Path<T>>(control: Control<T>, name: K) {
  const { field } = useController({ control, name });
  return {
    value: (field.value as string | undefined) ?? '',
    onChange: (e: { target: { value: string } }) => field.onChange(e.target.value),
    onBlur: field.onBlur,
  };
}

/**
 * antd 取值型控件（Select 等，onChange 直接传值而非事件）× RHF 适配器。
 */
export function useRhfSelect<T extends FieldValues, K extends Path<T>>(
  control: Control<T>,
  name: K,
) {
  const { field } = useController({ control, name });
  return {
    value: field.value,
    onChange: (v: FieldPathValue<T, K>) => field.onChange(v),
  };
}
