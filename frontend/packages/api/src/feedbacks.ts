import { api } from "./client";
import type { Page } from "./types";

export type FeedbackCategory = "BUG" | "SUGGESTION" | "OTHER";

/** 快捷匿名反馈（不含任何提交者字段）。 */
export interface Feedback {
  id: string;
  category: FeedbackCategory;
  content: string;
  createdAt: string;
}

export interface FeedbackCreate {
  category: FeedbackCategory;
  content: string;
}

export interface FeedbackFilter {
  category?: FeedbackCategory;
  keyword?: string;
  from?: string;
  to?: string;
  page: number;
  size: number;
}

/** 提交反馈：成功无响应体。 */
export const submitFeedback = async (data: FeedbackCreate) =>
  await api.post<void>("/feedbacks", data);

/** 后台反馈列表（ADMIN）。 */
export const listFeedbacks = async (filter: FeedbackFilter) =>
  await api.get<Page<Feedback>>("/admin/feedbacks", { params: filter });

/** 后台反馈 CSV 导出（ADMIN），文件名取 Content-Disposition。 */
export async function exportFeedbacksCsv(
  filter: Omit<FeedbackFilter, "page" | "size">,
): Promise<{ blob: Blob; filename: string }> {
  const res = await api.getRaw<Blob>("/admin/feedbacks/export", {
    params: filter,
    responseType: "blob",
  });
  const cd = res.headers["content-disposition"] as string | undefined;
  const m = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(cd ?? "");
  const filename = m?.[1]
    ? decodeURIComponent(m[1])
    : `educycle-feedback-${filter.from}_${filter.to}.csv`;
  return { blob: res.data, filename };
}
